/*
 * POSEIDON: an agent-based model of fisheries
 * Copyright (c) 2026, University of Oxford.
 *
 * University of Oxford means the Chancellor, Masters and Scholars of the
 * University of Oxford, having an administrative office at Wellington
 * Square, Oxford OX1 2JD, UK.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package eu.project.surimi.poseidon.scenarios.anchovybay;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibration.SCORED_RUN_YEARS;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibration.landings;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibration.scenario;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibration.scoredTargetLandings;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayScenario.START_DATE;

import com.beust.jcommander.JCommander;
import com.beust.jcommander.Parameter;
import com.google.common.collect.ImmutableSet;
import com.google.common.math.Stats;
import eu.project.surimi.poseidon.calibration.LandingsAccumulator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import uk.ac.ox.poseidon.calibration.errors.SumOfSquaredRelativeErrors;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.core.Simulation;

/**
 * Runs the scenario {@link AnchovyBayCalibration} starts from, unchanged, once
 * per seed, to choose the calibration's settings. It prints, for each target,
 * the mean landings across seeds, their ratio to the target, their standard
 * error and how many seeds would bring that to 5% of the target; and it writes
 * each seed's monthly landings to a CSV file, which shows how long the warm-up
 * lasts.
 */
public final class AnchovyBayCalibrationPilot {

  private static final double MAX_STANDARD_ERROR_OVER_TARGET = 0.05;

  @Parameter(
    names = "--seeds",
    description = "Seeds to run: 1 up to this number, at least 2.",
    required = true
  )
  private int seedCount;

  @Parameter(
    names = "--monthly-landings",
    description = "The CSV file to write each seed's monthly landings to.",
    required = true
  )
  private Path monthlyLandingsPath;

  private final LongAdder simulationNanos = new LongAdder();

  private AnchovyBayCalibrationPilot() {}

  /**
   * Parses {@code args}, runs the seeds in parallel and reports their
   * landings.
   *
   * @throws IOException if the monthly landings cannot be written
   */
  static void main(final String[] args) throws IOException {
    final AnchovyBayCalibrationPilot pilot = new AnchovyBayCalibrationPilot();
    JCommander.newBuilder().addObject(pilot).build().parse(args);
    checkArgument(pilot.seedCount >= 2, "--seeds must be at least 2");
    pilot.run();
  }

  private void run() throws IOException {
    // Before the runs, so that a path that cannot be written fails at once
    Files.writeString(monthlyLandingsPath, "");
    final var targetLandings = scoredTargetLandings();
    final Scenario scenario = scenario();
    final ImmutableSet<LandingsAccumulator.Key> keys = keysOfEveryRunYear(
      targetLandings.keySet()
    );

    final long startNanos = System.nanoTime();
    final List<
      List<Map<LandingsAccumulator.Key, Double>>
    > cumulativeLandingsBySeed = LongStream.rangeClosed(1, seedCount)
      .parallel()
      .mapToObj(seed -> cumulativeLandingsByMonth(scenario, seed, keys))
      .toList();
    final double wallSeconds = (System.nanoTime() - startNanos) / 1e9;

    final List<Map<LandingsAccumulator.Key, Double>> finalLandingsBySeed =
      cumulativeLandingsBySeed.stream().map(List::getLast).toList();
    System.out.println(
      "year,gear_code,species_key,target_in_kg,mean_landings_in_kg,mean_over_target," +
        "standard_error_over_target,seeds_needed"
    );
    targetLandings.forEach((key, targetInKg) ->
      System.out.println(summaryRow(key, targetInKg, finalLandingsBySeed))
    );
    System.out.printf(
      Locale.ROOT,
      "sum_of_squared_relative_errors=%.6g seeds=%d wall_seconds=%.1f " +
        "simulation_seconds=%.1f processors=%d%n",
      new SumOfSquaredRelativeErrors<>(targetLandings).applyAsDouble(
        finalLandingsBySeed
      ),
      seedCount,
      wallSeconds,
      simulationNanos.sum() / 1e9,
      Runtime.getRuntime().availableProcessors()
    );
    writeMonthlyLandings(cumulativeLandingsBySeed);
  }

  /**
   * @return the smallest number of seeds whose mean has a standard error of at
   *         most 5% of the target
   */
  static long seedsNeeded(final double standardDeviation, final double target) {
    final double seeds = Math.pow(
      standardDeviation / (MAX_STANDARD_ERROR_OVER_TARGET * target),
      2
    );
    return Math.max(1, (long) Math.ceil(seeds));
  }

  private static String summaryRow(
    final LandingsAccumulator.Key key,
    final double targetInKg,
    final List<Map<LandingsAccumulator.Key, Double>> finalLandingsBySeed
  ) {
    final Stats stats = Stats.of(
      finalLandingsBySeed.stream().mapToDouble(landings -> landings.get(key))
    );
    final double standardDeviationInKg = stats.sampleStandardDeviation();
    return String.format(
      Locale.ROOT,
      "%d,%s,%s,%.0f,%.0f,%.3f,%.4f,%d",
      key.getYear(),
      key.getGearCode(),
      key.getSpeciesKey(),
      targetInKg,
      stats.mean(),
      stats.mean() / targetInKg,
      standardDeviationInKg / Math.sqrt(stats.count()) / targetInKg,
      seedsNeeded(standardDeviationInKg, targetInKg)
    );
  }

  // The gears and species with a target, in every year of the run, warm-up
  // included
  private static ImmutableSet<LandingsAccumulator.Key> keysOfEveryRunYear(
    final ImmutableSet<LandingsAccumulator.Key> targetKeys
  ) {
    return targetKeys
      .stream()
      .flatMap(key ->
        Stream.iterate(START_DATE.getYear(), year -> year + 1)
          .limit(SCORED_RUN_YEARS.last())
          .map(year ->
            new LandingsAccumulator.Key(
              year,
              key.getGearCode(),
              key.getSpeciesKey()
            )
          )
      )
      .collect(toImmutableSet());
  }

  // One map per month of the run, of the landings so far at its end
  private List<Map<LandingsAccumulator.Key, Double>> cumulativeLandingsByMonth(
    final Scenario scenario,
    final long seed,
    final ImmutableSet<LandingsAccumulator.Key> keys
  ) {
    final long startNanos = System.nanoTime();
    final Simulation simulation = scenario.startNewSimulation(seed);
    try {
      final List<
        Map<LandingsAccumulator.Key, Double>
      > cumulativeLandingsByMonth = new ArrayList<>();
      for (int month = 0; month < 12 * SCORED_RUN_YEARS.last(); month++) {
        simulation
          .getTemporalSchedule()
          .stepFor(simulation, Period.ofMonths(1));
        cumulativeLandingsByMonth.add(landings(simulation, keys));
      }
      return cumulativeLandingsByMonth;
    } finally {
      simulation.finish();
      simulationNanos.add(System.nanoTime() - startNanos);
    }
  }

  /**
   * @param cumulativeLandingsByMonth the landings since the start of the run, at
   *                                  the end of each month, by year, gear and
   *                                  species
   * @param monthIndex                a month of the run, counting the first as 0
   * @return the landings of that month alone, by gear and species, filed under
   *         the month's year
   */
  static Map<LandingsAccumulator.Key, Double> monthlyLandings(
    final List<Map<LandingsAccumulator.Key, Double>> cumulativeLandingsByMonth,
    final int monthIndex
  ) {
    final int year = START_DATE.plusMonths(monthIndex).getYear();
    return cumulativeLandingsByMonth
      .get(monthIndex)
      .entrySet()
      .stream()
      .filter(entry -> entry.getKey().getYear() == year)
      .collect(
        toImmutableMap(
          Map.Entry::getKey,
          entry ->
            entry.getValue() -
            (monthIndex == 0
              ? 0
              : cumulativeLandingsByMonth
                  .get(monthIndex - 1)
                  .get(entry.getKey()))
        )
      );
  }

  private void writeMonthlyLandings(
    final List<
      List<Map<LandingsAccumulator.Key, Double>>
    > cumulativeLandingsBySeed
  ) throws IOException {
    final List<String> lines = new ArrayList<>();
    lines.add("seed,year,month,gear_code,species_key,landings_in_kg");
    for (int seed = 1; seed <= cumulativeLandingsBySeed.size(); seed++) {
      final var cumulativeLandingsByMonth = cumulativeLandingsBySeed.get(
        seed - 1
      );
      for (int i = 0; i < cumulativeLandingsByMonth.size(); i++) {
        final int month = START_DATE.plusMonths(i).getMonthValue();
        for (final var entry : monthlyLandings(
          cumulativeLandingsByMonth,
          i
        ).entrySet()) {
          lines.add(
            String.format(
              Locale.ROOT,
              "%d,%d,%d,%s,%s,%.3f",
              seed,
              entry.getKey().getYear(),
              month,
              entry.getKey().getGearCode(),
              entry.getKey().getSpeciesKey(),
              entry.getValue()
            )
          );
        }
      }
    }
    Files.write(monthlyLandingsPath, lines);
  }
}

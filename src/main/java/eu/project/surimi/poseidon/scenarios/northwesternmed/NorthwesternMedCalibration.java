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

package eu.project.surimi.poseidon.scenarios.northwesternmed;

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static eu.project.surimi.poseidon.calibration.Factories.landingsAccumulator;
import static eu.project.surimi.poseidon.scenarios.northwesternmed.NorthwesternMedScenario.INPUT_PATH;
import static java.util.stream.Collectors.summarizingInt;
import static uk.ac.ox.poseidon.core.utils.Utils.multiStringKey;
import static uk.ac.ox.poseidon.fishing.vessels.reporters.attributes.Factories.stringAttribute;

import com.beust.jcommander.JCommander;
import com.beust.jcommander.Parameter;
import com.beust.jcommander.ParameterException;
import com.google.common.collect.ImmutableMap;
import com.google.common.primitives.ImmutableLongArray;
import eu.project.surimi.poseidon.calibration.LandingsAccumulator;
import java.nio.file.Path;
import java.time.Period;
import java.util.Map;
import tech.tablesaw.api.Table;
import uk.ac.ox.poseidon.calibration.CalibrationProblem;
import uk.ac.ox.poseidon.calibration.CalibrationRunner;
import uk.ac.ox.poseidon.calibration.LinearParameterRange;
import uk.ac.ox.poseidon.calibration.ParameterRange;
import uk.ac.ox.poseidon.calibration.errors.SumSquaredErrors;

/**
 * Calibration entry point for {@link LocalNorthwesternMedScenario}: fits each
 * gear/species/life-stage catchability against real-world landings targets read
 * from {@code inputs/northwestern_med/target_landings.csv}, using
 * {@link CalibrationRunner}'s genetic algorithm to minimise
 * {@link SumSquaredErrors} against a
 * {@link eu.project.surimi.poseidon.calibration.LandingsAccumulator}. The
 * parameter set to calibrate is derived from {@code discard_ratios.csv}'s
 * (gear, species, life-stage) rows. The population size is a command-line
 * option ({@code --population}), so a run can be sized to the machine: about
 * {@code 0.6 × population × 3 seeds} simulations run at once after the first
 * generation, and every individual of the first.
 */
public class NorthwesternMedCalibration {

  private static final double MIN_CATCHABILITY = 0.0;
  private static final double MAX_CATCHABILITY = 1.0;

  private static final long GENERATIONS = 5;
  private static final int STEADY_GENERATIONS = 5;
  private static final double MUTATION_PROBABILITY = 0.20;
  private static final double RECOMBINATION_PROBABILITY = 0.35;
  private static final ImmutableLongArray SEEDS = ImmutableLongArray.of(
    1,
    2,
    3
  );

  @Parameter(
    names = "--population",
    description = "Individuals per generation, at least 2."
  )
  private int populationSize = 10;

  /**
   * Parses {@code args}, runs the calibration and prints the best parameters,
   * fitness, and generation count found.
   */
  static void main(final String[] args) {
    final NorthwesternMedCalibration calibration =
      new NorthwesternMedCalibration();
    final JCommander jCommander = JCommander.newBuilder()
      .addObject(calibration)
      .build();
    if (parse(jCommander, args, calibration)) {
      calibration.run();
    }
  }

  /**
   * @return whether {@code args} are valid; if they aren't, prints why and the
   *         usage
   */
  private static boolean parse(
    final JCommander jCommander,
    final String[] args,
    final NorthwesternMedCalibration calibration
  ) {
    boolean isValid;
    try {
      jCommander.parse(args);
      if (calibration.populationSize < 2) {
        throw new ParameterException(
          "--population must be at least 2 but was " +
            calibration.populationSize
        );
      }
      isValid = true;
    } catch (final ParameterException e) {
      System.err.println(e.getMessage());
      jCommander.usage();
      isValid = false;
    }
    return isValid;
  }

  private void run() {
    final var targetLandings = readTargetLandings(
      INPUT_PATH.resolve("target_landings.csv")
    );

    final var yearsSummary = targetLandings
      .keySet()
      .stream()
      .collect(summarizingInt(LandingsAccumulator.Key::getYear));

    final ImmutableMap<String, ParameterRange> catchabilityParameterRanges =
      catchabilityParameterRanges();

    final CalibrationProblem problem = new CalibrationProblem(
      new LocalNorthwesternMedScenario()
        .get()
        .withComponent(
          "landingsAccumulator",
          landingsAccumulator(stringAttribute("main_fishing_gear"))
        ),
      Period.ofYears(yearsSummary.getMax() - yearsSummary.getMin() + 1),
      catchabilityParameterRanges,
      new SumSquaredErrors<>(targetLandings, sim ->
        sim.getComponent(LandingsAccumulator.class).get()
      ),
      SEEDS
    );

    final CalibrationRunner.Result result = CalibrationRunner.minimize(
      problem,
      new CalibrationRunner.Options(
        populationSize,
        GENERATIONS,
        MUTATION_PROBABILITY,
        RECOMBINATION_PROBABILITY,
        STEADY_GENERATIONS,
        1,
        -1.0,
        2.0
      )
    );

    System.out.println("Best parameters: " + result.getParameters());
    System.out.println("Best fitness: " + result.getFitness());
    System.out.println("Generations: " + result.getGenerations());
  }

  /**
   * @return the range each catchability is calibrated over, by the address of
   *         the catchability in the scenario: one per gear, species and life
   *         stage of the discard ratios, in the order of their rows
   */
  static ImmutableMap<String, ParameterRange> catchabilityParameterRanges() {
    final ParameterRange catchabilityRange = new LinearParameterRange(
      MIN_CATCHABILITY,
      MAX_CATCHABILITY
    );
    return Table.read()
      .csv(INPUT_PATH.resolve("discard_ratios.csv").toFile())
      .stream()
      .collect(
        toImmutableMap(
          row -> {
            final String component = switch (row.getString("gear_code")) {
              case "PS" -> "purseSeinerCatchabilities";
              case "OTB" -> "bottomTrawlerCatchabilities";
              default -> throw new IllegalArgumentException(
                "Unsupported gear: " + row.getString("gear")
              );
            };
            return (
              component +
              ".value(" +
              multiStringKey(
                row.getString("species_code"),
                row.getString("life_stage")
              ) +
              ")"
            );
          },
          _ -> catchabilityRange,
          (a, _) -> a
        )
      );
  }

  /**
   * @return real-world landings targets, in the order of the rows of a CSV
   *         with columns {@code year}, {@code gear_code},
   *         {@code species_code}, {@code life_stage}, {@code landings_kg}
   */
  private static Map<LandingsAccumulator.Key, Double> readTargetLandings(
    final Path path
  ) {
    return Table.read()
      .csv(path.toFile())
      .stream()
      .collect(
        toImmutableMap(
          row ->
            new LandingsAccumulator.Key(
              row.getInt("year"),
              row.getString("gear_code"),
              multiStringKey(
                row.getString("species_code"),
                row.getString("life_stage")
              )
            ),
          row -> row.getDouble("landings_kg")
        )
      );
  }
}

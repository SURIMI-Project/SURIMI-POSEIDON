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

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static eu.project.surimi.poseidon.calibration.Factories.landingsAccumulator;
import static eu.project.surimi.poseidon.calibration.TargetLandingsReader.readTargetLandings;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayScenario.INPUT_PATH;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayScenario.START_DATE;
import static uk.ac.ox.poseidon.fishing.vessels.reporters.attributes.Factories.stringAttribute;

import com.beust.jcommander.JCommander;
import com.beust.jcommander.Parameter;
import com.google.common.collect.ContiguousSet;
import com.google.common.collect.ImmutableMap;
import com.google.common.primitives.ImmutableLongArray;
import eu.project.surimi.poseidon.calibration.LandingsAccumulator;
import io.jenetics.Alterer;
import io.jenetics.DoubleGene;
import io.jenetics.IntermediateCrossover;
import io.jenetics.Mutator;
import java.time.Period;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SequencedMap;
import java.util.Set;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import uk.ac.ox.poseidon.calibration.CalibrationProblem;
import uk.ac.ox.poseidon.calibration.CalibrationRunner;
import uk.ac.ox.poseidon.calibration.LinearParameterRange;
import uk.ac.ox.poseidon.calibration.LogarithmicParameterRange;
import uk.ac.ox.poseidon.calibration.ParameterRange;
import uk.ac.ox.poseidon.calibration.errors.SumOfSquaredRelativeErrors;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.utils.ObjectFactory;

/**
 * Calibration entry point for {@link LocalAnchovyBayScenario}: fits the
 * catchability of every species a gear catches, and how each gear's vessels
 * learn and explore, to the yearly landings per gear and species in
 * {@code target_landings.csv}. Landings are averaged across seeds and compared
 * with the targets by {@link SumOfSquaredRelativeErrors}, so that the small
 * fleets count as much as the large ones.
 * The first generation holds the scenario's own values, as well as random
 * candidates, and every generation prints the best parameters so far.
 * <p>
 * The population size, the number of generations and the number of seeds are
 * required command-line options, to be chosen from what
 * {@link AnchovyBayCalibrationPilot} measures.
 */
public final class AnchovyBayCalibration {

  /**
   * The years of the run the calibration scores, counting the first year as 1.
   * The years before them are the warm-up, in which vessels learn their
   * grounds, and the run ends with the last of them. The pre-processing
   * pipeline holds a copy, as {@code calibration_warm_up_years} (1) and
   * {@code scored_years} (4) in {@code pipelines/anchovy_bay/_targets.R},
   * because it sizes the fleets and derives their costs, prices and starting
   * catchabilities from the same years: change both together, and rerun the
   * pipeline.
   */
  static final ContiguousSet<Integer> SCORED_RUN_YEARS = ContiguousSet.closed(
    2,
    5
  );

  // How far the search goes below and above each starting catchability
  private static final double CATCHABILITY_SEARCH_FACTOR = 10;
  // A catchability is the proportion of a cell's biomass one set takes
  private static final double MAX_CATCHABILITY = 1;

  private static final ImmutableMap<
    String,
    ParameterRange
  > LEARNING_AND_EXPLORATION_RANGES = ImmutableMap.of(
    "ownCatchLearningRates",
    new LinearParameterRange(0.1, 0.9),
    "sharedCatchLearningRates",
    new LinearParameterRange(0, 0.5),
    "explorationProbabilities",
    new LinearParameterRange(0.05, 0.5),
    "meanExplorationRadii",
    new LinearParameterRange(0, 3)
  );

  private static final double RECOMBINATION_PROBABILITY = 0.25;
  // The mean probability that a parameter mutates. Jenetics draws for the
  // candidate, then for its chromosome, then for each gene, each time with the
  // cube root of this probability: about four in five candidates do not mutate
  // at all, and nearly half of the parameters of the others do.
  private static final double MUTATION_PROBABILITY = 1.0 / 12;

  @Parameter(
    names = "--population",
    description = "Individuals per generation.",
    required = true
  )
  private int populationSize;

  @Parameter(
    names = "--generations",
    description = "Generations to run.",
    required = true
  )
  private long generations;

  @Parameter(
    names = "--seeds",
    description = "Seeds each candidate runs with: 1 up to this number.",
    required = true
  )
  private int seedCount;

  private AnchovyBayCalibration() {}

  /**
   * Parses {@code args}, runs the calibration and prints the best parameters,
   * their error and the number of generations run.
   */
  static void main(final String[] args) {
    final AnchovyBayCalibration calibration = new AnchovyBayCalibration();
    JCommander.newBuilder().addObject(calibration).build().parse(args);
    calibration.run();
  }

  private void run() {
    final Scenario scenario = scenario();
    final var targetLandings = scoredTargetLandings();
    final CalibrationProblem problem = new CalibrationProblem(
      scenario,
      Period.ofYears(SCORED_RUN_YEARS.last()),
      parameterRanges(scenario),
      simulation -> landings(simulation, targetLandings.keySet()),
      new SumOfSquaredRelativeErrors<>(targetLandings),
      ImmutableLongArray.copyOf(LongStream.rangeClosed(1, seedCount))
    );
    // Recombination first, so that it does not average mutations away
    final Alterer<DoubleGene, Double> alterer = Alterer.of(
      new IntermediateCrossover<DoubleGene, Double>(RECOMBINATION_PROBABILITY),
      new Mutator<DoubleGene, Double>(MUTATION_PROBABILITY)
    );

    final CalibrationRunner.Result result = CalibrationRunner.minimize(
      problem,
      new CalibrationRunner.Options(populationSize, generations, 0, 1, alterer),
      startingCandidate(scenario)
    );

    System.out.println("Best parameters: " + result.getParameters());
    System.out.println(
      "Sum of squared relative errors: " + result.getFitness()
    );
    System.out.println("Generations: " + result.getGenerations());
  }

  /**
   * @return the scenario the calibration starts from, recording its landings
   */
  static Scenario scenario() {
    return new LocalAnchovyBayScenario()
      .get()
      .withComponent(
        "landingsAccumulator",
        landingsAccumulator(stringAttribute("main_fishing_gear"))
      );
  }

  /**
   * @param scenario the scenario to calibrate, which gives the starting
   *                 catchabilities
   * @return the range of each calibrated parameter, by its address in the
   *         scenario: every catchability above zero, on a logarithmic scale
   *         around its starting value, then each gear's learning and
   *         exploration parameters. A gear with a catchability of zero for a
   *         species never catches it, and the calibration leaves it so.
   */
  static ImmutableMap<String, ParameterRange> parameterRanges(
    final Scenario scenario
  ) {
    final ImmutableMap.Builder<String, ParameterRange> ranges =
      ImmutableMap.builder();
    values(scenario, "catchabilities").forEach((key, catchability) -> {
      if (catchability > 0) {
        ranges.put(
          address("catchabilities", key),
          new LogarithmicParameterRange(
            catchability / CATCHABILITY_SEARCH_FACTOR,
            Math.min(
              catchability * CATCHABILITY_SEARCH_FACTOR,
              MAX_CATCHABILITY
            )
          )
        );
      }
    });
    LEARNING_AND_EXPLORATION_RANGES.forEach((componentName, range) ->
      values(scenario, componentName)
        .keySet()
        .forEach(gearCode ->
          ranges.put(address(componentName, gearCode), range)
        )
    );
    return ranges.build();
  }

  /**
   * @param scenario the scenario to calibrate
   * @return the scenario's own value at each address of
   *         {@link #parameterRanges(Scenario)}
   */
  static SequencedMap<String, Number> startingCandidate(
    final Scenario scenario
  ) {
    final SequencedMap<String, Number> candidate = new LinkedHashMap<>();
    Stream.concat(
      Stream.of("catchabilities"),
      LEARNING_AND_EXPLORATION_RANGES.keySet().stream()
    ).forEach(componentName ->
      values(scenario, componentName).forEach((key, value) ->
        candidate.put(address(componentName, key), value)
      )
    );
    candidate.keySet().retainAll(parameterRanges(scenario).keySet());
    return candidate;
  }

  /**
   * @return the target landings of the {@link #SCORED_RUN_YEARS}, in kg; the
   *         file goes on after them, for validation
   */
  static ImmutableMap<LandingsAccumulator.Key, Double> scoredTargetLandings() {
    return readTargetLandings(INPUT_PATH.resolve("target_landings.csv"))
      .entrySet()
      .stream()
      .filter(target ->
        SCORED_RUN_YEARS.contains(
          target.getKey().getYear() - START_DATE.getYear() + 1
        )
      )
      .collect(toImmutableMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  /**
   * @param simulation a simulation of {@link #scenario()}
   * @param keys       the landings to read
   * @return the landings so far of every key, in kg: zero for one with no sale,
   *         since a gear that sold none of a species landed none of it
   */
  static Map<LandingsAccumulator.Key, Double> landings(
    final Simulation simulation,
    final Set<LandingsAccumulator.Key> keys
  ) {
    final var landings = simulation
      .getComponent(LandingsAccumulator.class)
      .get();
    return keys
      .stream()
      .collect(
        toImmutableMap(key -> key, key -> landings.getOrDefault(key, 0.0))
      );
  }

  private static String address(final String componentName, final String key) {
    return componentName + ".value(" + key + ")";
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Double> values(
    final Scenario scenario,
    final String componentName
  ) {
    return (Map<String, Double>) scenario
      .component(componentName, ObjectFactory.class)
      .getValue();
  }
}

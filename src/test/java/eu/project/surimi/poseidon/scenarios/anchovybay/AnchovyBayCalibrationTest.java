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

import static eu.project.surimi.poseidon.calibration.TargetLandingsReader.readTargetLandings;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibration.landings;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibration.parameterRanges;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibration.scenario;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibration.scoredTargetLandings;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibration.startingCandidate;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayScenario.INPUT_PATH;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayScenario.START_DATE;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;

import eu.project.surimi.poseidon.calibration.LandingsAccumulator;
import java.time.Period;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tech.tablesaw.api.Table;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.utils.ObjectFactory;

class AnchovyBayCalibrationTest {

  private static final String CATCHABILITIES = "catchabilities";
  private static final List<String> LEARNING_AND_EXPLORATION_COMPONENT_NAMES =
    List.of(
      "ownCatchLearningRates",
      "sharedCatchLearningRates",
      "explorationProbabilities",
      "meanExplorationRadii"
    );

  // An address that named no parameter would be written as a new entry, which
  // nothing reads: the calibration would vary nothing
  @Test
  void everyCalibratedAddressSetsAParameterTheScenarioHas() {
    final Scenario scenario = scenario();
    final var ranges = parameterRanges(scenario);

    assertThat(ranges).isNotEmpty();
    ranges.forEach((address, range) -> {
      final Map<String, Double> valuesBefore = values(
        scenario,
        componentName(address)
      );
      final Number highestValue = range.decode(1);
      final Map<String, Double> valuesAfter = values(
        scenario.with(address, highestValue),
        componentName(address)
      );
      assertThat(valuesBefore).containsKey(key(address));
      assertThat(valuesAfter)
        .hasSameSizeAs(valuesBefore)
        .containsEntry(key(address), highestValue.doubleValue());
    });
  }

  @Test
  void onlyNonZeroCatchabilitiesAreCalibrated() {
    final Scenario scenario = scenario();
    final Set<String> nonZeroCatchabilityKeys = values(scenario, CATCHABILITIES)
      .entrySet()
      .stream()
      .filter(entry -> entry.getValue() > 0)
      .map(Map.Entry::getKey)
      .collect(toSet());

    assertThat(calibratedKeys(scenario, CATCHABILITIES)).isEqualTo(
      nonZeroCatchabilityKeys
    );
  }

  @Test
  void everyGearsLearningAndExplorationAreCalibrated() {
    final Scenario scenario = scenario();
    final Set<String> gearCodes = Table.read()
      .csv(INPUT_PATH.resolve("fleet_register.csv").toFile())
      .stream()
      .map(row -> row.getString("main_fishing_gear"))
      .collect(toSet());

    assertThat(LEARNING_AND_EXPLORATION_COMPONENT_NAMES).allSatisfy(
      componentName ->
        assertThat(calibratedKeys(scenario, componentName)).isEqualTo(gearCodes)
    );
  }

  @Test
  void theSearchCoversTheScenariosOwnValues() {
    final Scenario scenario = scenario();

    parameterRanges(scenario).forEach((address, range) ->
      assertThat(values(scenario, componentName(address)).get(key(address)))
        .as(address)
        .isBetween(range.decode(0).doubleValue(), range.decode(1).doubleValue())
    );
  }

  @Test
  void theStartingCandidateHasTheScenariosOwnValues() {
    final Scenario scenario = scenario();
    final var ranges = parameterRanges(scenario);
    final var startingCandidate = startingCandidate(scenario);

    assertThat(startingCandidate).containsOnlyKeys(ranges.keySet());
    startingCandidate.forEach((address, value) -> {
      assertThat(value)
        .as(address)
        .isEqualTo(values(scenario, componentName(address)).get(key(address)));
      // The search can only start from a value within its range
      assertThat(ranges.get(address).encode(value))
        .as(address)
        .isBetween(0.0, 1.0);
    });
  }

  // Run years 2 to 5: the first year is the warm-up
  @Test
  void everyCalibratedCatchabilityHasATargetInEachScoredYear() {
    final Set<String> calibratedCatchabilityKeys = calibratedKeys(
      scenario(),
      CATCHABILITIES
    );
    final Map<Integer, Set<String>> targetedKeysByYear = scoredTargetLandings()
      .keySet()
      .stream()
      .collect(
        groupingBy(
          LandingsAccumulator.Key::getYear,
          mapping(AnchovyBayCalibrationTest::catchabilityKey, toSet())
        )
      );

    final int startYear = START_DATE.getYear();
    assertThat(targetedKeysByYear).containsOnlyKeys(
      startYear + 1,
      startYear + 2,
      startYear + 3,
      startYear + 4
    );
    assertThat(targetedKeysByYear.values()).allSatisfy(targetedKeys ->
      assertThat(targetedKeys).isEqualTo(calibratedCatchabilityKeys)
    );
  }

  // Targets filed under other keys than the simulated landings would read as
  // no landings whatever the candidate. Both ends of every range must run too.
  // Sealers leave port only in March and April, and theirs is the only
  // catchability whose range ends at 1, so the simulation starts in March.
  @ParameterizedTest
  @ValueSource(doubles = { 0, 1 })
  void vesselsLandTargetedCatchesAtBothEndsOfTheRanges(final double allele) {
    Scenario scenario = scenario().withStartingDateTime(
      START_DATE.withMonth(3).atStartOfDay()
    );
    for (final var entry : parameterRanges(scenario).entrySet()) {
      scenario = scenario.with(entry.getKey(), entry.getValue().decode(allele));
    }
    final Simulation simulation = scenario.startNewSimulation(1);
    try {
      simulation.getTemporalSchedule().stepFor(simulation, Period.ofDays(7));
      final var simulatedLandings = simulation
        .getComponent(LandingsAccumulator.class)
        .get();

      assertThat(simulatedLandings.keySet())
        .extracting(LandingsAccumulator.Key::getGearCode)
        .contains("MHI");
      assertThat(simulatedLandings.keySet()).isSubsetOf(
        readTargetLandings(INPUT_PATH.resolve("target_landings.csv")).keySet()
      );

      final var unsoldKey = new LandingsAccumulator.Key(1999, "none", "none");
      final var soldLandings = simulatedLandings.entrySet().iterator().next();
      assertThat(landings(simulation, Set.of(soldLandings.getKey(), unsoldKey)))
        .containsEntry(soldLandings.getKey(), soldLandings.getValue())
        .containsEntry(unsoldKey, 0.0);
    } finally {
      simulation.finish();
    }
  }

  private static Set<String> calibratedKeys(
    final Scenario scenario,
    final String componentName
  ) {
    return parameterRanges(scenario)
      .keySet()
      .stream()
      .filter(address -> componentName(address).equals(componentName))
      .map(AnchovyBayCalibrationTest::key)
      .collect(toSet());
  }

  private static String catchabilityKey(
    final LandingsAccumulator.Key landingsKey
  ) {
    return landingsKey.getGearCode() + ";" + landingsKey.getSpeciesKey();
  }

  private static String componentName(final String address) {
    return address.substring(0, address.indexOf('.'));
  }

  private static String key(final String address) {
    return address.substring(address.indexOf('(') + 1, address.length() - 1);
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

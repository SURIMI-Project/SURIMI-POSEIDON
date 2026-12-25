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

import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibrationPilot.monthlyLandings;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayCalibrationPilot.seedsNeeded;
import static org.assertj.core.api.Assertions.assertThat;

import eu.project.surimi.poseidon.calibration.LandingsAccumulator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AnchovyBayCalibrationPilotTest {

  @Test
  void enoughSeedsBringTheStandardErrorToFivePercentOfTheTarget() {
    // 10 / sqrt(4) = 5, which is 5% of 100
    assertThat(seedsNeeded(10, 100)).isEqualTo(4);
    assertThat(seedsNeeded(10.1, 100)).isEqualTo(5);
  }

  // 5 kg every month of the first year, 7 kg every month of the second
  @Test
  void eachMonthHasItsOwnLandingsAcrossTheEndOfAYear() {
    final int firstYear = AnchovyBayScenario.START_DATE.getYear();
    final var first = new LandingsAccumulator.Key(firstYear, "a", "b");
    final var second = new LandingsAccumulator.Key(firstYear + 1, "a", "b");
    final List<Map<LandingsAccumulator.Key, Double>> cumulativeLandingsByMonth =
      new ArrayList<>();
    for (int month = 1; month <= 24; month++) {
      cumulativeLandingsByMonth.add(
        Map.of(
          first,
          5.0 * Math.min(month, 12),
          second,
          7.0 * Math.max(month - 12, 0)
        )
      );
    }

    for (int i = 0; i < 24; i++) {
      assertThat(monthlyLandings(cumulativeLandingsByMonth, i)).isEqualTo(
        i < 12 ? Map.of(first, 5.0) : Map.of(second, 7.0)
      );
    }
  }

  @Test
  void oneSeedIsNeededWhenSeedsAgree() {
    assertThat(seedsNeeded(0, 100)).isEqualTo(1);
  }
}

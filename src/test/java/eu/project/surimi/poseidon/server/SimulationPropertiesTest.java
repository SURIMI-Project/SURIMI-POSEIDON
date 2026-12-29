/*
 * POSEIDON: an agent-based model of fisheries
 * Copyright (c) 2025, University of Oxford.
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

package eu.project.surimi.poseidon.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static uk.ac.ox.poseidon.core.utils.Measurements.parseMassUnit;

import java.time.Period;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SimulationPropertiesTest {

  private static final SimulationManager.SimulationProperties GRAM_PROPERTIES =
    new SimulationManager.SimulationProperties(
      Period.ofMonths(1),
      parseMassUnit("g"),
      Set.of(),
      Set.of(),
      Set.of(),
      Set.of()
    );

  private static final SimulationManager.SimulationProperties TONNE_PROPERTIES =
    new SimulationManager.SimulationProperties(
      Period.ofMonths(1),
      parseMassUnit("t"),
      Set.of(),
      Set.of(),
      Set.of(),
      Set.of()
    );

  @Test
  void convertsKgToContractMassUnit() {
    assertThat(GRAM_PROPERTIES.convertKgToContractMassUnit(2.5)).isCloseTo(
      2500.0,
      within(1e-9)
    );
  }

  @Test
  void convertsContractMassUnitToKg() {
    assertThat(GRAM_PROPERTIES.convertContractMassUnitToKg(2500.0)).isCloseTo(
      2.5,
      within(1e-9)
    );
  }

  @Test
  void preservesInfinityAndNaNWhenConvertingFromTonnesToKg() {
    assertThat(
      TONNE_PROPERTIES.convertContractMassUnitToKg(Double.POSITIVE_INFINITY)
    ).isEqualTo(Double.POSITIVE_INFINITY);
    assertThat(
      TONNE_PROPERTIES.convertContractMassUnitToKg(Double.NEGATIVE_INFINITY)
    ).isEqualTo(Double.NEGATIVE_INFINITY);
    assertThat(
      TONNE_PROPERTIES.convertContractMassUnitToKg(Double.NaN)
    ).isNaN();
  }
}

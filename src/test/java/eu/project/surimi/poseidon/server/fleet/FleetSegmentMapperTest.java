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

package eu.project.surimi.poseidon.server.fleet;

import static eu.project.surimi.poseidon.server.fleet.Factories.fleetSegmentMapper;
import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.ac.ox.poseidon.core.Scope.GLOBAL_SCOPE;
import static uk.ac.ox.poseidon.core.Scope.resolve;
import static uk.ac.ox.poseidon.core.functions.Factories.intervalLabel;
import static uk.ac.ox.poseidon.fishing.vessels.reporters.attributes.Factories.doubleAttribute;
import static uk.ac.ox.poseidon.fishing.vessels.reporters.attributes.Factories.stringAttribute;

import java.util.Map;
import org.junit.jupiter.api.Test;
import uk.ac.ox.poseidon.core.HasAttributes;

class FleetSegmentMapperTest {

  private final FleetSegmentMapper mapper = resolve(
    fleetSegmentMapper(
      stringAttribute("main_fishing_gear"),
      stringAttribute("country_of_registration"),
      intervalLabel(
        doubleAttribute("loa"),
        entry("VL1218", 12.0),
        entry("VL1824", 18.0)
      ),
      "Industrial"
    ),
    GLOBAL_SCOPE
  ).get();

  @Test
  void mapsGearCountryLengthScaleAndModel() {
    final HasAttributes vessel = () ->
      Map.of(
        "main_fishing_gear",
        "OTB",
        "country_of_registration",
        "ESP",
        "loa",
        18.5
      );

    assertThat(mapper.apply(vessel, null)).isEqualTo(
      new FleetSegment("OTB", "VL1824", "Industrial", "ESP", "POSEIDON")
    );
  }

  @Test
  void aLengthOutsideEveryClassHasNoClass() {
    final HasAttributes vessel = () ->
      Map.of(
        "main_fishing_gear",
        "OTB",
        "country_of_registration",
        "ESP",
        "loa",
        9.0
      );

    final FleetSegment fleetSegment = mapper.apply(vessel, null);

    assertThat(fleetSegment.getCountryCode()).isEqualTo("ESP");
    assertThat(fleetSegment.getVesselLengthClass()).isNull();
  }

  @Test
  void anAbsentAttributeIsAnError() {
    final HasAttributes vessel = () ->
      Map.of("main_fishing_gear", "OTB", "loa", 18.5);

    assertThatThrownBy(() -> mapper.apply(vessel, null))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessageContaining("country_of_registration");
  }
}

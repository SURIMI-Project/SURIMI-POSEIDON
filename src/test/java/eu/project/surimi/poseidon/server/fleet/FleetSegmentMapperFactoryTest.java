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
import static uk.ac.ox.poseidon.core.Scope.GLOBAL_SCOPE;
import static uk.ac.ox.poseidon.core.Scope.resolve;
import static uk.ac.ox.poseidon.core.functions.Factories.intervalLabel;
import static uk.ac.ox.poseidon.fishing.vessels.reporters.attributes.Factories.doubleAttribute;
import static uk.ac.ox.poseidon.fishing.vessels.reporters.attributes.Factories.stringAttribute;

import java.util.Map;
import org.junit.jupiter.api.Test;
import uk.ac.ox.poseidon.core.HasAttributes;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.core.Scope;
import uk.ac.ox.poseidon.io.ScenarioLoader;
import uk.ac.ox.poseidon.io.ScenarioWriter;

class FleetSegmentMapperFactoryTest {

  @Test
  void buildsMapperFromConfiguredValues() {
    final FleetSegmentMapperFactory<Scope> factory = fleetSegmentMapper(
      stringAttribute("main_fishing_gear"),
      stringAttribute("country_of_registration"),
      intervalLabel(doubleAttribute("loa"), entry("VL0612", 0.0)),
      "Industrial"
    );

    final HasAttributes vessel = () ->
      Map.of(
        "main_fishing_gear",
        "OTB",
        "country_of_registration",
        "ESP",
        "loa",
        6.5
      );

    assertThat(
      resolve(factory, GLOBAL_SCOPE).get().apply(vessel, null)
    ).isEqualTo(
      new FleetSegment("OTB", "VL0612", "Industrial", "ESP", "POSEIDON")
    );
  }

  @Test
  void mapsVesselWithoutLengthClassOrScale() {
    final FleetSegmentMapperFactory<Scope> factory = fleetSegmentMapper(
      stringAttribute("main_fishing_gear"),
      stringAttribute("country_of_registration")
    );
    final HasAttributes vessel = () ->
      Map.of("main_fishing_gear", "PS", "country_of_registration", "ESP");

    final FleetSegment segment = resolve(factory, GLOBAL_SCOPE)
      .get()
      .apply(vessel, null);

    assertThat(segment).isEqualTo(
      new FleetSegment("PS", null, null, "ESP", "POSEIDON")
    );
  }

  @Test
  void roundTripsFactoryWithoutLengthClassThroughScenarioYaml() {
    final String yaml = new ScenarioWriter().write(
      Scenario.builder()
        .component(
          "fleetSegmentMapper",
          fleetSegmentMapper(
            stringAttribute("main_fishing_gear"),
            stringAttribute("country_of_registration")
          )
        )
        .build()
    );

    @SuppressWarnings("unchecked")
    final var loaded = (FleetSegmentMapperFactory<Scope>) new ScenarioLoader(
      "eu.project.surimi"
    )
      .load(yaml)
      .getComponents()
      .get("fleetSegmentMapper");
    final HasAttributes vessel = () ->
      Map.of("main_fishing_gear", "PS", "country_of_registration", "ESP");

    assertThat(loaded.getVesselLengthClass()).isNull();
    assertThat(
      resolve(loaded, GLOBAL_SCOPE).get().apply(vessel, null)
    ).isEqualTo(new FleetSegment("PS", null, null, "ESP", "POSEIDON"));
  }

  @Test
  void supportsAlternativeConfiguredValues() {
    final FleetSegmentMapperFactory<Scope> factory = fleetSegmentMapper(
      stringAttribute("gear"),
      stringAttribute("flag_state"),
      intervalLabel(doubleAttribute("lbp"), entry("VL1218", 12.0)),
      "Artisanal"
    );

    final HasAttributes vessel = () ->
      Map.of("gear", "PS", "flag_state", "FRA", "lbp", 13.0);

    assertThat(
      resolve(factory, GLOBAL_SCOPE).get().apply(vessel, null)
    ).isEqualTo(
      new FleetSegment("PS", "VL1218", "Artisanal", "FRA", "POSEIDON")
    );
  }
}

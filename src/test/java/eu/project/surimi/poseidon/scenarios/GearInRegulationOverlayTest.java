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

package eu.project.surimi.poseidon.scenarios;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.ac.ox.poseidon.core.Scope.resolve;

import com.google.common.collect.ImmutableMap;
import eu.project.surimi.poseidon.scenarios.northwesternmed.NorthwesternMedScenario;
import eu.project.surimi.poseidon.scenarios.northwesternmed.NorthwesternMedScenarioWithUI;
import eu.project.surimi.poseidon.scenarios.stylisedtrawl.StylisedTrawlFisheryScenario;
import eu.project.surimi.poseidon.scenarios.stylisedtrawl.StylisedTrawlFisheryScenarioWithUI;
import java.lang.reflect.Field;
import java.time.Period;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import uk.ac.ox.poseidon.core.AgentScope;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.core.utils.ObjectFactory;
import uk.ac.ox.poseidon.fishing.vessels.Fleet;
import uk.ac.ox.poseidon.fishing.vessels.Vessel;
import uk.ac.ox.poseidon.fishing.vessels.gears.IndexedBiomassCatchabilityGear;
import uk.ac.ox.poseidon.gui.DisplayWrapper2D;
import uk.ac.ox.poseidon.gui.ScenarioWithUI;
import uk.ac.ox.poseidon.gui.portrayals.RegulationGridPortrayalFactory;
import uk.ac.ox.poseidon.gui.portrayals.SimpleFieldPortrayalFactory;

class GearInRegulationOverlayTest {

  @Test
  void theNorthwesternMedOverlayReadsTheVesselsCalibratedGear()
    throws ReflectiveOperationException {
    final var original = new NorthwesternMedScenario().get();
    final var catchabilities = (Map<?, ?>) original
      .component("purseSeinerCatchabilities", ObjectFactory.class)
      .getValue();
    final var changedCatchabilities = catchabilities
      .keySet()
      .stream()
      .collect(ImmutableMap.toImmutableMap(key -> key, _ -> 0.25));
    final var derived = original.with(
      "purseSeinerCatchabilities.value",
      changedCatchabilities
    );
    final var overlay = overlayOf(new NorthwesternMedScenarioWithUI(derived));
    final var simulation = derived.startNewSimulation(1);
    try {
      simulation.getTemporalSchedule().stepFor(simulation, Period.ofDays(1));
      final var vessel = presentVesselWithGear(simulation, "PS");
      final var gear = (IndexedBiomassCatchabilityGear) gearInOverlay(
        overlay,
        simulation,
        vessel
      );

      assertThat(gear).isSameAs(
        resolve(
          overlay.getGear(),
          AgentScope.of(SimulationScope.of(simulation), vessel)
        ).get()
      );
      assertThat(gear.getProportions().getDouble(0)).isEqualTo(0.25);
    } finally {
      simulation.finish();
    }
  }

  @Test
  void theStylisedTrawlOverlayReadsTheFixedGearBuiltForEachVessel()
    throws ReflectiveOperationException {
    final var scenario = new StylisedTrawlFisheryScenario().get();
    final var overlay = overlayOf(
      new StylisedTrawlFisheryScenarioWithUI(scenario)
    );
    final var simulation = scenario.startNewSimulation(1);
    try {
      simulation.getTemporalSchedule().stepFor(simulation, Period.ofDays(1));
      final var vessel = presentVesselWithGear(simulation, "OTB");

      assertThat(gearInOverlay(overlay, simulation, vessel)).isSameAs(
        resolve(
          overlay.getGear(),
          AgentScope.of(SimulationScope.of(simulation), vessel)
        ).get()
      );
    } finally {
      simulation.finish();
    }
  }

  private static Vessel presentVesselWithGear(
    final Simulation simulation,
    final String gearCode
  ) {
    return simulation
      .getComponent(Fleet.class)
      .getVessels()
      .stream()
      .filter(Vessel::isPresent)
      .filter(vessel ->
        gearCode.equals(vessel.getAttributes().get("main_fishing_gear"))
      )
      .findFirst()
      .orElseThrow();
  }

  private static RegulationGridPortrayalFactory overlayOf(
    final ScenarioWithUI ui
  ) throws ReflectiveOperationException {
    final Field displays = ScenarioWithUI.class.getDeclaredField("displays");
    displays.setAccessible(true);
    final Object display = ((List<?>) displays.get(ui)).getFirst();
    final Field portrayals = DisplayWrapper2D.class.getDeclaredField(
      "fieldPortrayalFactories"
    );
    portrayals.setAccessible(true);
    return ((List<?>) portrayals.get(display))
      .stream()
      .filter(SimpleFieldPortrayalFactory.class::isInstance)
      .map(factory -> ((SimpleFieldPortrayalFactory<?>) factory).getPortrayal())
      .filter(RegulationGridPortrayalFactory.class::isInstance)
      .map(RegulationGridPortrayalFactory.class::cast)
      .findFirst()
      .orElseThrow();
  }

  private static Object gearInOverlay(
    final RegulationGridPortrayalFactory overlay,
    final Simulation simulation,
    final Vessel vessel
  ) throws ReflectiveOperationException {
    final var portrayal = resolve(
      overlay,
      SimulationScope.of(simulation)
    ).get();
    final var readGear = portrayal
      .getClass()
      .getDeclaredMethod("gearOf", Vessel.class);
    readGear.setAccessible(true);
    return readGear.invoke(portrayal, vessel);
  }
}

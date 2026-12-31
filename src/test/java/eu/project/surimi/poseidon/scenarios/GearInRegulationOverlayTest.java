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
import java.time.Duration;
import java.time.Period;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.SimulationLevelFactory;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.core.utils.ObjectFactory;
import uk.ac.ox.poseidon.fishing.regulations.actions.ExtendedFishingAction;
import uk.ac.ox.poseidon.fishing.vessels.Fleet;
import uk.ac.ox.poseidon.fishing.vessels.Vessel;
import uk.ac.ox.poseidon.fishing.vessels.gears.Gear;
import uk.ac.ox.poseidon.fishing.vessels.gears.IndexedBiomassCatchabilityGear;
import uk.ac.ox.poseidon.geography.grids.Cell;
import uk.ac.ox.poseidon.geography.grids.ModelGrid;
import uk.ac.ox.poseidon.gui.DisplayWrapper2D;
import uk.ac.ox.poseidon.gui.ScenarioWithUI;
import uk.ac.ox.poseidon.gui.portrayals.RegulationGridPortrayalFactory;
import uk.ac.ox.poseidon.gui.portrayals.SimpleFieldPortrayalFactory;
import uk.ac.ox.poseidon.regulations.Regulations;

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
    final var derived = original
      .with("purseSeinerCatchabilities.value", changedCatchabilities)
      .with(
        "purseSeinerRegulations",
        permittingGear(
          gear ->
            gear instanceof final IndexedBiomassCatchabilityGear indexedGear &&
            Double.compare(indexedGear.getProportions().getDouble(0), 0.25) == 0
        )
      )
      .with(
        "bottomTrawlerRegulations",
        permittingGear(gear ->
          gear.getExpectedFishingEventDuration().equals(Duration.ofHours(3))
        )
      );
    final var ui = new NorthwesternMedScenarioWithUI(derived);
    final var simulation = derived.startNewSimulation(1);
    try {
      simulation.getTemporalSchedule().stepFor(simulation, Period.ofDays(1));
      final var seiner = presentVesselWithGear(simulation, "PS");
      final var trawler = presentVesselWithGear(simulation, "OTB");

      assertThat(
        overlayPermits(ui, "Purse seiner regulations", simulation, seiner)
      ).isTrue();
      assertThat(
        overlayPermits(ui, "Bottom trawler regulations", simulation, trawler)
      ).isTrue();
    } finally {
      simulation.finish();
    }
  }

  @Test
  void theStylisedTrawlOverlayReadsTheVesselsGear()
    throws ReflectiveOperationException {
    final var scenario = new StylisedTrawlFisheryScenario()
      .get()
      .with(
        "bottomTrawlerRegulations",
        permittingGear(gear ->
          gear.getExpectedFishingEventDuration().equals(Duration.ofHours(3))
        )
      );
    final var ui = new StylisedTrawlFisheryScenarioWithUI(scenario);
    final var simulation = scenario.startNewSimulation(1);
    try {
      simulation.getTemporalSchedule().stepFor(simulation, Period.ofDays(1));
      final var vessel = presentVesselWithGear(simulation, "OTB");

      assertThat(
        overlayPermits(ui, "Bottom trawler regulations", simulation, vessel)
      ).isTrue();
    } finally {
      simulation.finish();
    }
  }

  @Test
  void buildsTheStylisedTrawlOverlayAtStartup()
    throws ReflectiveOperationException {
    final var scenario = new StylisedTrawlFisheryScenario().get();
    final var ui = new StylisedTrawlFisheryScenarioWithUI(scenario);
    final var simulation = scenario.startNewSimulation(1);
    try {
      final var overlay = overlayOf(ui, "Bottom trawler regulations");
      final var portrayal = resolve(
        overlay,
        SimulationScope.of(simulation)
      ).get();

      assertThat(portrayal.getField()).isNotNull();
    } finally {
      simulation.finish();
    }
  }

  private static SimulationLevelFactory<
    Regulations<ExtendedFishingAction>
  > permittingGear(final Predicate<Gear> gearIsPermitted) {
    return new SimulationLevelFactory<>() {
      @Override
      protected Regulations<ExtendedFishingAction> newInstance(
        final SimulationScope scope
      ) {
        return action -> gearIsPermitted.test(action.getGear());
      }
    };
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
    final ScenarioWithUI ui,
    final String name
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
      .map(SimpleFieldPortrayalFactory.class::cast)
      .filter(factory -> factory.getName().equals(name))
      .map(SimpleFieldPortrayalFactory::getPortrayal)
      .filter(RegulationGridPortrayalFactory.class::isInstance)
      .map(RegulationGridPortrayalFactory.class::cast)
      .findFirst()
      .orElseThrow();
  }

  private static boolean overlayPermits(
    final ScenarioWithUI ui,
    final String overlayName,
    final Simulation simulation,
    final Vessel vessel
  ) throws ReflectiveOperationException {
    final var overlay = overlayOf(ui, overlayName);
    final var legalityCriterion = resolve(
      overlay.getLegalityCriterion(),
      SimulationScope.of(simulation)
    ).get();
    final Cell cell = simulation
      .getComponent(ModelGrid.class)
      .getActiveCells()
      .iterator()
      .next();
    return legalityCriterion.apply(vessel, cell);
  }
}

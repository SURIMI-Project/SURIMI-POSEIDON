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

import ec.util.MersenneTwisterFast;
import eu.project.surimi.poseidon.scenarios.northwesternmed.LocalNorthwesternMedScenario;
import eu.project.surimi.poseidon.scenarios.northwesternmed.NorthwesternMedScenarioWithUI;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.joda.money.CurrencyUnit;
import org.joda.money.Money;
import org.junit.jupiter.api.Test;
import sim.portrayal.DrawInfo2D;
import sim.portrayal.FieldPortrayal2D;
import sim.util.Double2D;
import uk.ac.ox.poseidon.core.Factory;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.fishing.vessels.Fleet;
import uk.ac.ox.poseidon.fishing.vessels.Vessel;
import uk.ac.ox.poseidon.gui.DisplayWrapper2D;
import uk.ac.ox.poseidon.gui.ScenarioWithUI;
import uk.ac.ox.poseidon.gui.SimulationWithUI;
import uk.ac.ox.poseidon.gui.portrayals.NamedPortrayal;

class NorthwesternMedGuiEquivalenceTest {

  private static final long SEED = 42L;
  private static final int FRAMES = 288;

  @Test
  void guiRunDrawingVisibleLayersMatchesHeadlessRunAtEveryFrame()
    throws ReflectiveOperationException {
    final Scenario scenario = new LocalNorthwesternMedScenario().get();
    final DisplayWrapper2D display = displayOf(scenario);
    final List<Factory<? super SimulationScope<Void>, ?>> portrayalFactories =
      portrayalFactoriesOf(display);
    final Simulation headlessSimulation = scenario.startNewSimulation(SEED);
    final SimulationWithUI ui = new SimulationWithUI(
      () -> scenario.startNewSimulation(SEED),
      List.of()
    );
    ui.start();
    final Simulation guiSimulation = (Simulation) ui.state;
    final List<FieldPortrayal2D> visiblePortrayals = visiblePortrayals(
      portrayalFactories,
      guiSimulation
    );
    assertThat(visiblePortrayals).isNotEmpty();
    final double width = fieldDouble(display, "width");
    final double height = fieldDouble(display, "height");
    final BufferedImage image = new BufferedImage(
      (int) width,
      (int) height,
      BufferedImage.TYPE_INT_ARGB
    );
    final Rectangle2D.Double bounds = new Rectangle2D.Double(
      0,
      0,
      width,
      height
    );
    ui.scheduleRepeatingImmediatelyAfter(state -> {
      final Graphics2D graphics = image.createGraphics();
      try {
        visiblePortrayals.forEach(portrayal ->
          portrayal.draw(
            portrayal.getField(),
            graphics,
            new DrawInfo2D(bounds, bounds, ui, portrayal, false, 1.0)
          )
        );
      } finally {
        graphics.dispose();
      }
    });

    try {
      for (int frame = 0; frame < FRAMES; frame++) {
        assertThat(ui.step()).isTrue();
        final LocalDateTime frameTime = guiSimulation
          .getTemporalSchedule()
          .now();
        headlessSimulation
          .getTemporalSchedule()
          .stepUntil(headlessSimulation, frameTime);

        assertThat(guiSimulation.getTemporalSchedule().getSteps())
          .as("steps at %s", frameTime)
          .isEqualTo(headlessSimulation.getTemporalSchedule().getSteps());
        assertThat(peekNextDouble(guiSimulation.random))
          .as("next random number at %s", frameTime)
          .isEqualTo(peekNextDouble(headlessSimulation.random));
        assertThat(vesselAccounts(guiSimulation))
          .as("vessel accounts at %s", frameTime)
          .isEqualTo(vesselAccounts(headlessSimulation));
        assertThat(vesselPositions(guiSimulation))
          .as("vessel positions at %s", frameTime)
          .isEqualTo(vesselPositions(headlessSimulation));
      }
    } finally {
      ui.finish();
      headlessSimulation.finish();
    }
  }

  private static double peekNextDouble(final MersenneTwisterFast rng) {
    return ((MersenneTwisterFast) rng.clone()).nextDouble();
  }

  private static Map<String, Map<CurrencyUnit, Money>> vesselAccounts(
    final Simulation simulation
  ) {
    return simulation
      .getComponent(Fleet.class)
      .getVessels()
      .stream()
      .collect(
        Collectors.toMap(Vessel::getId, vessel ->
          Map.copyOf(vessel.getAccount().getBalances())
        )
      );
  }

  private static Map<String, Double2D> vesselPositions(
    final Simulation simulation
  ) {
    return simulation
      .getComponent(Fleet.class)
      .getVessels()
      .stream()
      .filter(Vessel::isPresent)
      .collect(Collectors.toMap(Vessel::getId, Vessel::getPoint));
  }

  private static DisplayWrapper2D displayOf(final Scenario scenario)
    throws ReflectiveOperationException {
    final ScenarioWithUI scenarioWithUI = new NorthwesternMedScenarioWithUI(
      scenario
    );
    final Field displays = ScenarioWithUI.class.getDeclaredField("displays");
    displays.setAccessible(true);
    return (DisplayWrapper2D) (
      (List<?>) displays.get(scenarioWithUI)
    ).getFirst();
  }

  @SuppressWarnings("unchecked")
  private static List<
    Factory<? super SimulationScope<Void>, ?>
  > portrayalFactoriesOf(final DisplayWrapper2D display)
    throws ReflectiveOperationException {
    final Field portrayals = DisplayWrapper2D.class.getDeclaredField(
      "fieldPortrayalFactories"
    );
    portrayals.setAccessible(true);
    return (List<Factory<? super SimulationScope<Void>, ?>>) portrayals.get(
      display
    );
  }

  private static double fieldDouble(final Object target, final String name)
    throws ReflectiveOperationException {
    final Field field = target.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.getDouble(target);
  }

  private static List<FieldPortrayal2D> visiblePortrayals(
    final List<Factory<? super SimulationScope<Void>, ?>> factories,
    final Simulation simulation
  ) {
    final SimulationScope<Void> scope = SimulationScope.of(simulation);
    return factories
      .stream()
      .flatMap(factory -> {
        final Object product = resolve(factory, scope).get();
        return product instanceof final Collection<?> items
          ? items.stream()
          : Stream.of(product);
      })
      .filter(NamedPortrayal.class::isInstance)
      .map(NamedPortrayal.class::cast)
      .filter(NamedPortrayal::isVisible)
      .map(NamedPortrayal::getPortrayal)
      .toList();
  }
}

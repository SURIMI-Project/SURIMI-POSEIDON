/*
 * POSEIDON: an agent-based model of fisheries
 * Copyright (c) 2025-2026, University of Oxford.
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

import static eu.project.surimi.poseidon.scenarios.northwesternmed.NorthwesternMedScenario.BOTTOM_TRAWLER_GEAR_CODE;
import static eu.project.surimi.poseidon.scenarios.northwesternmed.NorthwesternMedScenario.PURSE_SEINE_GEAR_CODE;
import static java.awt.Color.WHITE;
import static java.util.Objects.requireNonNull;
import static uk.ac.ox.poseidon.biology.biomass.Factories.uniformCarryingCapacityGrid;
import static uk.ac.ox.poseidon.core.predicates.Factories.condition;
import static uk.ac.ox.poseidon.core.predicates.Factories.equal;
import static uk.ac.ox.poseidon.core.providers.temporal.Factories.now;
import static uk.ac.ox.poseidon.core.quantities.Factories.massOf;
import static uk.ac.ox.poseidon.core.utils.Factories.listOf;
import static uk.ac.ox.poseidon.fishing.regulations.predicates.Factories.fishingAtCellIsPermitted;
import static uk.ac.ox.poseidon.fishing.vessels.reporters.attributes.Factories.stringAttribute;

import java.util.List;
import org.apache.commons.beanutils.PropertyUtils;
import uk.ac.ox.poseidon.core.AgentScope;
import uk.ac.ox.poseidon.core.ComponentSource;
import uk.ac.ox.poseidon.core.Factory;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.fishing.regulations.actions.ExtendedFishingAction;
import uk.ac.ox.poseidon.fishing.regulations.predicates.FishingAtCellIsPermittedFactory;
import uk.ac.ox.poseidon.fishing.vessels.Vessel;
import uk.ac.ox.poseidon.fishing.vessels.gears.Gear;
import uk.ac.ox.poseidon.gui.DisplayWrapper2D;
import uk.ac.ox.poseidon.gui.ScenarioWithUI;
import uk.ac.ox.poseidon.gui.portrayals.BathymetryFieldPortrayalFactory;
import uk.ac.ox.poseidon.gui.portrayals.CoordinatesPortrayalFactory;
import uk.ac.ox.poseidon.gui.portrayals.MarketGridPortrayalFactory;
import uk.ac.ox.poseidon.gui.portrayals.PortGridPortrayalFactory;
import uk.ac.ox.poseidon.gui.portrayals.RegulationGridPortrayalFactory;
import uk.ac.ox.poseidon.gui.portrayals.SimpleFieldPortrayalFactory;
import uk.ac.ox.poseidon.gui.portrayals.SpeciesBiomassFieldsPortrayalFactory;
import uk.ac.ox.poseidon.gui.portrayals.VesselFieldPortrayalFactory;
import uk.ac.ox.poseidon.regulations.Regulations;

/**
 * GUI wrapper for {@link NorthwesternMedScenario}: displays bathymetry, species
 * biomass, markets, ports, vessels, per-fleet regulation coverage, and grid
 * coordinates over the scenario's model grid.
 */
public class NorthwesternMedScenarioWithUI extends ScenarioWithUI {

  private static final String GEAR_ADDRESS =
    "vesselSpecification.behaviour.entries(PS).children[1].children[0]" +
    ".predicate.predicates[0].action.gear";

  private static final int WIDTH = 1090;
  private static final int HEIGHT = 820;

  // purely a color-scale ceiling for the per-species biomass panel below;
  // decoupled from the scenario's own (now zero-initialized) biomass state.
  // 700 t comfortably covers the largest single-cell biomass value seen across
  // every species and every yearly snapshot in
  // inputs/northwestern_med/biomass_grids.nc (BOY tops out at ~673.9 t), so the
  // scale doesn't clip the most abundant stocks.
  private static final String DISPLAY_CARRYING_CAPACITY = "700000 kg";

  /**
   * @param scenario a {@link NorthwesternMedScenario}, whose components the
   *                 displays look up by name
   */
  public NorthwesternMedScenarioWithUI(final Scenario scenario) {
    super(
      scenario,
      List.of(
        new DisplayWrapper2D(
          "Northwestern Mediterranean Sea",
          List.of(
            new BathymetryFieldPortrayalFactory(
              scenario.component("bathymetricGrid")
            ),
            new SpeciesBiomassFieldsPortrayalFactory(
              scenario.component("biomassGrids"),
              listOf(
                uniformCarryingCapacityGrid(
                  scenario.component("modelGrid"),
                  scenario.component("bathymetricGrid"),
                  massOf(DISPLAY_CARRYING_CAPACITY)
                )
              ),
              false
            ),
            new SimpleFieldPortrayalFactory(
              "Markets",
              new MarketGridPortrayalFactory(scenario.component("marketGrid")),
              true
            ),
            new SimpleFieldPortrayalFactory(
              "Ports",
              new PortGridPortrayalFactory(scenario.component("portGrid")),
              true
            ),
            new SimpleFieldPortrayalFactory(
              "Vessels",
              new VesselFieldPortrayalFactory(
                scenario.component("vesselField")
              ),
              true
            ),
            new SimpleFieldPortrayalFactory(
              "Purse seiner regulations",
              RegulationGridPortrayalFactory.builder()
                .legalityCriterion(
                  fishingAtCellIsPermittedNow(
                    scenario,
                    "purseSeinerRegulations"
                  )
                )
                .vesselField(scenario.component("vesselField"))
                .vesselFilter(
                  condition(
                    stringAttribute("main_fishing_gear"),
                    equal(PURSE_SEINE_GEAR_CODE)
                  )
                )
                .bathymetric(scenario.component("bathymetricGrid"))
                .displayWidth(WIDTH)
                .displayHeight(HEIGHT)
                .build(),
              true
            ),
            new SimpleFieldPortrayalFactory(
              "Bottom trawler regulations",
              RegulationGridPortrayalFactory.builder()
                .legalityCriterion(
                  fishingAtCellIsPermittedNow(
                    scenario,
                    "bottomTrawlerRegulations"
                  )
                )
                .vesselField(scenario.component("vesselField"))
                .vesselFilter(
                  condition(
                    stringAttribute("main_fishing_gear"),
                    equal(BOTTOM_TRAWLER_GEAR_CODE)
                  )
                )
                .bathymetric(scenario.component("bathymetricGrid"))
                .displayWidth(WIDTH)
                .displayHeight(HEIGHT)
                .build(),
              true
            ),
            new SimpleFieldPortrayalFactory(
              "Coordinates",
              new CoordinatesPortrayalFactory(
                scenario.component("modelGrid"),
                3
              ),
              true
            )
          ),
          WIDTH,
          HEIGHT,
          WHITE
        )
      )
    );
  }

  @SuppressWarnings("unchecked")
  private static FishingAtCellIsPermittedFactory fishingAtCellIsPermittedNow(
    final Scenario scenario,
    final String regulationsName
  ) {
    // Scenario.component types every factory as needing SimulationScope<Void>;
    // regulations are built the same way in any simulation scope.
    final Factory<?, ?> regulations = scenario.component(regulationsName);
    return fishingAtCellIsPermitted(
      gearOf(scenario),
      (Factory<
        SimulationScope<?>,
        Regulations<? super ExtendedFishingAction>
      >) regulations,
      now()
    );
  }

  // A vessel's gear is found by its source, so the source must be the supplied
  // scenario's own: a derived scenario has other factories.
  @SuppressWarnings("unchecked")
  private static ComponentSource<
    ? super AgentScope<Vessel>,
    ? extends Gear
  > gearOf(final Scenario scenario) {
    final int separator = GEAR_ADDRESS.indexOf('.');
    final Object specification = scenario
      .getComponents()
      .get(GEAR_ADDRESS.substring(0, separator));
    try {
      return (ComponentSource<
        ? super AgentScope<Vessel>,
        ? extends Gear
      >) requireNonNull(
        PropertyUtils.getProperty(
          specification,
          GEAR_ADDRESS.substring(separator + 1)
        )
      );
    } catch (final ReflectiveOperationException | RuntimeException exception) {
      throw new IllegalArgumentException(
        "Cannot read scenario gear at " + GEAR_ADDRESS,
        exception
      );
    }
  }

  /**
   * Opens the GUI for a freshly built {@link LocalNorthwesternMedScenario}.
   */
  static void main(final String[] args) {
    final NorthwesternMedScenarioWithUI northwesternMedScenarioWithUI =
      new NorthwesternMedScenarioWithUI(
        new LocalNorthwesternMedScenario().get()
      );
    northwesternMedScenarioWithUI.createController();
  }
}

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

package eu.project.surimi.poseidon.scenarios;

import static java.util.Objects.requireNonNull;
import static uk.ac.ox.poseidon.core.providers.temporal.Factories.now;
import static uk.ac.ox.poseidon.fishing.regulations.predicates.Factories.fishingAtCellIsPermitted;

import org.apache.commons.beanutils.PropertyUtils;
import uk.ac.ox.poseidon.core.AgentScope;
import uk.ac.ox.poseidon.core.ComponentSource;
import uk.ac.ox.poseidon.core.DerivedLevelFactory;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.fishing.regulations.predicates.FishingAtCellIsPermittedFactory;
import uk.ac.ox.poseidon.fishing.vessels.Vessel;
import uk.ac.ox.poseidon.fishing.vessels.gears.Gear;

/**
 * The legality criteria that the scenarios' GUIs give their regulation grids.
 */
public final class LegalityCriteria {

  private LegalityCriteria() {}

  /**
   * @param scenario        the scenario displayed
   * @param gearAddress     the address in {@code scenario} of the gear of the
   *                        vessels asked about, starting at a component's name
   * @param regulationsName the name of the regulations' component in
   *                        {@code scenario}
   * @return a {@link DerivedLevelFactory} for a reporter of whether the
   *         regulations permit a vessel to fish at a cell at the present
   *         date-time
   * @throws IllegalArgumentException if {@code scenario} has no gear at
   *                                  {@code gearAddress}
   */
  public static FishingAtCellIsPermittedFactory fishingAtCellIsPermittedNow(
    final Scenario scenario,
    final String gearAddress,
    final String regulationsName
  ) {
    return fishingAtCellIsPermitted(
      gearAt(scenario, gearAddress),
      scenario.component(regulationsName),
      now()
    );
  }

  // A vessel's gear is found by its source, so the source must be the supplied
  // scenario's own: a derived scenario has other factories.
  @SuppressWarnings("unchecked")
  private static ComponentSource<
    ? super AgentScope<Vessel>,
    ? extends Gear
  > gearAt(final Scenario scenario, final String gearAddress) {
    try {
      final int separator = gearAddress.indexOf('.');
      final Object componentFactory = scenario
        .getComponents()
        .get(gearAddress.substring(0, separator));
      return (ComponentSource<
        ? super AgentScope<Vessel>,
        ? extends Gear
      >) requireNonNull(
        PropertyUtils.getProperty(
          componentFactory,
          gearAddress.substring(separator + 1)
        )
      );
    } catch (final ReflectiveOperationException | RuntimeException exception) {
      throw new IllegalArgumentException(
        "Cannot read scenario gear at " + gearAddress,
        exception
      );
    }
  }
}

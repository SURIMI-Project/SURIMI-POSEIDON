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

package eu.project.surimi.poseidon.regulations;

import static lombok.AccessLevel.PACKAGE;
import static uk.ac.ox.poseidon.core.Scope.resolve;

import eu.project.surimi.poseidon.server.fleet.FleetSegmentMapper;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import uk.ac.ox.poseidon.core.Factory;
import uk.ac.ox.poseidon.core.SimulationLevelFactory;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.fishing.tasks.fishing.FishingEventAccumulator;

/**
 * Factory for {@link TotalAllowableCatchQuotas} in simulation scope.
 * <p>
 * The regulation depends on a {@link FleetSegmentMapper}, but its lifetime
 * remains pinned to the simulation regardless of the mapper factory's own
 * scope.
 */
@Getter
@ToString
@AllArgsConstructor(access = PACKAGE)
@EqualsAndHashCode(callSuper = true)
@SuperBuilder(toBuilder = true)
public class TotalAllowableCatchQuotasFactory
  extends SimulationLevelFactory<TotalAllowableCatchQuotas>
{

  private final Factory<
    ? super SimulationScope<?>,
    ? extends FleetSegmentMapper
  > fleetSegmentMapper;

  @Override
  protected TotalAllowableCatchQuotas newInstance(
    final SimulationScope<Void> scope
  ) {
    final FishingEventAccumulator fishingEventAccumulator =
      new FishingEventAccumulator();
    addListener(scope, fishingEventAccumulator);
    return new TotalAllowableCatchQuotas(
      fishingEventAccumulator,
      resolve(fleetSegmentMapper, scope).get()
    );
  }
}

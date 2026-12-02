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

import static uk.ac.ox.poseidon.core.Scope.resolve;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import java.time.Month;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import uk.ac.ox.poseidon.core.DerivedLevelFactory;
import uk.ac.ox.poseidon.core.Factory;
import uk.ac.ox.poseidon.core.HasAttributes;
import uk.ac.ox.poseidon.core.Reporter;
import uk.ac.ox.poseidon.core.ReporterFactory;
import uk.ac.ox.poseidon.core.Scope;
import uk.ac.ox.poseidon.fishing.regulations.actions.ExtendedFishingAction;
import uk.ac.ox.poseidon.geography.grids.DoubleGridWrapper;
import uk.ac.ox.poseidon.geography.grids.ModelGrid;

/**
 * Factory for {@link MpaClosurePredicate}, combining MPA grids, closed months,
 * and fleet restrictions, with the gear and country codes read from the
 * attributes an action recorded.
 */
@Getter
@ToString
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@SuperBuilder(toBuilder = true)
public class MpaClosurePredicateFactory<S extends Scope>
  extends DerivedLevelFactory<
    S,
    Reporter<Object, ExtendedFishingAction, Boolean>
  >
  implements ReporterFactory<S, Object, ExtendedFishingAction, Boolean>
{

  private final Factory<? super S, ? extends ModelGrid> modelGrid;
  private final Factory<
    ? super S,
    ImmutableMap<String, DoubleGridWrapper>
  > mpaGrids;
  private final Factory<
    ? super S,
    ImmutableMap<String, ImmutableSet<Month>>
  > mpaClosedMonths;
  private final Factory<
    ? super S,
    ImmutableMap<String, ImmutableSet<GearCountry>>
  > mpaFleetRestrictions;
  private final ReporterFactory<
    ? super S,
    ? super HasAttributes,
    ? super Void,
    String
  > gearCode;
  private final ReporterFactory<
    ? super S,
    ? super HasAttributes,
    ? super Void,
    String
  > countryCode;

  @Override
  protected Reporter<Object, ExtendedFishingAction, Boolean> newInstance(
    final S scope
  ) {
    return new MpaClosurePredicate(
      resolve(modelGrid, scope).get(),
      resolve(mpaGrids, scope).get(),
      resolve(mpaClosedMonths, scope).get(),
      resolve(mpaFleetRestrictions, scope).get(),
      resolve(gearCode, scope).get(),
      resolve(countryCode, scope).get()
    );
  }
}

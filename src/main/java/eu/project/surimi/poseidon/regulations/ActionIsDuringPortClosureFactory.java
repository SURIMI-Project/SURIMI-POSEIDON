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
import com.google.common.collect.ImmutableSortedMap;
import java.time.Year;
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

/**
 * A {@link DerivedLevelFactory} counterpart of {@link ActionIsDuringPortClosure},
 * built via {@link Factories#actionIsDuringPortClosure(Factory, ReporterFactory)}.
 */
@Getter
@ToString
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@SuperBuilder(toBuilder = true)
public class ActionIsDuringPortClosureFactory<S extends Scope>
  extends DerivedLevelFactory<
    S,
    Reporter<Object, ExtendedFishingAction, Boolean>
  >
  implements ReporterFactory<S, Object, ExtendedFishingAction, Boolean>
{

  private final Factory<
    ? super S,
    ImmutableMap<
      String,
      ImmutableMap<
        String,
        ImmutableSortedMap<Year, ImmutableSet<PortClosureWindow>>
      >
    >
  > portClosures;
  private final ReporterFactory<
    ? super S,
    ? super HasAttributes,
    ? super Void,
    String
  > gearCode;

  @Override
  protected Reporter<Object, ExtendedFishingAction, Boolean> newInstance(
    final S scope
  ) {
    return new ActionIsDuringPortClosure(
      resolve(portClosures, scope).get(),
      resolve(gearCode, scope).get()
    );
  }
}

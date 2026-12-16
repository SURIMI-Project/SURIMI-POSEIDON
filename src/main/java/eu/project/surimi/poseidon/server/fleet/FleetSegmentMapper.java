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

import eu.project.surimi.poseidon.server.Server;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import uk.ac.ox.poseidon.core.HasAttributes;
import uk.ac.ox.poseidon.core.Reporter;

/**
 * Maps a vessel's attributes to a {@link FleetSegment}: the vessel's current
 * ones when given a vessel, or the ones an action or a sale recorded when given
 * that action or sale, so that what happened is reported under the segment the
 * vessel was in when it happened.
 *
 * <p>
 * The gear code and country code are read from the attributes, and so is the
 * vessel-length class when its reporter is present: an absent reporter means
 * this scenario's segments have no length class. The scale is a configured
 * constant, absent when this scenario's segments have no scale, and the model
 * is {@link Server#MODEL_NAME}. An absent or {@code null} value is a wildcard,
 * as in {@link FleetSegment#covers(FleetSegment)}: a length outside every
 * length class has no class.
 */
@RequiredArgsConstructor
public final class FleetSegmentMapper
  implements Reporter<HasAttributes, Object, FleetSegment>
{

  private final @NonNull Reporter<
    ? super HasAttributes,
    ? super Void,
    String
  > gearCode;
  private final @NonNull Reporter<
    ? super HasAttributes,
    ? super Void,
    String
  > countryCode;
  private final @Nullable Reporter<
    ? super HasAttributes,
    ? super Void,
    String
  > vesselLengthClass;
  private final @Nullable String scale;

  @Override
  public FleetSegment apply(
    @NonNull final HasAttributes subject,
    final Object argument
  ) {
    return new FleetSegment(
      gearCode.apply(subject, null),
      vesselLengthClass == null ? null : vesselLengthClass.apply(subject, null),
      scale,
      countryCode.apply(subject, null),
      Server.MODEL_NAME
    );
  }
}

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

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static lombok.AccessLevel.PACKAGE;
import static uk.ac.ox.poseidon.core.Scope.resolve;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.ImmutableSortedMap;
import java.time.Year;
import java.util.LinkedHashMap;
import java.util.Map.Entry;
import java.util.TreeMap;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import tech.tablesaw.api.Table;
import uk.ac.ox.poseidon.core.DerivedLevelFactory;
import uk.ac.ox.poseidon.core.Factory;
import uk.ac.ox.poseidon.core.Scope;

/**
 * Reads a table of {@code (port_code, gear_code, season, start_date, end_date)}
 * rows and groups it by port, then by gear, then by season, into the date
 * windows that gear is closed for at that port in each season. A season is
 * labelled by a year, and may hold several windows (a winter closure and a
 * spring one, say); a window may start in the year before its label, as a
 * closure running from December into January does. Seasons are in order. A
 * port/gear pair with no rows is simply absent from the result.
 */
@Getter
@ToString
@AllArgsConstructor(access = PACKAGE)
@EqualsAndHashCode(callSuper = true)
@SuperBuilder(toBuilder = true)
public class PortClosuresFactory<S extends Scope> extends DerivedLevelFactory<
  S,
  ImmutableMap<
    String,
    ImmutableMap<
      String,
      ImmutableSortedMap<Year, ImmutableSet<PortClosureWindow>>
    >
  >
> {

  private final Factory<? super S, Table> table;
  private final String portCodeColumnName;
  private final String gearCodeColumnName;
  private final String seasonColumnName;
  private final String startDateColumnName;
  private final String endDateColumnName;

  @Override
  protected ImmutableMap<
    String,
    ImmutableMap<
      String,
      ImmutableSortedMap<Year, ImmutableSet<PortClosureWindow>>
    >
  > newInstance(final S scope) {
    return resolve(table, scope)
      .get()
      .stream()
      .collect(
        groupingBy(
          row -> row.getString(portCodeColumnName),
          LinkedHashMap::new,
          groupingBy(
            row -> row.getString(gearCodeColumnName),
            LinkedHashMap::new,
            groupingBy(
              row -> Year.of(row.getInt(seasonColumnName)),
              TreeMap::new,
              mapping(
                row ->
                  new PortClosureWindow(
                    row.getDate(startDateColumnName),
                    row.getDate(endDateColumnName)
                  ),
                toImmutableSet()
              )
            )
          )
        )
      )
      .entrySet()
      .stream()
      .collect(
        toImmutableMap(Entry::getKey, portEntry ->
          portEntry
            .getValue()
            .entrySet()
            .stream()
            .collect(
              toImmutableMap(Entry::getKey, gearEntry ->
                ImmutableSortedMap.copyOfSorted(gearEntry.getValue())
              )
            )
        )
      );
  }
}

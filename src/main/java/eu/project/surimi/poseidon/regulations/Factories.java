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

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.ImmutableSortedMap;
import eu.project.surimi.poseidon.server.fleet.FleetSegmentMapper;
import java.time.Month;
import java.time.Year;
import tech.tablesaw.api.Table;
import uk.ac.ox.poseidon.core.Factory;
import uk.ac.ox.poseidon.core.HasAttributes;
import uk.ac.ox.poseidon.core.ReporterFactory;
import uk.ac.ox.poseidon.core.Scope;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.geography.grids.DoubleGridWrapper;
import uk.ac.ox.poseidon.geography.grids.ModelGrid;

/**
 * Static entry points for building this package's regulation factories,
 * mirroring the YAML factory-method convention used throughout POSEIDON
 * scenarios.
 */
public final class Factories {

  private Factories() {}

  /**
   * @return a {@link TotalAllowableCatchQuotasFactory} using the given fleet
   *         segment mapper.
   */
  public static TotalAllowableCatchQuotasFactory totalAllowableCatchQuotas(
    final Factory<
      ? super SimulationScope<?>,
      ? extends FleetSegmentMapper
    > fleetSegmentMapper
  ) {
    return new TotalAllowableCatchQuotasFactory(fleetSegmentMapper);
  }

  /**
   * @return a {@link MpaClosedMonthsFromTableFactory} reading the given table
   *         columns.
   */
  public static <S extends Scope> MpaClosedMonthsFromTableFactory<S> mpaClosedMonths(
    final Factory<? super S, Table> table,
    final String mpaIdColumnName,
    final String monthColumnName,
    final String closedColumnName
  ) {
    return new MpaClosedMonthsFromTableFactory<>(
      table,
      mpaIdColumnName,
      monthColumnName,
      closedColumnName
    );
  }

  /**
   * @return a {@link MpaFleetRestrictionsFromTableFactory} reading the given
   *         table columns.
   */
  public static <S extends Scope> MpaFleetRestrictionsFromTableFactory<S> mpaFleetRestrictions(
    final Factory<? super S, Table> table,
    final String mpaIdColumnName,
    final String gearCodeColumnName,
    final String countryCodeColumnName
  ) {
    return new MpaFleetRestrictionsFromTableFactory<>(
      table,
      mpaIdColumnName,
      gearCodeColumnName,
      countryCodeColumnName
    );
  }

  /**
   * @param gearCode    the gear code, read from the attributes an action
   *                    recorded
   * @param countryCode the country code, read from the attributes an action
   *                    recorded
   * @return a {@link ActionIsInClosedMpaFactory} combining MPA grids, closed
   *         months, and fleet restrictions into a single fishing-action
   *         predicate.
   */
  public static <S extends Scope> ActionIsInClosedMpaFactory<S> actionIsInClosedMpa(
    final Factory<? super S, ? extends ModelGrid> modelGrid,
    final Factory<? super S, ImmutableMap<String, DoubleGridWrapper>> mpaGrids,
    final Factory<
      ? super S,
      ImmutableMap<String, ImmutableSet<Month>>
    > mpaClosedMonths,
    final Factory<
      ? super S,
      ImmutableMap<String, ImmutableSet<GearCountry>>
    > mpaFleetRestrictions,
    final ReporterFactory<
      ? super S,
      ? super HasAttributes,
      ? super Void,
      String
    > gearCode,
    final ReporterFactory<
      ? super S,
      ? super HasAttributes,
      ? super Void,
      String
    > countryCode
  ) {
    return new ActionIsInClosedMpaFactory<>(
      modelGrid,
      mpaGrids,
      mpaClosedMonths,
      mpaFleetRestrictions,
      gearCode,
      countryCode
    );
  }

  /**
   * @return a {@link PortClosuresFromTableFactory} reading the given table
   *         columns.
   */
  public static <S extends Scope> PortClosuresFromTableFactory<S> portClosures(
    final Factory<? super S, Table> table,
    final String portCodeColumnName,
    final String gearCodeColumnName,
    final String seasonColumnName,
    final String startDateColumnName,
    final String endDateColumnName
  ) {
    return new PortClosuresFromTableFactory<>(
      table,
      portCodeColumnName,
      gearCodeColumnName,
      seasonColumnName,
      startDateColumnName,
      endDateColumnName
    );
  }

  /**
   * @param portClosures each home port's closure windows, by gear and season
   * @param gearCode     the gear code, read from the attributes an action
   *                     recorded
   * @return a {@link ActionIsDuringPortClosureFactory} turning port closure windows
   *         into a fishing-action predicate.
   */
  public static <S extends Scope> ActionIsDuringPortClosureFactory<S> actionIsDuringPortClosure(
    final Factory<
      ? super S,
      ImmutableMap<
        String,
        ImmutableMap<
          String,
          ImmutableSortedMap<Year, ImmutableSet<PortClosureWindow>>
        >
      >
    > portClosures,
    final ReporterFactory<
      ? super S,
      ? super HasAttributes,
      ? super Void,
      String
    > gearCode
  ) {
    return new ActionIsDuringPortClosureFactory<>(portClosures, gearCode);
  }
}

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

import static com.google.common.collect.ImmutableSortedMap.toImmutableSortedMap;
import static java.time.ZoneOffset.UTC;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static uk.ac.ox.poseidon.core.Scope.GLOBAL_SCOPE;
import static uk.ac.ox.poseidon.core.Scope.resolve;
import static uk.ac.ox.poseidon.core.testing.GlobalFactory.globally;
import static uk.ac.ox.poseidon.geography.Factories.coordinate;
import static uk.ac.ox.poseidon.geography.ports.Factories.port;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import java.time.Duration;
import java.time.LocalDate;
import java.time.Year;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.threeten.extra.Interval;
import uk.ac.ox.poseidon.fishing.regulations.actions.ExtendedFishingAction;
import uk.ac.ox.poseidon.fishing.vessels.reporters.attributes.StringAttribute;
import uk.ac.ox.poseidon.geography.bathymetry.DefaultBathymetricGrid;
import uk.ac.ox.poseidon.geography.ports.Port;

class ActionIsDuringPortClosureTest {

  private static final String PORT_CODE = "ESBCN";

  @Test
  void forbidsWhenPortGearAndDateMatchAWindow() {
    final var predicate = predicate(window(2024, 1, 1, 2024, 1, 31));
    assertThat(
      predicate.apply(null, action(PORT_CODE, "OTB", LocalDate.of(2024, 1, 15)))
    ).isTrue();
  }

  @Test
  void permitsWhenGearDoesNotMatch() {
    final var predicate = predicate(window(2024, 1, 1, 2024, 1, 31));
    assertThat(
      predicate.apply(null, action(PORT_CODE, "PS", LocalDate.of(2024, 1, 15)))
    ).isFalse();
  }

  @Test
  void permitsWhenDateFallsOutsideTheWindow() {
    final var predicate = predicate(window(2024, 1, 1, 2024, 1, 31));
    assertThat(
      predicate.apply(null, action(PORT_CODE, "OTB", LocalDate.of(2024, 2, 1)))
    ).isFalse();
  }

  @Test
  void permitsForAnUnlistedPort() {
    final var predicate = predicate(window(2024, 1, 1, 2024, 1, 31));
    assertThat(
      predicate.apply(null, action("ESVLC", "OTB", LocalDate.of(2024, 1, 15)))
    ).isFalse();
  }

  @Test
  void forbidsForAFutureYearByExtrapolatingTheLatestWindow() {
    final var predicate = predicate(window(2025, 1, 1, 2025, 1, 31));
    assertThat(
      predicate.apply(null, action(PORT_CODE, "OTB", LocalDate.of(2028, 1, 15)))
    ).isTrue();
  }

  @Test
  void permitsForAFutureYearWhenTheExtrapolatedWindowDoesNotCoverThatDate() {
    final var predicate = predicate(window(2025, 1, 1, 2025, 1, 31));
    assertThat(
      predicate.apply(null, action(PORT_CODE, "OTB", LocalDate.of(2028, 2, 1)))
    ).isFalse();
  }

  @Test
  void permitsWithinTheRecordedSeasonsOutsideTheirWindows() {
    final var predicate = predicate(
      window(2024, 1, 1, 2024, 1, 31),
      window(2025, 3, 1, 2025, 3, 31)
    );
    assertThat(
      predicate.apply(null, action(PORT_CODE, "OTB", LocalDate.of(2025, 1, 15)))
    ).isFalse();
  }

  @Test
  void repeatsEveryWindowOfTheLastSeason() {
    final var predicate = predicate(
      window(2024, 11, 15, 2025, 1, 15),
      window(2025, 4, 1, 2025, 4, 30)
    );
    assertThat(
      predicate.apply(null, action(PORT_CODE, "OTB", LocalDate.of(2027, 1, 10)))
    ).isTrue();
    assertThat(
      predicate.apply(null, action(PORT_CODE, "OTB", LocalDate.of(2027, 4, 10)))
    ).isTrue();
  }

  @Test
  void repeatsAWindowSpanningNewYearFromTheDecemberAfterTheLastSeason() {
    final var predicate = predicate(window(2024, 11, 15, 2025, 1, 15));
    assertThat(
      predicate.apply(null, action(PORT_CODE, "OTB", LocalDate.of(2025, 12, 1)))
    ).isTrue();
  }

  @Test
  void repeatsOnlyTheLastSeason() {
    final var predicate = predicate(
      window(2024, 3, 1, 2024, 3, 31),
      window(2025, 1, 1, 2025, 1, 31)
    );
    assertThat(
      predicate.apply(null, action(PORT_CODE, "OTB", LocalDate.of(2026, 3, 15)))
    ).isFalse();
  }

  @Test
  void judgesTheRecordedHomePortRatherThanARegistrationAttribute() {
    final var predicate = predicate(window(2024, 1, 1, 2024, 1, 31));
    final var action = action(PORT_CODE, "OTB", LocalDate.of(2024, 1, 15));
    when(action.getAttributes()).thenReturn(
      Map.of("place_of_registration", "ESVLC", "main_fishing_gear", "OTB")
    );

    assertThat(predicate.apply(null, action)).isTrue();
  }

  @Test
  void permitsARecordedHomePortOutsideTheClosureDespiteARegistrationAttribute() {
    final var predicate = predicate(window(2024, 1, 1, 2024, 1, 31));
    final var action = action("ESVLC", "OTB", LocalDate.of(2024, 1, 15));
    when(action.getAttributes()).thenReturn(
      Map.of("place_of_registration", PORT_CODE, "main_fishing_gear", "OTB")
    );

    assertThat(predicate.apply(null, action)).isFalse();
  }

  /** Puts each window in the season labelled by its end date's year. */
  private static ActionIsDuringPortClosure predicate(
    final PortClosureWindow... windows
  ) {
    return new ActionIsDuringPortClosure(
      ImmutableMap.of(
        PORT_CODE,
        ImmutableMap.of(
          "OTB",
          Arrays.stream(windows).collect(
            toImmutableSortedMap(
              Comparator.naturalOrder(),
              window -> Year.of(window.getEndDate().getYear()),
              ImmutableSet::of,
              (first, second) ->
                ImmutableSet.<PortClosureWindow>builder()
                  .addAll(first)
                  .addAll(second)
                  .build()
            )
          )
        )
      ),
      new StringAttribute("main_fishing_gear")
    );
  }

  private static PortClosureWindow window(
    final int startYear,
    final int startMonth,
    final int startDay,
    final int endYear,
    final int endMonth,
    final int endDay
  ) {
    return new PortClosureWindow(
      LocalDate.of(startYear, startMonth, startDay),
      LocalDate.of(endYear, endMonth, endDay)
    );
  }

  private static ExtendedFishingAction action(
    final String portCode,
    final String gearCode,
    final LocalDate date
  ) {
    final var startDateTime = date.atStartOfDay();
    final var interval = Interval.of(
      startDateTime.toInstant(UTC),
      Duration.ofHours(1)
    );

    final ExtendedFishingAction action = mock(ExtendedFishingAction.class);
    final var bathymetricGrid = globally(
      new DefaultBathymetricGrid(new double[][] { { 0, -1 }, { 0, -1 } })
    );
    final Port homePort = resolve(
      port(portCode, "Home port", coordinate(0.25, 1.5), bathymetricGrid),
      GLOBAL_SCOPE
    ).get();
    when(action.getHomePort()).thenReturn(homePort);
    when(action.getAttributes()).thenReturn(
      Map.of("main_fishing_gear", gearCode)
    );
    when(action.getInterval()).thenReturn(interval);
    when(action.getStartDateTime()).thenReturn(startDateTime);

    return action;
  }
}

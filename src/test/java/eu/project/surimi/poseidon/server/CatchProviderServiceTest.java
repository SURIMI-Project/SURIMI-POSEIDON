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

package eu.project.surimi.poseidon.server;

import static eu.project.surimi.poseidon.scenarios.minimal.MinimalScenario.SPECIES_CODES;
import static eu.project.surimi.poseidon.server.Server.toTimestamp;
import static eu.project.surimi.poseidon.server.mappers.SpeciesMapper.toProtoSpecies;
import static java.util.function.Function.identity;
import static java.util.stream.Collectors.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.withinPercentage;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import build.buf.gen.surimi.v1.DispositionCell;
import build.buf.gen.surimi.v1.DispositionGrid;
import build.buf.gen.surimi.v1.FleetSegment;
import build.buf.gen.surimi.v1.GetCatchDispositionRequest;
import build.buf.gen.surimi.v1.Items;
import build.buf.gen.surimi.v1.Species;
import com.google.common.collect.Range;
import eu.project.surimi.poseidon.scenarios.minimal.MinimalScenario;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import uk.ac.ox.poseidon.biology.buckets.Bucket;
import uk.ac.ox.poseidon.fishing.catches.disposition.Disposition;
import uk.ac.ox.poseidon.fishing.regulations.actions.ExtendedFishingAction;
import uk.ac.ox.poseidon.fishing.tasks.fishing.FishingActionEvent;
import uk.ac.ox.poseidon.fishing.tasks.fishing.FishingOutcome;
import uk.ac.ox.poseidon.geography.Coordinate;

public class CatchProviderServiceTest extends ServiceTest {

  public CatchProviderServiceTest() {
    super(MinimalScenario.class);
  }

  @Test
  void getCatchDisposition() {
    final String simulationId = initialiseSimulation();
    step(simulationId, START_DATE_TIME);
    // Just check that we get a grid for each contract fleet segment/species
    // combination
    assertThat(
      getDispositionGrids(simulationId)
        .stream()
        .collect(
          groupingBy(
            DispositionGrid::getFleetSegment,
            mapping(grid -> grid.getSpecies().getSpeciesCode(), toSet())
          )
        )
    ).isEqualTo(
      contractItems()
        .getFleetSegmentsList()
        .stream()
        .collect(toMap(identity(), _ -> Set.copyOf(SPECIES_CODES)))
    );
  }

  @Test
  void getCatchDispositionOnlyReportsSpeciesInContract() {
    final Items.Builder items = contractItems();
    final List<Species> contractSpecies = items
      .getSpeciesList()
      .stream()
      .filter(species -> !species.getSpeciesCode().equals("C"))
      .toList();
    final String simulationId = UUID.randomUUID().toString();
    initialiseSimulation(
      simulationId,
      MinimalScenario.class.getSimpleName(),
      items.clearSpecies().addAllSpecies(contractSpecies).build()
    );
    step(simulationId, START_DATE_TIME);
    final Set<String> reportedSpeciesCodes = getDispositionGrids(simulationId)
      .stream()
      .map(grid -> grid.getSpecies().getSpeciesCode())
      .collect(toSet());
    assertThat(reportedSpeciesCodes).containsExactlyInAnyOrder("A", "B");
  }

  @Test
  void getCatchDispositionOnlyReportsFleetSegmentsInContract() {
    final FleetSegment g1 = FleetSegment.newBuilder()
      .setGearCode("G1")
      .setModel(Server.MODEL_NAME)
      .build();
    final String simulationId = UUID.randomUUID().toString();
    initialiseSimulation(
      simulationId,
      MinimalScenario.class.getSimpleName(),
      contractItems().clearFleetSegments().addFleetSegments(g1).build()
    );
    step(simulationId, START_DATE_TIME);
    final Set<FleetSegment> reportedFleetSegments = getDispositionGrids(
      simulationId
    )
      .stream()
      .map(DispositionGrid::getFleetSegment)
      .collect(toSet());
    assertThat(reportedFleetSegments).containsExactly(g1);
  }

  @Test
  void getCatchDispositionReportsLiveAndDeadDiscards() {
    final String simulationId = initialiseSimulation();

    step(simulationId, START_DATE_TIME);

    final List<DispositionGrid> grids = getDispositionGrids(simulationId);
    assertThat(grids)
      .extracting(grid -> grid.getSpecies().getSpeciesCode())
      .contains("A", "B", "C");
    // The vessels keep all their catch but species C, of which a tenth dies
    grids.forEach(grid -> {
      final boolean isDiscarded = grid
        .getSpecies()
        .getSpeciesCode()
        .equals("C");
      assertThat(grid.getDispositionCellsList())
        .isNotEmpty()
        .allSatisfy(cell -> {
          assertThat(cell.getGrossCatch()).isPositive();
          assertThat(cell.getLiveDiscards()).isCloseTo(
            isDiscarded ? 0.9 * cell.getGrossCatch() : 0,
            withinPercentage(1e-6)
          );
          assertThat(cell.getDeadDiscards()).isCloseTo(
            isDiscarded ? 0.1 * cell.getGrossCatch() : 0,
            withinPercentage(1e-6)
          );
        });
    });
  }

  @Test
  void getCatchDispositionSumsTheCatchOfEachCell() {
    final String simulationId = initialiseSimulation();

    step(simulationId, START_DATE_TIME);

    final Map<List<Object>, List<Double>> catchesInKg = fishingActions(
      simulationId
    )
      .flatMap(fishingAction ->
        fishingAction
          .getOutcome()
          .getGrossCatch()
          .getContentBySpecies()
          .entrySet()
          .stream()
          .map(entry ->
            Map.entry(
              List.<Object>of(
                fishingAction.getAttributes().get("gear"),
                toProtoSpecies(entry.getKey()),
                fishingAction.getAction().getEndCoordinate().lon,
                fishingAction.getAction().getEndCoordinate().lat
              ),
              entry.getValue().asBiomass().asKg()
            )
          )
      )
      .collect(
        groupingBy(Map.Entry::getKey, mapping(Map.Entry::getValue, toList()))
      );
    assertThat(catchesInKg.values()).allSatisfy(catches ->
      assertThat(catches).hasSizeGreaterThan(1)
    );
    // toMap throws if a cell is reported twice
    final Map<List<Object>, Double> reportedCatchesInKg = getDispositionGrids(
      simulationId
    )
      .stream()
      .flatMap(grid ->
        grid
          .getDispositionCellsList()
          .stream()
          .map(cell ->
            Map.entry(
              List.<Object>of(
                grid.getFleetSegment().getGearCode(),
                grid.getSpecies(),
                cell.getLongitude(),
                cell.getLatitude()
              ),
              cell.getGrossCatch()
            )
          )
      )
      .collect(toMap(Map.Entry::getKey, Map.Entry::getValue));

    assertThat(reportedCatchesInKg).containsOnlyKeys(catchesInKg.keySet());
    assertThat(reportedCatchesInKg.keySet())
      .extracting(key -> key.subList(2, 4))
      .containsOnly(List.of(-1.0, -1.0), List.of(0.0, 0.0));
    reportedCatchesInKg.forEach((key, reportedCatchInKg) ->
      assertThat(reportedCatchInKg)
        .as("Catch of %s", key)
        .isCloseTo(
          catchesInKg.get(key).stream().mapToDouble(Double::doubleValue).sum(),
          withinPercentage(1e-6)
        )
    );
  }

  @Test
  void getCatchDispositionReportsTheLongitudeAndLatitudeWhereFishingEnded() {
    final String simulationId = initialiseSimulation();
    step(simulationId, START_DATE_TIME);
    final ExtendedFishingAction action = mock(ExtendedFishingAction.class);
    when(action.getAttributes()).thenReturn(
      Map.of("gear", "G1", "country_of_registration", "GBR", "loa", 10.0)
    );
    when(action.getEndDateTime()).thenReturn(START_DATE_TIME.plusDays(1));
    when(action.getStartCoordinate()).thenReturn(new Coordinate(0, 1));
    when(action.getEndCoordinate()).thenReturn(new Coordinate(-1, 1));

    simulationManager
      .getSimulation(simulationId)
      .getEventManager()
      .broadcast(
        new FishingActionEvent(
          action,
          new FishingOutcome(
            Bucket.of(
              new uk.ac.ox.poseidon.biology.species.Species("B", null, null),
              7.0
            ),
            Disposition.empty()
          )
        )
      );

    assertThat(
      getDispositionGrids(simulationId)
        .stream()
        .flatMap(grid -> grid.getDispositionCellsList().stream())
        .filter(cell -> cell.getLongitude() != cell.getLatitude())
    ).containsExactly(
      DispositionCell.newBuilder()
        .setLongitude(-1)
        .setLatitude(1)
        .setGrossCatch(7)
        .build()
    );
  }

  @Test
  void getCatchDispositionReportsMassesInContractMassUnit() {
    final String simulationId = UUID.randomUUID().toString();
    initialiseSimulation(
      simulationId,
      MinimalScenario.class.getSimpleName(),
      contractItems().build(),
      "g"
    );

    step(simulationId, START_DATE_TIME);

    final List<FishingOutcome> outcomes = fishingActions(simulationId)
      .map(FishingActionEvent::getOutcome)
      .toList();
    final List<DispositionCell> cells = getDispositionGrids(simulationId)
      .stream()
      .flatMap(grid -> grid.getDispositionCellsList().stream())
      .toList();
    assertGramsOfKg(
      cells.stream().mapToDouble(DispositionCell::getGrossCatch).sum(),
      totalInKg(outcomes.stream().map(FishingOutcome::getGrossCatch))
    );
    assertGramsOfKg(
      cells.stream().mapToDouble(DispositionCell::getLiveDiscards).sum(),
      totalInKg(
        outcomes
          .stream()
          .map(outcome -> outcome.getDisposition().getDiscardedAlive())
      )
    );
    assertGramsOfKg(
      cells.stream().mapToDouble(DispositionCell::getDeadDiscards).sum(),
      totalInKg(
        outcomes
          .stream()
          .map(outcome -> outcome.getDisposition().getDiscardedDead())
      )
    );
  }

  @Test
  void getCatchDispositionRejectsRequestWithoutStartDateTime() {
    assertRejected(
      GetCatchDispositionRequest.newBuilder().setEndDateTime(
        toTimestamp(START_DATE_TIME.plusMonths(1))
      ),
      "Start date time is required."
    );
  }

  @Test
  void getCatchDispositionRejectsRequestWithoutEndDateTime() {
    assertRejected(
      GetCatchDispositionRequest.newBuilder().setStartDateTime(
        toTimestamp(START_DATE_TIME)
      ),
      "End date time is required."
    );
  }

  private void assertRejected(
    final GetCatchDispositionRequest.Builder request,
    final String expectedMessage
  ) {
    request.setSimulationId(initialiseSimulation());

    assertThatThrownBy(() ->
      catchProviderStub.getCatchDisposition(request.build())
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error -> {
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.INVALID_ARGUMENT
      );
      assertThat(error.getStatus().getDescription()).isEqualTo(expectedMessage);
    });
  }

  private static void assertGramsOfKg(
    final double massInGrams,
    final double massInKg
  ) {
    assertThat(massInKg).isPositive();
    assertThat(massInGrams).isCloseTo(massInKg * 1000, withinPercentage(1e-6));
  }

  private static double totalInKg(final Stream<Bucket> buckets) {
    return buckets
      .flatMap(bucket -> bucket.getContentBySpecies().values().stream())
      .mapToDouble(content -> content.asBiomass().asKg())
      .sum();
  }

  /** The fishing actions the simulation recorded in its first month. */
  private Stream<FishingActionEvent> fishingActions(final String simulationId) {
    return simulationManager
      .getStepEvents(simulationManager.getSimulation(simulationId))
      .fishingActionsWithin(
        Range.closed(START_DATE_TIME, START_DATE_TIME.plusMonths(1))
      );
  }

  private List<DispositionGrid> getDispositionGrids(final String simulationId) {
    return catchProviderStub
      .getCatchDisposition(
        GetCatchDispositionRequest.newBuilder()
          .setStartDateTime(
            toTimestamp(MinimalScenario.START_DATE.atStartOfDay())
          )
          .setEndDateTime(
            toTimestamp(MinimalScenario.START_DATE.plusMonths(1).atStartOfDay())
          )
          .setSimulationId(simulationId)
          .build()
      )
      .getCatchDispositionSummary()
      .getDispositionGridsList();
  }
}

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

package eu.project.surimi.poseidon.server.ecology;

import static eu.project.surimi.poseidon.scenarios.minimal.MinimalScenario.LIFE_STAGE_PER_SPECIES_CODE;
import static eu.project.surimi.poseidon.server.Server.toTimestamp;
import static io.grpc.Status.Code.INVALID_ARGUMENT;
import static java.util.stream.Collectors.toMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static tech.units.indriya.quantity.Quantities.getQuantity;
import static tech.units.indriya.unit.Units.GRAM;
import static tech.units.indriya.unit.Units.KILOGRAM;

import build.buf.gen.surimi.v1.*;
import eu.project.surimi.poseidon.scenarios.minimal.MinimalScenario;
import eu.project.surimi.poseidon.server.ServiceTest;
import eu.project.surimi.poseidon.server.SpeciesKey;
import io.grpc.StatusRuntimeException;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.UUID;
import javax.measure.Unit;
import javax.measure.quantity.Mass;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tech.units.indriya.ComparableQuantity;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.utils.Pair;
import uk.ac.ox.poseidon.geography.Coordinate;
import uk.ac.ox.poseidon.geography.grids.Cell;
import uk.ac.ox.poseidon.geography.grids.ModelGrid;

public class EcologyConsumerServiceTest extends ServiceTest {

  private static final List<Coordinate> ACTIVE_WATER_COORDINATES = List.of(
    new Coordinate(-1, 1),
    new Coordinate(0, 1),
    new Coordinate(-1, 0),
    new Coordinate(0, 0),
    new Coordinate(-1, -1),
    new Coordinate(0, -1)
  );
  private static final Species JUVENILE_A = Species.newBuilder()
    .setSpeciesCode(LIFE_STAGE_PER_SPECIES_CODE.getFirst().getFirst())
    .setLifeStage(LIFE_STAGE_PER_SPECIES_CODE.getFirst().getSecond())
    .build();
  private static final Species SPECIES_B = Species.newBuilder()
    .setSpeciesCode("B")
    .build();
  private static final Species SPECIES_C = Species.newBuilder()
    .setSpeciesCode(LIFE_STAGE_PER_SPECIES_CODE.getLast().getFirst())
    .build();

  public EcologyConsumerServiceTest() {
    super(MinimalScenario.class);
  }

  private static BiomassGrid fullGrid(
    final Species species,
    final double biomass
  ) {
    return fullGrid(species, Map.of(), biomass);
  }

  private static BiomassGrid fullGrid(
    final Species species,
    final Map<Coordinate, Double> overrides,
    final double defaultBiomass
  ) {
    final BiomassGrid.Builder builder = BiomassGrid.newBuilder().setSpecies(
      species
    );
    ACTIVE_WATER_COORDINATES.forEach(coordinate ->
      builder.addBiomassCells(
        BiomassCell.newBuilder()
          .setLongitude(coordinate.lon)
          .setLatitude(coordinate.lat)
          .setBiomass(overrides.getOrDefault(coordinate, defaultBiomass))
      )
    );
    return builder.build();
  }

  private UpdateBiomassRequest updateRequest(
    final String simulationId,
    final BiomassGrid... grids
  ) {
    return UpdateBiomassRequest.newBuilder()
      .setSimulationId(simulationId)
      .setDateTime(toTimestamp(START_DATE_TIME))
      .setBiomassSummary(
        BiomassSummary.newBuilder().addAllBiomassGrids(List.of(grids))
      )
      .build();
  }

  private Cell cellAt(final String simulationId, final Coordinate coordinate) {
    return simulationManager
      .getSimulation(simulationId)
      .getComponent(ModelGrid.class)
      .toCell(coordinate);
  }

  private void assertInvalidArgument(
    final UpdateBiomassRequest request,
    final String... expectedSubstrings
  ) {
    assertThatThrownBy(() ->
      ecologyConsumerStub.updateBiomass(request)
    ).isInstanceOfSatisfying(StatusRuntimeException.class, e -> {
      assertThat(e.getStatus().getCode()).isEqualTo(INVALID_ARGUMENT);
      assertThat(e.getStatus().getDescription()).contains(expectedSubstrings);
    });
  }

  private Map<Species, Map<Coordinate, ComparableQuantity<Mass>>> getGrids(
    final String simulationId
  ) {
    final Simulation simulation = simulationManager.getSimulation(simulationId);
    return simulation
      .getComponents(uk.ac.ox.poseidon.biology.biomass.BiomassGrid.class)
      .stream()
      .collect(
        toMap(
          grid ->
            new SpeciesKey(
              grid.getSpecies().getCode(),
              grid.getSpecies().getLifeStage()
            ).toProtobufSpecies(),
          grid ->
            grid
              .getModelGrid()
              .getActiveCells()
              .stream()
              .filter(cell -> Double.isFinite(grid.getValue(cell)))
              .collect(
                toMap(grid.getModelGrid()::toCoordinate, cell ->
                  getQuantity(grid.getValue(cell), KILOGRAM)
                )
              )
        )
      );
  }

  @Test
  void updateBiomass() {
    final Unit<Mass> unit = GRAM;
    final String simulationId = initialiseSimulation();
    final var initialGrids = getGrids(simulationId);
    final UpdateBiomassResponse updateBiomassResponse =
      ecologyConsumerStub.updateBiomass(
        updateRequest(
          simulationId,
          fullGrid(
            JUVENILE_A,
            Map.of(new Coordinate(-1, -1), 10.0, new Coordinate(0, -1), 20.0),
            5.0
          ),
          fullGrid(SPECIES_C, Map.of(new Coordinate(-1, -1), 30.0), 7.0)
        )
      );
    assertThat(updateBiomassResponse.getSimulationId()).isEqualTo(simulationId);
    final Map<
      Pair<String, String>,
      Map<Coordinate, ComparableQuantity<Mass>>
    > grids = getGrids(simulationId)
      .entrySet()
      .stream()
      .collect(
        toMap(
          entry ->
            new SpeciesKey(
              entry.getKey().getSpeciesCode(),
              entry.getKey().getLifeStage()
            ).toPair(),
          Entry::getValue
        )
      );
    assertThat(
      grids
        .get(LIFE_STAGE_PER_SPECIES_CODE.getFirst())
        .get(new Coordinate(-1, -1))
        .isEquivalentTo(getQuantity(10_000, unit))
    ).isTrue();
    assertThat(
      grids
        .get(LIFE_STAGE_PER_SPECIES_CODE.getFirst())
        .get(new Coordinate(0, -1))
        .isEquivalentTo(getQuantity(20_000, unit))
    ).isTrue();
    assertThat(
      grids
        .get(LIFE_STAGE_PER_SPECIES_CODE.getLast())
        .get(new Coordinate(-1, -1))
        .isEquivalentTo(getQuantity(30_000, unit))
    ).isTrue();
    // Species left out of the update keep their previous biomass
    assertThat(getGrids(simulationId).get(SPECIES_B)).isEqualTo(
      initialGrids.get(SPECIES_B)
    );
  }

  @Test
  void refusesSpeciesOutsideContractWithoutChangingAnyGrid() {
    final String simulationId = initialiseSimulation();
    final var initialGrids = getGrids(simulationId);
    final Species speciesOutsideContract = Species.newBuilder()
      .setSpeciesCode("ZZZ")
      .build();

    assertInvalidArgument(
      updateRequest(
        simulationId,
        fullGrid(JUVENILE_A, 12.0),
        fullGrid(speciesOutsideContract, 1.0)
      ),
      "ZZZ",
      "contract"
    );
    assertThat(getGrids(simulationId)).isEqualTo(initialGrids);
  }

  @Test
  void refusesSimulatedSpeciesSentTwiceWithoutChangingAnyGrid() {
    final String simulationId = initialiseSimulation();
    final var initialGrids = getGrids(simulationId);

    assertInvalidArgument(
      updateRequest(
        simulationId,
        fullGrid(SPECIES_B, 12.0),
        fullGrid(JUVENILE_A, 1.0),
        fullGrid(JUVENILE_A, 2.0)
      ),
      "A",
      "juvenile",
      "more than once"
    );
    assertThat(getGrids(simulationId)).isEqualTo(initialGrids);
  }

  @Test
  void refusesUnsimulatedContractSpeciesSentTwiceWithoutChangingAnyGrid() {
    final Species unsimulatedSpecies = Species.newBuilder()
      .setSpeciesCode("SBD")
      .build();
    final String simulationId = initialiseSimulation(
      UUID.randomUUID().toString(),
      MinimalScenario.class.getSimpleName(),
      contractItems().addSpecies(unsimulatedSpecies).build()
    ).getSimulationId();
    final var initialGrids = getGrids(simulationId);
    final Species unsimulatedSpeciesAgeOne = unsimulatedSpecies
      .toBuilder()
      .setAge("1")
      .build();

    assertInvalidArgument(
      updateRequest(
        simulationId,
        fullGrid(JUVENILE_A, 12.0),
        fullGrid(unsimulatedSpeciesAgeOne, 1.0),
        fullGrid(unsimulatedSpeciesAgeOne, 2.0)
      ),
      "SBD",
      "1",
      "more than once"
    );
    assertThat(getGrids(simulationId)).isEqualTo(initialGrids);
  }

  @Test
  void refusesSimulatedSpeciesWithLengthClass() {
    final String simulationId = initialiseSimulation();
    final var initialGrids = getGrids(simulationId);
    final Species speciesWithLengthClass = JUVENILE_A.toBuilder()
      .setLengthClass("Large")
      .build();

    assertInvalidArgument(
      updateRequest(
        simulationId,
        fullGrid(SPECIES_B, 12.0),
        fullGrid(speciesWithLengthClass, 1.0)
      ),
      "sent A (life stage: juvenile, length class: Large)",
      "POSEIDON has A (life stage: adult), A (life stage: juvenile)"
    );
    assertThat(getGrids(simulationId)).isEqualTo(initialGrids);
  }

  @Test
  void refusesSimulatedSpeciesWithAge() {
    final String simulationId = initialiseSimulation();
    final var initialGrids = getGrids(simulationId);
    final Species speciesWithAge = SPECIES_B.toBuilder().setAge("2").build();

    assertInvalidArgument(
      updateRequest(
        simulationId,
        fullGrid(JUVENILE_A, 12.0),
        fullGrid(speciesWithAge, 1.0)
      ),
      "sent B (age: 2)",
      "POSEIDON has B"
    );
    assertThat(getGrids(simulationId)).isEqualTo(initialGrids);
  }

  @Test
  void refusesPlainFormWhenSimulatedByLifeStageAndContractListsBoth() {
    final Species plainA = Species.newBuilder().setSpeciesCode("A").build();
    final String simulationId = initialiseSimulation(
      UUID.randomUUID().toString(),
      MinimalScenario.class.getSimpleName(),
      contractItems().addSpecies(plainA).build()
    ).getSimulationId();
    final var initialGrids = getGrids(simulationId);

    assertInvalidArgument(
      updateRequest(
        simulationId,
        fullGrid(SPECIES_B, 12.0),
        fullGrid(plainA, 1.0)
      ),
      "sent A,",
      "POSEIDON has A (life stage: adult), A (life stage: juvenile)"
    );
    assertThat(getGrids(simulationId)).isEqualTo(initialGrids);
  }

  @Test
  void ignoresUnsimulatedContractSpeciesIncludingMultipleAges() {
    final Species unsimulatedSpecies = Species.newBuilder()
      .setSpeciesCode("SBD")
      .build();
    final String simulationId = initialiseSimulation(
      UUID.randomUUID().toString(),
      MinimalScenario.class.getSimpleName(),
      contractItems().addSpecies(unsimulatedSpecies).build()
    ).getSimulationId();
    final var initialGrids = getGrids(simulationId);

    ecologyConsumerStub.updateBiomass(
      updateRequest(
        simulationId,
        fullGrid(unsimulatedSpecies.toBuilder().setAge("1").build(), 1.0),
        fullGrid(unsimulatedSpecies.toBuilder().setAge("2").build(), 2.0),
        fullGrid(unsimulatedSpecies.toBuilder().setAge("3").build(), 3.0)
      )
    );

    assertThat(getGrids(simulationId)).isEqualTo(initialGrids);
  }

  @Test
  void acceptsUpdateWithNoSpeciesAndLeavesGridsUnchanged() {
    final String simulationId = initialiseSimulation();
    final var initialGrids = getGrids(simulationId);

    ecologyConsumerStub.updateBiomass(updateRequest(simulationId));

    assertThat(getGrids(simulationId)).isEqualTo(initialGrids);
  }

  @Test
  void refusesNegativeAmount() {
    final String simulationId = initialiseSimulation();
    final Coordinate coordinate = new Coordinate(-1, -1);
    final Cell cell = cellAt(simulationId, coordinate);

    assertInvalidArgument(
      updateRequest(
        simulationId,
        fullGrid(JUVENILE_A, Map.of(coordinate, -5.0), 1.0)
      ),
      "A",
      "juvenile",
      cell.toString(),
      "-5.0"
    );
  }

  @Test
  void refusesGridMissingAnActiveWaterCell() {
    final String simulationId = initialiseSimulation();
    final Coordinate missingCoordinate = new Coordinate(0, 0);
    final Cell missingCell = cellAt(simulationId, missingCoordinate);
    final BiomassGrid.Builder grid = BiomassGrid.newBuilder().setSpecies(
      JUVENILE_A
    );
    ACTIVE_WATER_COORDINATES.stream()
      .filter(coordinate -> !coordinate.equals(missingCoordinate))
      .forEach(coordinate ->
        grid.addBiomassCells(
          BiomassCell.newBuilder()
            .setLongitude(coordinate.lon)
            .setLatitude(coordinate.lat)
            .setBiomass(1.0)
        )
      );

    assertInvalidArgument(
      updateRequest(simulationId, grid.build()),
      "A",
      "juvenile",
      missingCell.toString()
    );
  }

  @Test
  void refusesGridWithSamePointTwice() {
    final String simulationId = initialiseSimulation();
    final Coordinate repeatedCoordinate = new Coordinate(-1, -1);
    final Cell repeatedCell = cellAt(simulationId, repeatedCoordinate);
    final BiomassGrid grid = fullGrid(JUVENILE_A, 1.0)
      .toBuilder()
      .addBiomassCells(
        BiomassCell.newBuilder()
          .setLongitude(repeatedCoordinate.lon)
          .setLatitude(repeatedCoordinate.lat)
          .setBiomass(2.0)
      )
      .build();

    assertInvalidArgument(
      updateRequest(simulationId, grid),
      "A",
      "juvenile",
      repeatedCell.toString()
    );
  }

  @Test
  void refusesGridWithTwoPointsInOneCell() {
    final String simulationId = initialiseSimulation();
    final Coordinate firstPoint = new Coordinate(-1, -1);
    final Coordinate secondPoint = new Coordinate(-1.1, -1.1);
    final Cell repeatedCell = cellAt(simulationId, firstPoint);
    final BiomassGrid grid = fullGrid(JUVENILE_A, 1.0)
      .toBuilder()
      .addBiomassCells(
        BiomassCell.newBuilder()
          .setLongitude(secondPoint.lon)
          .setLatitude(secondPoint.lat)
          .setBiomass(2.0)
      )
      .build();

    assertInvalidArgument(
      updateRequest(simulationId, grid),
      "A",
      "juvenile",
      repeatedCell.toString()
    );
  }

  @ParameterizedTest
  @ValueSource(
    doubles = { Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN }
  )
  void refusesInfiniteAndNaNAmountsUnderTonnesContract(
    final double invalidBiomass
  ) {
    final String simulationId = initialiseSimulation(
      UUID.randomUUID().toString(),
      MinimalScenario.class.getSimpleName(),
      contractItems().build(),
      "t"
    ).getSimulationId();
    final Coordinate coordinate = new Coordinate(-1, -1);
    final Cell cell = cellAt(simulationId, coordinate);

    assertInvalidArgument(
      updateRequest(
        simulationId,
        fullGrid(JUVENILE_A, Map.of(coordinate, invalidBiomass), 1.0)
      ),
      "A",
      "juvenile",
      cell.toString()
    );
  }

  @SuppressWarnings("ResultOfMethodCallIgnored")
  @Test
  void someBiomassGetsRemovedAfterAStep() {
    final String simulationId = initialiseSimulation();
    final var initialGrids = getGrids(simulationId);
    step(simulationId, START_DATE_TIME);
    final var updatedGrids = getGrids(simulationId);
    initialGrids.forEach((speciesCode, initialGrid) -> {
      final var updatedGrid = updatedGrids.get(speciesCode);
      // Check that no cell has seen an increase in biomass
      assertThat(
        initialGrid
          .entrySet()
          .stream()
          .allMatch(entry ->
            updatedGrid
              .get(entry.getKey())
              .isLessThanOrEqualTo(entry.getValue())
          )
      ).isTrue();
      // and that some biomass has been removed (i.e., fished) in at least one
      // cell
      assertThat(
        initialGrid
          .entrySet()
          .stream()
          .anyMatch(entry ->
            updatedGrid.get(entry.getKey()).isLessThan(entry.getValue())
          )
      ).isTrue();
    });
  }
}

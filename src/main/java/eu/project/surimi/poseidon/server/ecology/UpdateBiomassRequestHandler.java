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

import static com.google.common.base.Preconditions.checkArgument;
import static eu.project.surimi.poseidon.server.Utils.checkRequestDateTimeAlignment;
import static io.grpc.Status.FAILED_PRECONDITION;
import static io.grpc.Status.NOT_FOUND;
import static java.lang.System.Logger.Level.INFO;
import static java.util.function.UnaryOperator.identity;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;

import build.buf.gen.surimi.v1.BiomassCell;
import build.buf.gen.surimi.v1.BiomassSummary;
import build.buf.gen.surimi.v1.UpdateBiomassRequest;
import build.buf.gen.surimi.v1.UpdateBiomassResponse;
import eu.project.surimi.poseidon.server.SimulationManager;
import eu.project.surimi.poseidon.server.SpeciesKey;
import eu.project.surimi.poseidon.server.WithSimulationRequestHandler;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import uk.ac.ox.poseidon.biology.biomass.BiomassGrid;
import uk.ac.ox.poseidon.biology.species.Species;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.geography.Coordinate;
import uk.ac.ox.poseidon.geography.bathymetry.BathymetricGrid;
import uk.ac.ox.poseidon.geography.grids.Cell;
import uk.ac.ox.poseidon.geography.grids.ModelGrid;

/**
 * Handles {@code UpdateBiomass}: overwrites each simulated species'
 * {@link BiomassGrid} with the biomass values in the request (converted from
 * the simulation's contract mass unit to kilograms).
 *
 * <p>
 * Before writing anything, this refuses an update that contains a species
 * outside the contract (comparing code and life stage exactly), the same
 * species twice (same code, life stage, length class and age), or a species
 * POSEIDON simulates in a different form (another life stage, or any length
 * class or age). A species in the contract that POSEIDON simulates in no form
 * is ignored without a message. An update may leave out simulated species, or
 * list none; they keep their biomass without a message.
 *
 * <p>
 * Just before each simulated species' grid is written, its request grid is read
 * once and refused if it repeats any cell (including two points inside one
 * POSEIDON cell) or lacks any active water cell where POSEIDON's map holds a
 * number. Each biomass amount is checked by {@link BiomassGrid#setBiomass} as
 * it is written (refusing negative, infinite, or mismatched {@code NaN}
 * values). An update refused for a cell or an amount may leave earlier species'
 * maps changed, and one refused for an amount may also leave its own map partly
 * changed.
 */
public class UpdateBiomassRequestHandler
  extends WithSimulationRequestHandler<
    UpdateBiomassRequest,
    UpdateBiomassResponse
  >
{

  private static final System.Logger logger = System.getLogger(
    UpdateBiomassRequestHandler.class.getName()
  );

  /** @param simulationManager the simulations this handler can reach */
  public UpdateBiomassRequestHandler(
    final SimulationManager simulationManager
  ) {
    super(simulationManager);
  }

  private static Cell getSimulationCell(
    final BiomassCell biomassCell,
    final BathymetricGrid bathymetricGrid
  ) {
    final Coordinate coordinate = new Coordinate(
      biomassCell.getLongitude(),
      biomassCell.getLatitude()
    );
    final ModelGrid modelGrid = bathymetricGrid.getModelGrid();
    modelGrid.checkIsInGrid(coordinate);
    final Cell cell = modelGrid.toCell(coordinate);
    checkArgument(
      bathymetricGrid.isActiveWater(cell),
      "Coordinates %s do not point to an active water cell.",
      coordinate
    );
    return cell;
  }

  private static void validateSpecies(
    final BiomassSummary biomassSummary,
    final Set<SpeciesKey> contractSpeciesKeys,
    final Map<SpeciesKey, BiomassGrid> simulationBiomassGrids,
    final Map<String, List<Species>> simulatedSpeciesByCode
  ) {
    final Set<SpeciesForm> seenSpecies = new HashSet<>();
    for (final build.buf.gen.surimi.v1.BiomassGrid requestedBiomassGrid : biomassSummary.getBiomassGridsList()) {
      final build.buf.gen.surimi.v1.Species requestedSpecies =
        requestedBiomassGrid.getSpecies();
      final SpeciesKey speciesKey = SpeciesKey.from(requestedSpecies);
      final SpeciesForm speciesForm = SpeciesForm.from(requestedSpecies);
      if (!contractSpeciesKeys.contains(speciesKey)) {
        throw new IllegalArgumentException(
          "Species %s is not in the contract.".formatted(speciesForm.format())
        );
      }
      if (!seenSpecies.add(speciesForm)) {
        throw new IllegalArgumentException(
          "Species %s is listed more than once in the biomass update.".formatted(
            speciesForm.format()
          )
        );
      }
      final List<Species> simulatedForms = simulatedSpeciesByCode.get(
        speciesKey.getSpeciesCode()
      );
      if (
        simulatedForms != null &&
        (!simulationBiomassGrids.containsKey(speciesKey) ||
          speciesForm.lengthClass() != null ||
          speciesForm.age() != null)
      ) {
        final String formattedSimulatedForms = simulatedForms
          .stream()
          .map(SpeciesForm::format)
          .collect(joining(", "));
        throw new IllegalArgumentException(
          "Species %s was sent in another form than POSEIDON simulates; sent %s, POSEIDON has %s.".formatted(
            speciesKey.getSpeciesCode(),
            speciesForm.format(),
            formattedSimulatedForms
          )
        );
      }
    }
  }

  private static void applyBiomassGrid(
    final build.buf.gen.surimi.v1.BiomassGrid requestedBiomassGrid,
    final BiomassGrid simulationBiomassGrid,
    final BathymetricGrid bathymetricGrid,
    final List<Cell> activeWaterCells,
    final SimulationManager.SimulationProperties simulationProperties
  ) {
    final List<BiomassCell> biomassCells =
      requestedBiomassGrid.getBiomassCellsList();
    final int cellCount = biomassCells.size();
    final Cell[] cells = new Cell[cellCount];
    final double[] biomassesInKg = new double[cellCount];
    final Set<Cell> seenCells = HashSet.newHashSet(cellCount);
    for (int i = 0; i < cellCount; i++) {
      final BiomassCell biomassCell = biomassCells.get(i);
      final Cell cell = getSimulationCell(biomassCell, bathymetricGrid);
      if (!seenCells.add(cell)) {
        throw new IllegalArgumentException(
          "Species %s has more than one biomass value for cell %s.".formatted(
            SpeciesForm.from(requestedBiomassGrid.getSpecies()).format(),
            cell
          )
        );
      }
      cells[i] = cell;
      biomassesInKg[i] = simulationProperties.convertContractMassUnitToKg(
        biomassCell.getBiomass()
      );
    }
    final Optional<Cell> missingCell = activeWaterCells
      .stream()
      .filter(
        cell ->
          !Double.isNaN(simulationBiomassGrid.getValue(cell)) &&
          !seenCells.contains(cell)
      )
      .findFirst();
    missingCell.ifPresent(cell -> {
      throw new IllegalArgumentException(
        "Species %s is missing biomass for cell %s.".formatted(
          SpeciesForm.from(requestedBiomassGrid.getSpecies()).format(),
          cell
        )
      );
    });
    for (int i = 0; i < cellCount; i++) {
      simulationBiomassGrid.setBiomass(cells[i], biomassesInKg[i]);
    }
  }

  private static String nullIfBlank(final String text) {
    return text == null || text.isBlank() ? null : text;
  }

  @Override
  protected String getSimulationId(final UpdateBiomassRequest request) {
    return request.getSimulationId();
  }

  @Override
  protected UpdateBiomassResponse getResponseWithSimulation(
    final UpdateBiomassRequest request,
    final Simulation simulation,
    final SimulationManager.SimulationProperties simulationProperties
  ) {
    logger.log(
      INFO,
      "Biomass update received for simulation {0}",
      request.getSimulationId()
    );
    checkRequestDateTimeAlignment(
      request.getDateTime(),
      "date_time",
      simulation
    );

    final BiomassSummary biomassSummary = request.getBiomassSummary();
    final Map<SpeciesKey, BiomassGrid> simulationBiomassGrids = simulation
      .getComponents(BiomassGrid.class)
      .stream()
      .collect(toMap(grid -> SpeciesKey.from(grid.getSpecies()), identity()));
    final Map<String, List<Species>> simulatedSpeciesByCode =
      simulationBiomassGrids
        .values()
        .stream()
        .map(BiomassGrid::getSpecies)
        .sorted()
        .collect(groupingBy(Species::getCode));

    validateSpecies(
      biomassSummary,
      simulationProperties.getContractSpeciesKeys(),
      simulationBiomassGrids,
      simulatedSpeciesByCode
    );

    final BathymetricGrid bathymetricGrid = getBathymetricGrid(simulation);
    final List<Cell> activeWaterCells = bathymetricGrid
      .getModelGrid()
      .getActiveCells()
      .stream()
      .filter(bathymetricGrid::isActiveWater)
      .toList();
    for (final build.buf.gen.surimi.v1.BiomassGrid requestedBiomassGrid : biomassSummary.getBiomassGridsList()) {
      final BiomassGrid simulationBiomassGrid = simulationBiomassGrids.get(
        SpeciesKey.from(requestedBiomassGrid.getSpecies())
      );
      if (simulationBiomassGrid != null) {
        applyBiomassGrid(
          requestedBiomassGrid,
          simulationBiomassGrid,
          bathymetricGrid,
          activeWaterCells,
          simulationProperties
        );
      }
    }
    return UpdateBiomassResponse.newBuilder()
      .setSimulationId(request.getSimulationId())
      .build();
  }

  private BathymetricGrid getBathymetricGrid(final Simulation simulation) {
    try {
      return simulation.getComponent(BathymetricGrid.class);
    } catch (final NoSuchElementException e) {
      throw wrap(NOT_FOUND, e);
    } catch (final IllegalStateException e) {
      throw wrap(FAILED_PRECONDITION, e);
    }
  }

  private record SpeciesForm(
    String speciesCode,
    String lifeStage,
    String lengthClass,
    String age
  ) {
    static SpeciesForm from(final build.buf.gen.surimi.v1.Species species) {
      return new SpeciesForm(
        species.getSpeciesCode(),
        nullIfBlank(species.getLifeStage()),
        nullIfBlank(species.getLengthClass()),
        nullIfBlank(species.getAge())
      );
    }

    static String format(final Species species) {
      return format(
        species.getCode(),
        nullIfBlank(species.getLifeStage()),
        null,
        null
      );
    }

    private static String format(
      final String speciesCode,
      final String lifeStage,
      final String lengthClass,
      final String age
    ) {
      final List<String> qualifiers = new ArrayList<>(3);
      if (lifeStage != null) {
        qualifiers.add("life stage: " + lifeStage);
      }
      if (lengthClass != null) {
        qualifiers.add("length class: " + lengthClass);
      }
      if (age != null) {
        qualifiers.add("age: " + age);
      }
      return qualifiers.isEmpty()
        ? speciesCode
        : speciesCode + " (" + String.join(", ", qualifiers) + ")";
    }

    String format() {
      return format(speciesCode, lifeStage, lengthClass, age);
    }
  }
}

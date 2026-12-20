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

package eu.project.surimi.poseidon.server.simulation;

import static build.buf.gen.surimi.v1.RasterCellOrigin.RASTER_CELL_ORIGIN_CENTROID;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static eu.project.surimi.poseidon.server.MarketLookup.biomassMarketsByCode;
import static eu.project.surimi.poseidon.server.Server.toLocalDateTime;
import static io.grpc.Status.*;
import static java.lang.System.Logger.Level.INFO;

import build.buf.gen.surimi.v1.Currency;
import build.buf.gen.surimi.v1.InitialiseSimulationRequest;
import build.buf.gen.surimi.v1.InitialiseSimulationResponse;
import build.buf.gen.surimi.v1.Market;
import build.buf.gen.surimi.v1.PriceCategory;
import com.google.common.collect.ImmutableSet;
import eu.project.surimi.poseidon.server.RequestHandler;
import eu.project.surimi.poseidon.server.Server;
import eu.project.surimi.poseidon.server.SimulationManager;
import eu.project.surimi.poseidon.server.SpeciesKey;
import eu.project.surimi.poseidon.server.StepEvents;
import eu.project.surimi.poseidon.server.fleet.FleetSegment;
import eu.project.surimi.poseidon.server.mappers.FleetSegmentProtoMapper;
import java.nio.file.Path;
import java.time.Period;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import javax.measure.Unit;
import javax.measure.format.MeasurementParseException;
import javax.measure.quantity.Mass;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.utils.Measurements;
import uk.ac.ox.poseidon.io.ScenarioLoader;

/**
 * Handles {@code InitialiseSimulation}: loads (and caches by name) the
 * requested scenario from {@code scenarioFolder}, starts a new
 * {@link Simulation} from it with the request's simulation ID and start
 * date-time, and registers it plus its derived
 * {@link SimulationManager.SimulationProperties} with the
 * {@link SimulationManager}. Rejects a request whose simulation ID is already
 * registered, whose scenario name doesn't match {@link #SCENARIO_NAME_PATTERN},
 * whose raster cell origin isn't centroid-based (the only origin this service
 * currently supports), whose contract lists no fleet segments simulated by
 * POSEIDON or two that overlap, or whose contract lists a scenario market
 * without listing that market's currency. Fleet segments belonging to other
 * models are ignored.
 */
@RequiredArgsConstructor
public class InitialiseRequestHandler
  extends RequestHandler<
    InitialiseSimulationRequest,
    InitialiseSimulationResponse
  >
{

  private static final System.Logger logger = System.getLogger(
    InitialiseRequestHandler.class.getName()
  );
  private static final Pattern SCENARIO_NAME_PATTERN = Pattern.compile(
    "[A-Za-z0-9_-]+"
  );

  @NonNull
  private final SimulationManager simulationManager;

  @NonNull
  private final ScenarioLoader scenarioLoader;

  @NonNull
  private final Path scenarioFolder;

  /**
   * Run before each initialisation, e.g. to warn that the inputs have changed.
   */
  @NonNull
  private final Runnable inputsCheck;

  private final Map<String, Scenario> scenarios = new ConcurrentHashMap<>();

  @Override
  protected InitialiseSimulationResponse getResponse(
    final InitialiseSimulationRequest request
  ) {
    inputsCheck.run();
    final UUID simulationId = SimulationManager.parseId(
      request.getSimulationId()
    );

    if (simulationManager.contains(simulationId)) {
      throw ALREADY_EXISTS.withDescription(
        "Simulation already initialised: " + simulationId
      ).asRuntimeException();
    }

    final String scenarioName = validateScenarioName(request.getScenarioName());
    // Parsing the contract mass unit registers labels such as kn before the
    // YAML loader reads quantities from the scenario.
    final Unit<Mass> massUnit = getMassUnit(request);
    final Scenario scenario = scenarios.computeIfAbsent(scenarioName, s ->
      scenarioLoader.load(scenarioFolder.resolve(s + ".yaml"))
    );

    final Period stepSize = parsePeriod(request.getSimulation().getTimeStep());
    final ImmutableSet<String> marketCodes = request
      .getSimulation()
      .getItems()
      .getMarketsList()
      .stream()
      .map(Market::getMarketCode)
      .collect(toImmutableSet());
    final ImmutableSet<String> priceCategoryCodes = request
      .getSimulation()
      .getItems()
      .getPriceCategoriesList()
      .stream()
      .map(PriceCategory::getCategoryCode)
      .collect(toImmutableSet());
    final ImmutableSet<SpeciesKey> speciesKeys = request
      .getSimulation()
      .getItems()
      .getSpeciesList()
      .stream()
      .map(SpeciesKey::from)
      .collect(toImmutableSet());

    final ImmutableSet<FleetSegment> fleetSegments = request
      .getSimulation()
      .getItems()
      .getFleetSegmentsList()
      .stream()
      .map(FleetSegmentProtoMapper::toPoseidonFleetSegment)
      .filter(fleetSegment -> Server.MODEL_NAME.equals(fleetSegment.getModel()))
      .collect(toImmutableSet());

    validateContract(request, fleetSegments);

    final Simulation simulation = scenario
      .withStartingDateTime(
        toLocalDateTime(
          request.getSimulation().getStartDateTime(),
          "simulation.start_date_time"
        )
      )
      .startNewSimulation(System.currentTimeMillis(), simulationId);
    validateMarketCurrencies(request, simulation, marketCodes);
    log(INFO, simulation, "Simulation started");
    logMemoryUsage(simulation);
    simulationManager.put(
      simulationId,
      simulation,
      new SimulationManager.SimulationProperties(
        stepSize,
        massUnit,
        marketCodes,
        priceCategoryCodes,
        speciesKeys,
        fleetSegments
      ),
      new StepEvents(simulation)
    );
    return InitialiseSimulationResponse.newBuilder()
      .setSimulationId(simulationId.toString())
      .build();
  }

  private static String validateScenarioName(final String scenarioName) {
    if (!SCENARIO_NAME_PATTERN.matcher(scenarioName).matches()) {
      throw INVALID_ARGUMENT.withDescription(
        "Invalid scenario name: " + scenarioName
      ).asRuntimeException();
    }
    return scenarioName;
  }

  private void validateContract(
    final InitialiseSimulationRequest request,
    final ImmutableSet<FleetSegment> fleetSegments
  ) {
    final boolean isRasterCellOriginCentroid = request
      .getSimulation()
      .getGeography()
      .getRasterCellOrigin()
      .equals(RASTER_CELL_ORIGIN_CENTROID);
    if (!isRasterCellOriginCentroid) {
      throw FAILED_PRECONDITION.withDescription(
        "Only centroid raster cell origin is supported."
      ).asRuntimeException();
    }
    if (fleetSegments.isEmpty()) {
      throw INVALID_ARGUMENT.withDescription(
        "Contract must list at least one fleet segment for " +
          Server.MODEL_NAME +
          "."
      ).asRuntimeException();
    }
    final List<FleetSegment> segments = fleetSegments.asList();
    for (int i = 0; i < segments.size(); i++) {
      for (int j = i + 1; j < segments.size(); j++) {
        if (segments.get(i).overlaps(segments.get(j))) {
          throw INVALID_ARGUMENT.withDescription(
            "Contract fleet segments overlap: " +
              segments.get(i) +
              " and " +
              segments.get(j)
          ).asRuntimeException();
        }
      }
    }
  }

  /**
   * Requires the currency of every scenario market listed in the contract to be
   * one of the contract's currencies, so that the model's outputs only mention
   * currencies the contract lists.
   */
  private static void validateMarketCurrencies(
    final InitialiseSimulationRequest request,
    final Simulation simulation,
    final ImmutableSet<String> contractMarketCodes
  ) {
    final ImmutableSet<String> contractCurrencyCodes = request
      .getSimulation()
      .getItems()
      .getCurrenciesList()
      .stream()
      .map(Currency::getCurrencyCode)
      .collect(toImmutableSet());
    biomassMarketsByCode(simulation)
      .values()
      .stream()
      .filter(market -> contractMarketCodes.contains(market.getCode()))
      .filter(
        market ->
          !contractCurrencyCodes.contains(market.getCurrencyUnit().getCode())
      )
      .findFirst()
      .ifPresent(market -> {
        throw FAILED_PRECONDITION.withDescription(
          "Market '%s' trades in %s, which the contract does not list. %s".formatted(
            market.getCode(),
            market.getCurrencyUnit().getCode(),
            contractCurrencyCodes.isEmpty()
              ? "The contract lists no currencies."
              : "The contract lists: " +
                  String.join(", ", contractCurrencyCodes) +
                  "."
          )
        ).asRuntimeException();
      });
  }

  private static Unit<Mass> getMassUnit(
    final InitialiseSimulationRequest request
  ) {
    return request
      .getSimulation()
      .getStandards()
      .getMeasurements()
      .getUnitsList()
      .stream()
      .filter(unit -> unit.getQuantity().equals("mass"))
      .findFirst()
      .map(unit -> parseMassUnit(unit.getUnit()))
      .orElseThrow(() ->
        NOT_FOUND.withDescription(
          "Standard unit for mass not found."
        ).asRuntimeException()
      );
  }

  private static Unit<Mass> parseMassUnit(final String massUnit) {
    try {
      return Measurements.parseMassUnit(massUnit);
    } catch (final MeasurementParseException e) {
      throw wrap(INVALID_ARGUMENT, e);
    }
  }

  private Period parsePeriod(final String period) {
    try {
      return Period.parse(period);
    } catch (final DateTimeParseException e) {
      throw INVALID_ARGUMENT.withDescription("Invalid period: " + period)
        .withCause(e)
        .asRuntimeException();
    }
  }
}

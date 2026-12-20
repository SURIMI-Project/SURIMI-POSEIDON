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

import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayScenario.START_DATE;
import static eu.project.surimi.poseidon.server.Server.toTimestamp;
import static org.assertj.core.api.Assertions.assertThat;
import static tech.units.indriya.unit.Units.KILOGRAM;
import static uk.ac.ox.poseidon.biology.biomass.Factories.timeIndexedBiomassGridsFromNetCdf;
import static uk.ac.ox.poseidon.core.Scope.resolve;
import static uk.ac.ox.poseidon.io.paths.Factories.path;

import build.buf.gen.surimi.v1.*;
import eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayScenario;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.MonthDay;
import java.time.Period;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tech.tablesaw.api.Row;
import tech.tablesaw.api.Table;
import uk.ac.ox.poseidon.biology.biomass.ImmutableBiomassGrid;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.core.utils.Measurements;
import uk.ac.ox.poseidon.geography.Coordinate;
import uk.ac.ox.poseidon.geography.bathymetry.BathymetricGrid;
import uk.ac.ox.poseidon.geography.grids.ModelGrid;

class AnchovyBayServiceTest extends ServiceTest {

  private static final Path INPUT_PATH = Path.of("inputs", "anchovy_bay");

  AnchovyBayServiceTest() {
    super(AnchovyBayScenario.class);
  }

  @Test
  void controllerExchangeReportsSalesAndCatchForEveryFleetSegment() {
    final Table fleetCharacteristics = table("fleet_characteristics.csv");
    final Items items = anchovyBayContractItems(fleetCharacteristics);
    final String simulationId = UUID.randomUUID().toString();
    final LocalDateTime startDateTime = START_DATE.atStartOfDay();
    final InitialiseSimulationRequest.Builder initialiseRequest =
      initialiseSimulationRequest(
        simulationId,
        AnchovyBayScenario.class.getSimpleName(),
        items,
        KILOGRAM.getSymbol()
      );
    initialiseRequest
      .getSimulationBuilder()
      .setStartDateTime(toTimestamp(startDateTime));

    assertThat(
      simulationStub
        .initialiseSimulation(initialiseRequest.build())
        .getSimulationId()
    ).isEqualTo(simulationId);
    final Period timeStep = Period.parse(
      initialiseRequest.getSimulation().getTimeStep()
    );
    final LocalDateTime latestFirstTripCoverageEnd = fleetCharacteristics
      .stream()
      .map(AnchovyBayServiceTest::firstTripCoverageEnd)
      .max(LocalDateTime::compareTo)
      .orElseThrow();
    LocalDateTime endDateTime = startDateTime.plus(timeStep);
    while (!endDateTime.isAfter(latestFirstTripCoverageEnd)) {
      endDateTime = endDateTime.plus(timeStep);
    }

    final FleetSegment quotaSegment = items.getFleetSegments(0);
    final Species quotaSpecies = items.getSpecies(0);
    registerQuota(
      simulationId,
      startDateTime,
      endDateTime,
      quotaSegment,
      quotaSpecies
    );
    final var biomassGridsByDateTime = biomassGridsByDateTime(simulationId);
    final BathymetricGrid bathymetricGrid = simulationManager
      .getSimulation(simulationId)
      .getComponent(BathymetricGrid.class);
    final Table prices = table("prices.csv").sortAscendingOn("date");
    final Set<FleetSegment> segmentsWithSales = new HashSet<>();
    final Set<FleetSegment> segmentsWithCatch = new HashSet<>();
    for (
      LocalDateTime stepStart = startDateTime;
      stepStart.isBefore(endDateTime);
      stepStart = stepStart.plus(timeStep)
    ) {
      final LocalDateTime stepEnd = stepStart.plus(timeStep);
      updateBiomass(
        simulationId,
        stepStart,
        Objects.requireNonNull(
          biomassGridsByDateTime.get(stepStart),
          "Missing biomass for " + stepStart
        ),
        bathymetricGrid
      );
      updatePrices(simulationId, stepStart.toLocalDate(), prices);
      step(simulationId, stepStart);
      collectSegmentsWithSalesAndSegmentsWithCatch(
        simulationId,
        stepStart,
        stepEnd,
        segmentsWithSales,
        segmentsWithCatch
      );
    }

    assertThat(segmentsWithSales).containsExactlyInAnyOrderElementsOf(
      items.getFleetSegmentsList()
    );
    assertThat(segmentsWithCatch).containsExactlyInAnyOrderElementsOf(
      items.getFleetSegmentsList()
    );
    assertThat(
      simulationStub
        .getFishingActivity(
          GetFishingActivityRequest.newBuilder()
            .setSimulationId(simulationId)
            .setStartDateTime(toTimestamp(startDateTime))
            .setEndDateTime(toTimestamp(endDateTime))
            .build()
        )
        .getFishingActivitySummary()
        .getFishingActivitiesList()
    ).containsExactly(
      FishingActivity.newBuilder()
        .setFleetSegment(quotaSegment)
        .setFishingActivityRatio(1.0)
        .build()
    );
    assertThat(
      simulationStub
        .finaliseSimulation(
          FinaliseSimulationRequest.newBuilder()
            .setSimulationId(simulationId)
            .build()
        )
        .getSimulationId()
    ).isEqualTo(simulationId);
  }

  private static Items anchovyBayContractItems(
    final Table fleetCharacteristics
  ) {
    return Items.newBuilder()
      .addCurrencies(Currency.newBuilder().setCurrencyCode("EUR"))
      .addAllMarkets(
        table("ports.csv")
          .stringColumn("port_code")
          .asList()
          .stream()
          .distinct()
          .map(code -> Market.newBuilder().setMarketCode(code).build())
          .toList()
      )
      .addAllSpecies(
        table("species.csv")
          .stringColumn("species_code")
          .asList()
          .stream()
          .distinct()
          .map(code -> Species.newBuilder().setSpeciesCode(code).build())
          .toList()
      )
      .addAllPriceCategories(
        fleetCharacteristics
          .stringColumn("catch_category_code")
          .asList()
          .stream()
          .distinct()
          .map(code -> PriceCategory.newBuilder().setCategoryCode(code).build())
          .toList()
      )
      .addAllFleetSegments(
        table("fleet_register.csv")
          .stream()
          .map(row ->
            FleetSegment.newBuilder()
              .setGearCode(row.getString("main_fishing_gear"))
              .setCountryCode(row.getString("country_of_registration"))
              .setModel(Server.MODEL_NAME)
              .build()
          )
          .distinct()
          .toList()
      )
      .build();
  }

  private static LocalDateTime firstTripCoverageEnd(final Row row) {
    final LocalDateTime seasonStart = MonthDay.parse(
      row.getString("season_start")
    )
      .atYear(START_DATE.getYear())
      .atStartOfDay();
    return seasonStart
      .plus(readDurationFromHours(row, "minimum_time_in_port_in_hours"))
      .plus(readDurationFromHours(row, "trip_limit_in_hours"));
  }

  private static Duration readDurationFromHours(
    final Row row,
    final String column
  ) {
    return Duration.ofSeconds(Math.round(row.getNumber(column) * 3600));
  }

  private Map<
    LocalDateTime,
    ? extends List<ImmutableBiomassGrid>
  > biomassGridsByDateTime(final String simulationId) {
    final var simulation = simulationManager.getSimulation(simulationId);
    final Scenario scenario = new AnchovyBayScenario().get();
    return resolve(
      timeIndexedBiomassGridsFromNetCdf(
        scenario.component("modelGrid"),
        scenario.component("species"),
        path(INPUT_PATH.resolve("biomass_grids.nc"))
      ),
      SimulationScope.of(simulation)
    ).get();
  }

  private void updateBiomass(
    final String simulationId,
    final LocalDateTime stepStart,
    final List<ImmutableBiomassGrid> grids,
    final BathymetricGrid bathymetricGrid
  ) {
    final BiomassSummary.Builder biomass = BiomassSummary.newBuilder();
    final ModelGrid modelGrid = bathymetricGrid.getModelGrid();
    final var activeWaterCells = modelGrid
      .getActiveCells()
      .stream()
      .filter(bathymetricGrid::isActiveWater)
      .toList();
    for (final ImmutableBiomassGrid grid : grids) {
      final BiomassGrid.Builder requestBiomassGrid = biomass
        .addBiomassGridsBuilder()
        .setSpecies(SpeciesKey.from(grid.getSpecies()).toProtobufSpecies());
      activeWaterCells.forEach(cell -> {
        final Coordinate coordinate = modelGrid.toCoordinate(cell);
        requestBiomassGrid.addBiomassCells(
          BiomassCell.newBuilder()
            .setLongitude(coordinate.lon)
            .setLatitude(coordinate.lat)
            .setBiomass(grid.getValue(cell))
        );
      });
    }
    ecologyConsumerStub.updateBiomass(
      UpdateBiomassRequest.newBuilder()
        .setSimulationId(simulationId)
        .setDateTime(toTimestamp(stepStart))
        .setBiomassSummary(biomass)
        .build()
    );
  }

  private void updatePrices(
    final String simulationId,
    final LocalDate date,
    final Table prices
  ) {
    final Map<PriceKey, SpeciesPrice> latestPrices = new LinkedHashMap<>();
    for (final Row row : prices) {
      if (!row.getDate("date").isAfter(date)) {
        final PriceKey priceKey = new PriceKey(
          row.getString("market_code"),
          row.getString("category_code"),
          row.getString("species_code"),
          row.getString("currency")
        );
        final double pricePerKg =
          row.getNumber("price") *
          KILOGRAM.getConverterTo(
            Measurements.parseMassUnit(row.getString("measurement_unit"))
          ).convert(1.0);
        latestPrices.put(
          priceKey,
          SpeciesPrice.newBuilder()
            .setMarketCode(priceKey.marketCode())
            .setCategoryCode(priceKey.categoryCode())
            .setSpecies(
              Species.newBuilder().setSpeciesCode(priceKey.speciesCode())
            )
            .setCurrencyCode(priceKey.currencyCode())
            .setPrice(pricePerKg)
            .build()
        );
      }
    }
    speciesPriceConsumerStub.updateSpeciesPrices(
      UpdateSpeciesPricesRequest.newBuilder()
        .setSimulationId(simulationId)
        .setSpeciesPriceSummary(
          SpeciesPriceSummary.newBuilder().addAllSpeciesPrices(
            latestPrices.values()
          )
        )
        .build()
    );
  }

  private void registerQuota(
    final String simulationId,
    final LocalDateTime startDateTime,
    final LocalDateTime endDateTime,
    final FleetSegment segment,
    final Species species
  ) {
    simulationStub.updateRegulations(
      UpdateRegulationsRequest.newBuilder()
        .setSimulationId(simulationId)
        .setStartDateTime(toTimestamp(startDateTime))
        .setEndDateTime(toTimestamp(endDateTime))
        .setRegulationsSummary(
          RegulationsSummary.newBuilder().addTotalAllowableCatches(
            TotalAllowableCatch.newBuilder()
              .setFleetSegment(segment)
              .setSpecies(species)
              .setCatch(1e12)
          )
        )
        .build()
    );
  }

  private void collectSegmentsWithSalesAndSegmentsWithCatch(
    final String simulationId,
    final LocalDateTime stepStart,
    final LocalDateTime stepEnd,
    final Set<FleetSegment> segmentsWithSales,
    final Set<FleetSegment> segmentsWithCatch
  ) {
    salesProviderStub
      .getSales(
        GetSalesRequest.newBuilder()
          .setSimulationId(simulationId)
          .setStartDateTime(toTimestamp(stepStart))
          .setEndDateTime(toTimestamp(stepEnd))
          .build()
      )
      .getSalesSummary()
      .getMarketSalesList()
      .stream()
      .flatMap(marketSales -> marketSales.getSalesList().stream())
      .filter(sale -> sale.getQuantity() > 0)
      .map(Sale::getFleetSegment)
      .forEach(segmentsWithSales::add);
    catchProviderStub
      .getCatchDisposition(
        GetCatchDispositionRequest.newBuilder()
          .setSimulationId(simulationId)
          .setStartDateTime(toTimestamp(stepStart))
          .setEndDateTime(toTimestamp(stepEnd))
          .build()
      )
      .getCatchDispositionSummary()
      .getDispositionGridsList()
      .stream()
      .filter(grid ->
        grid
          .getDispositionCellsList()
          .stream()
          .anyMatch(cell -> cell.getGrossCatch() > 0)
      )
      .map(DispositionGrid::getFleetSegment)
      .forEach(segmentsWithCatch::add);
  }

  private record PriceKey(
    String marketCode,
    String categoryCode,
    String speciesCode,
    String currencyCode
  ) {}

  private static Table table(final String fileName) {
    return Table.read().csv(INPUT_PATH.resolve(fileName).toFile());
  }
}

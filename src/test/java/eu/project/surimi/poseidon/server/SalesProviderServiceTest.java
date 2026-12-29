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

import static eu.project.surimi.poseidon.scenarios.minimal.MinimalScenario.RETAINED_SPECIES_CODES;
import static eu.project.surimi.poseidon.server.Server.toTimestamp;
import static eu.project.surimi.poseidon.server.mappers.SpeciesMapper.toProtoSpecies;
import static java.util.function.Function.identity;
import static java.util.stream.Collectors.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.withinPercentage;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static tech.units.indriya.unit.Units.KILOGRAM;

import build.buf.gen.surimi.v1.FleetSegment;
import build.buf.gen.surimi.v1.GetSalesRequest;
import build.buf.gen.surimi.v1.Items;
import build.buf.gen.surimi.v1.MarketSales;
import build.buf.gen.surimi.v1.Sale;
import build.buf.gen.surimi.v1.Species;
import com.google.common.collect.Range;
import eu.project.surimi.poseidon.scenarios.minimal.MinimalScenario;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import lombok.Value;
import org.joda.money.BigMoney;
import org.joda.money.CurrencyUnit;
import org.junit.jupiter.api.Test;
import uk.ac.ox.poseidon.biology.biomass.Biomass;
import uk.ac.ox.poseidon.fishing.catches.CatchCategory;
import uk.ac.ox.poseidon.fishing.market.Market;
import uk.ac.ox.poseidon.fishing.market.Price;
import uk.ac.ox.poseidon.fishing.market.Sale.Item;

public class SalesProviderServiceTest extends ServiceTest {

  public SalesProviderServiceTest() {
    super(MinimalScenario.class);
  }

  @Test
  void getSales() {
    final String simulationId = initialiseSimulation();
    step(simulationId, START_DATE_TIME);
    // Just check that we get sales for each contract fleet segment/species
    // combination
    assertThat(
      getSales(simulationId)
        .stream()
        .collect(
          groupingBy(
            Sale::getFleetSegment,
            mapping(sale -> sale.getSpecies().getSpeciesCode(), toSet())
          )
        )
    ).isEqualTo(
      contractItems()
        .getFleetSegmentsList()
        .stream()
        .collect(toMap(identity(), _ -> Set.copyOf(RETAINED_SPECIES_CODES)))
    );
  }

  @Test
  void getSalesOnlyReportsFleetSegmentsInContract() {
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
    final Set<FleetSegment> reportedFleetSegments = getSales(simulationId)
      .stream()
      .map(Sale::getFleetSegment)
      .collect(toSet());
    assertThat(reportedFleetSegments).containsExactly(g1);
  }

  @Test
  void getSalesReportsQuantitiesInContractMassUnit() {
    final String simulationId = UUID.randomUUID().toString();
    initialiseSimulation(
      simulationId,
      MinimalScenario.class.getSimpleName(),
      contractItems().build(),
      "g"
    );

    step(simulationId, START_DATE_TIME);
    final double soldKg = simulationManager
      .getStepEvents(simulationManager.getSimulation(simulationId))
      .salesWithin(Range.closed(START_DATE_TIME, START_DATE_TIME.plusMonths(1)))
      .flatMap(sale -> sale.getItems().stream())
      .mapToDouble(item -> item.getContent().asBiomass().asKg())
      .sum();
    final double reportedGrams = getSales(simulationId)
      .stream()
      .mapToDouble(Sale::getQuantity)
      .sum();

    assertThat(soldKg).isPositive();
    assertThat(reportedGrams).isCloseTo(soldKg * 1000, withinPercentage(1e-6));
  }

  @Test
  void getSalesReportsTheQuantityAndValueOfWhatWasSold() {
    final String simulationId = initialiseSimulation();

    step(simulationId, START_DATE_TIME);

    final Map<SaleKey, SaleTotals> soldTotals = soldTotals(simulationId);
    assertThat(soldTotals.keySet())
      .extracting(SaleKey::getMarketCode)
      .contains("M1", "M2");
    assertThat(soldTotals.values())
      .extracting(SaleTotals::getValue)
      .anyMatch(value -> value > 0);
    assertReported(simulationId, soldTotals);
  }

  /**
   * The minimal scenario sells every catch in pounds, under a category named
   * after the vessel's gear, so its own sales would not show either one being
   * taken from elsewhere.
   */
  @Test
  void getSalesReportsTheCategoryAndCurrencyOfTheItemSold() {
    final String simulationId = initialiseSimulation();
    step(simulationId, START_DATE_TIME);
    final Market market = mock(Market.class);
    when(market.getCode()).thenReturn("M1");
    final uk.ac.ox.poseidon.fishing.market.Sale sale = mock(
      uk.ac.ox.poseidon.fishing.market.Sale.class
    );
    when(sale.getDateTime()).thenReturn(START_DATE_TIME.plusDays(1));
    when(sale.getMarket()).thenReturn(market);
    when(sale.getAttributes()).thenReturn(
      Map.of("gear", "G1", "country_of_registration", "GBR", "loa", 10.0)
    );
    when(sale.getItems()).thenReturn(
      List.of(itemInEuros("G2"), itemInEuros("Outside the contract"))
    );

    simulationManager
      .getSimulation(simulationId)
      .getEventManager()
      .broadcast(sale);

    assertThat(
      getMarketSales(simulationId)
        .stream()
        .filter(marketSales -> marketSales.getCurrencyCode().equals("EUR"))
    ).containsExactly(
      MarketSales.newBuilder()
        .setMarketCode("M1")
        .setCurrencyCode("EUR")
        .addSales(
          Sale.newBuilder()
            .setSpecies(Species.newBuilder().setSpeciesCode("B"))
            .setFleetSegment(
              FleetSegment.newBuilder()
                .setGearCode("G1")
                .setModel(Server.MODEL_NAME)
            )
            .setCategoryCode("G2")
            .setQuantity(7)
            .setValue(14)
        )
        .build()
    );
  }

  private static Item itemInEuros(final String categoryCode) {
    return new Item(
      new CatchCategory(categoryCode),
      new uk.ac.ox.poseidon.biology.species.Species("B", null, null),
      Biomass.ofKg(7),
      new Price(BigMoney.of(CurrencyUnit.EUR, 2), KILOGRAM)
    );
  }

  @Test
  void getSalesOnlyReportsSpeciesInContract() {
    final Items.Builder items = contractItems();
    final List<Species> contractSpecies = items
      .getSpeciesList()
      .stream()
      .filter(species -> !species.getSpeciesCode().equals("B"))
      .toList();

    assertOnlyReports(
      items.clearSpecies().addAllSpecies(contractSpecies).build(),
      saleKey -> !saleKey.getSpecies().getSpeciesCode().equals("B")
    );
  }

  @Test
  void getSalesOnlyReportsMarketsInContract() {
    final Items.Builder items = contractItems();

    assertOnlyReports(items.removeMarkets(1).build(), saleKey ->
      saleKey.getMarketCode().equals("M1")
    );
  }

  @Test
  void getSalesOnlyReportsPriceCategoriesInContract() {
    final Items.Builder items = contractItems();

    assertOnlyReports(items.removePriceCategories(1).build(), saleKey ->
      saleKey.getCategoryCode().equals("G1")
    );
  }

  @Test
  void getSalesRejectsRequestWithoutStartDateTime() {
    assertRejected(
      GetSalesRequest.newBuilder().setEndDateTime(
        toTimestamp(START_DATE_TIME.plusMonths(1))
      ),
      "Start date time is required."
    );
  }

  @Test
  void getSalesRejectsRequestWithoutEndDateTime() {
    assertRejected(
      GetSalesRequest.newBuilder().setStartDateTime(
        toTimestamp(START_DATE_TIME)
      ),
      "End date time is required."
    );
  }

  private void assertRejected(
    final GetSalesRequest.Builder request,
    final String expectedMessage
  ) {
    request.setSimulationId(initialiseSimulation());

    assertThatThrownBy(() ->
      salesProviderStub.getSales(request.build())
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error -> {
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.INVALID_ARGUMENT
      );
      assertThat(error.getStatus().getDescription()).isEqualTo(expectedMessage);
    });
  }

  private void assertOnlyReports(
    final Items contractItems,
    final Predicate<SaleKey> isInContract
  ) {
    final String simulationId = UUID.randomUUID().toString();
    initialiseSimulation(
      simulationId,
      MinimalScenario.class.getSimpleName(),
      contractItems
    );

    step(simulationId, START_DATE_TIME);

    final Map<SaleKey, SaleTotals> soldTotals = soldTotals(simulationId);
    final Map<SaleKey, SaleTotals> contractTotals = soldTotals
      .entrySet()
      .stream()
      .filter(entry -> isInContract.test(entry.getKey()))
      .collect(toMap(Map.Entry::getKey, Map.Entry::getValue));
    assertThat(contractTotals).isNotEmpty().hasSizeLessThan(soldTotals.size());
    assertReported(simulationId, contractTotals);
  }

  private void assertReported(
    final String simulationId,
    final Map<SaleKey, SaleTotals> expectedTotals
  ) {
    final Map<SaleKey, SaleTotals> reportedTotals = reportedTotals(
      simulationId
    );
    assertThat(reportedTotals).containsOnlyKeys(expectedTotals.keySet());
    reportedTotals.forEach((saleKey, totals) -> {
      final SaleTotals expected = expectedTotals.get(saleKey);
      assertThat(totals.getQuantityInKg())
        .as("Quantity of %s", saleKey)
        .isCloseTo(expected.getQuantityInKg(), withinPercentage(1e-6));
      assertThat(totals.getValue())
        .as("Value of %s", saleKey)
        .isCloseTo(expected.getValue(), withinPercentage(1e-6));
    });
  }

  /** The totals of the sales the simulation recorded in its first month. */
  private Map<SaleKey, SaleTotals> soldTotals(final String simulationId) {
    return simulationManager
      .getStepEvents(simulationManager.getSimulation(simulationId))
      .salesWithin(Range.closed(START_DATE_TIME, START_DATE_TIME.plusMonths(1)))
      .flatMap(sale ->
        sale
          .getItems()
          .stream()
          .map(item ->
            Map.entry(
              new SaleKey(
                sale.getMarket().getCode(),
                "GBP",
                item.getCategory().getCode(),
                sale.getAttributes().get("gear").toString(),
                toProtoSpecies(item.getSpecies())
              ),
              new SaleTotals(
                item.getContent().asBiomass().asKg(),
                item.getSaleValue().getAmount().doubleValue()
              )
            )
          )
      )
      .collect(toMap(Map.Entry::getKey, Map.Entry::getValue, SaleTotals::plus));
  }

  /** What the service reports; a key reported twice is an error. */
  private Map<SaleKey, SaleTotals> reportedTotals(final String simulationId) {
    return getMarketSales(simulationId)
      .stream()
      .flatMap(marketSales ->
        marketSales
          .getSalesList()
          .stream()
          .map(sale ->
            Map.entry(
              new SaleKey(
                marketSales.getMarketCode(),
                marketSales.getCurrencyCode(),
                sale.getCategoryCode(),
                sale.getFleetSegment().getGearCode(),
                sale.getSpecies()
              ),
              new SaleTotals(sale.getQuantity(), sale.getValue())
            )
          )
      )
      .collect(toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  private List<Sale> getSales(final String simulationId) {
    return getMarketSales(simulationId)
      .stream()
      .flatMap(marketSales -> marketSales.getSalesList().stream())
      .toList();
  }

  private List<MarketSales> getMarketSales(final String simulationId) {
    return salesProviderStub
      .getSales(
        GetSalesRequest.newBuilder()
          .setSimulationId(simulationId)
          .setStartDateTime(
            toTimestamp(MinimalScenario.START_DATE.atStartOfDay())
          )
          .setEndDateTime(
            toTimestamp(MinimalScenario.START_DATE.plusMonths(1).atStartOfDay())
          )
          .build()
      )
      .getSalesSummary()
      .getMarketSalesList();
  }

  @Value
  private static final class SaleKey {

    String marketCode;
    String currencyCode;
    String categoryCode;
    String gearCode;
    Species species;
  }

  @Value
  private static final class SaleTotals {

    double quantityInKg;
    double value;

    SaleTotals plus(final SaleTotals other) {
      return new SaleTotals(
        quantityInKg + other.quantityInKg,
        value + other.value
      );
    }
  }
}

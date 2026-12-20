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

package eu.project.surimi.poseidon.server.prices;

import static eu.project.surimi.poseidon.server.mappers.SpeciesMapper.toPoseidonSpecies;
import static io.grpc.Status.FAILED_PRECONDITION;
import static io.grpc.Status.INVALID_ARGUMENT;
import static java.lang.System.Logger.Level.DEBUG;
import static java.lang.System.Logger.Level.INFO;
import static java.util.function.UnaryOperator.identity;
import static java.util.stream.Collectors.toMap;

import build.buf.gen.surimi.v1.SpeciesPrice;
import build.buf.gen.surimi.v1.UpdateSpeciesPricesRequest;
import build.buf.gen.surimi.v1.UpdateSpeciesPricesResponse;
import eu.project.surimi.poseidon.server.SimulationManager;
import eu.project.surimi.poseidon.server.WithSimulationRequestHandler;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.measure.Unit;
import javax.measure.quantity.Mass;
import org.joda.money.CurrencyUnit;
import org.joda.money.IllegalCurrencyException;
import org.joda.money.Money;
import uk.ac.ox.poseidon.biology.species.Species;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.fishing.catches.CatchCategory;
import uk.ac.ox.poseidon.fishing.market.BiomassMarket;
import uk.ac.ox.poseidon.fishing.market.MarketGrid;
import uk.ac.ox.poseidon.fishing.market.MarketPrice;
import uk.ac.ox.poseidon.fishing.market.Price;
import uk.ac.ox.poseidon.fishing.market.PriceEntry;
import uk.ac.ox.poseidon.geography.grids.ObjectGrid;

/**
 * Handles {@code UpdateSpeciesPrices}: sets each requested species price on the
 * matching market (by {@code marketCode}), ignoring prices for unknown markets.
 * All or nothing: every price is validated before any is set, and one invalid
 * price rejects the request with {@code INVALID_ARGUMENT}. A price is invalid
 * if it is in another currency than its market trades in, or if the request
 * has two prices for one market, category and species. A request is also
 * rejected if it would mix a generic (no life stage) price with a staged one
 * for the same species, category and market, whether the other was already set
 * or is in the same request, since {@link BiomassMarket#getPrice} falls back to
 * {@link Species#covers} and such a mix would make that lookup ambiguous.
 */
public class UpdateSpeciesPricesRequestHandler
  extends WithSimulationRequestHandler<
    UpdateSpeciesPricesRequest,
    UpdateSpeciesPricesResponse
  >
{

  private static final System.Logger logger = System.getLogger(
    UpdateSpeciesPricesRequestHandler.class.getName()
  );

  /** @param simulationManager the simulations this handler can reach */
  public UpdateSpeciesPricesRequestHandler(
    final SimulationManager simulationManager
  ) {
    super(simulationManager);
  }

  @Override
  protected String getSimulationId(final UpdateSpeciesPricesRequest request) {
    return request.getSimulationId();
  }

  @Override
  protected UpdateSpeciesPricesResponse getResponseWithSimulation(
    final UpdateSpeciesPricesRequest request,
    final Simulation simulation,
    final SimulationManager.SimulationProperties simulationProperties
  ) {
    logger.log(
      INFO,
      "Price update received for simulation {0}",
      request.getSimulationId()
    );

    final List<MarketPrice> marketPrices = toValidatedMarketPrices(
      request,
      getMarketsById(simulation),
      simulationProperties.getStandardMassUnit()
    );

    // Nothing below can fail, so either every price is set or none is.
    final LocalDateTime now = simulation.getTemporalSchedule().now();
    marketPrices.forEach(marketPrice -> {
      marketPrice.apply(now);
      logger.log(
        DEBUG,
        "Updated price of species {0} at port market {1} to {2}/{3}.",
        marketPrice.getPriceEntry().getSpecies(),
        marketPrice.getMarket().getCode(),
        marketPrice.getPriceEntry().getPrice().getAmount(),
        marketPrice.getPriceEntry().getPrice().getBiomassUnit()
      );
    });
    return UpdateSpeciesPricesResponse.newBuilder()
      .setSimulationId(request.getSimulationId())
      .build();
  }

  /**
   * Builds a {@link MarketPrice} for each requested price, ignoring prices for
   * unknown markets, and throws {@code INVALID_ARGUMENT} if any price is
   * invalid, alone or together with the market's prices and the rest of the
   * request. Sets nothing on any market.
   */
  private List<MarketPrice> toValidatedMarketPrices(
    final UpdateSpeciesPricesRequest request,
    final Map<String, BiomassMarket> marketsById,
    final Unit<Mass> biomassUnit
  ) {
    final List<MarketPrice> marketPrices = new ArrayList<>();
    // Keyed by market, category and species: the request has one date_time, so
    // two prices for one key are two values for the same moment.
    final Set<List<Object>> requestedPriceKeys = new HashSet<>();
    // Keyed by market and category: the species priced there already or by an
    // earlier price of this request.
    final Map<List<Object>, Set<Species>> pricedSpeciesByMarketAndCategory =
      new HashMap<>();
    for (final SpeciesPrice price : request
      .getSpeciesPriceSummary()
      .getSpeciesPricesList()) {
      final BiomassMarket market = marketsById.get(price.getMarketCode());
      if (market == null) {
        // ignore prices for unknown markets
        continue;
      }
      final CurrencyUnit currencyUnit = parseCurrency(price.getCurrencyCode());
      final CatchCategory catchCategory = new CatchCategory(
        price.getCategoryCode()
      );
      final Species requestSpecies = toPoseidonSpecies(price.getSpecies());
      final MarketPrice marketPrice = new MarketPrice(
        market,
        new PriceEntry(
          catchCategory,
          requestSpecies,
          new Price(
            Money.of(currencyUnit, price.getPrice(), RoundingMode.HALF_EVEN),
            biomassUnit
          )
        )
      );
      if (
        !requestedPriceKeys.add(List.of(market, catchCategory, requestSpecies))
      ) {
        throw INVALID_ARGUMENT.withDescription(
          "Species '%s' has more than one price in market '%s' and category '%s'.".formatted(
            requestSpecies,
            market.getCode(),
            catchCategory.getCode()
          )
        ).asRuntimeException();
      }
      final Set<Species> pricedSpecies =
        pricedSpeciesByMarketAndCategory.computeIfAbsent(
          List.of(market, catchCategory),
          key ->
            new HashSet<>(
              market.getPrices().getOrDefault(catchCategory, Map.of()).keySet()
            )
        );
      validateNoGenericStagedConflict(
        market,
        catchCategory,
        requestSpecies,
        pricedSpecies
      );
      pricedSpecies.add(requestSpecies);
      marketPrices.add(marketPrice);
    }
    return marketPrices;
  }

  private CurrencyUnit parseCurrency(final String currencyCode) {
    try {
      return CurrencyUnit.of(currencyCode);
    } catch (final IllegalCurrencyException e) {
      throw wrap(INVALID_ARGUMENT, e);
    }
  }

  private void validateNoGenericStagedConflict(
    final BiomassMarket market,
    final CatchCategory catchCategory,
    final Species requestedSpecies,
    final Set<Species> pricedSpecies
  ) {
    final String speciesCode = requestedSpecies.getCode();
    final boolean requestIsGeneric = requestedSpecies.getLifeStage() == null;
    final boolean hasGenericPrice = pricedSpecies
      .stream()
      .anyMatch(
        species ->
          species.getCode().equals(speciesCode) &&
          species.getLifeStage() == null
      );
    final boolean hasStagedPrice = pricedSpecies
      .stream()
      .anyMatch(
        species ->
          species.getCode().equals(speciesCode) &&
          species.getLifeStage() != null
      );
    if (requestIsGeneric && hasStagedPrice) {
      throw INVALID_ARGUMENT.withDescription(
        (
          "Cannot update generic species '%s' in market '%s' and category '%s' because" +
          " life-staged prices exist."
        ).formatted(speciesCode, market.getCode(), catchCategory.getCode())
      ).asRuntimeException();
    }
    if (!requestIsGeneric && hasGenericPrice) {
      throw INVALID_ARGUMENT.withDescription(
        (
          "Cannot update life-staged species '%s' in market '%s' and category '%s' " +
          "because a generic price exists."
        ).formatted(requestedSpecies, market.getCode(), catchCategory.getCode())
      ).asRuntimeException();
    }
  }

  /**
   * @return the simulation's {@link MarketGrid} components, or throws {@code
   * FAILED_PRECONDITION} if none are configured.
   */
  static Set<MarketGrid> getMarketGrids(final Simulation simulation) {
    final Set<MarketGrid> marketGrids = simulation.getComponents(
      MarketGrid.class
    );
    if (marketGrids.isEmpty()) {
      throw FAILED_PRECONDITION.withDescription(
        "No market grids defined in simulation."
      ).asRuntimeException();
    }
    return marketGrids;
  }

  /**
   * @return every {@link BiomassMarket} across all of the simulation's
   *         {@link MarketGrid}s, keyed by market code.
   */
  static Map<String, BiomassMarket> getMarketsById(
    final Simulation simulation
  ) {
    return getMarketGrids(simulation)
      .stream()
      .flatMap(ObjectGrid::stream)
      .filter(BiomassMarket.class::isInstance)
      .map(BiomassMarket.class::cast)
      .collect(toMap(BiomassMarket::getCode, identity()));
  }
}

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

import static dev.hegel.Generators.doubles;
import static dev.hegel.Generators.sampledFrom;
import static eu.project.surimi.poseidon.scenarios.minimal.MinimalScenario.*;
import static eu.project.surimi.poseidon.server.prices.UpdateSpeciesPricesRequestHandler.getMarketsById;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import build.buf.gen.surimi.v1.Species;
import build.buf.gen.surimi.v1.SpeciesPrice;
import build.buf.gen.surimi.v1.SpeciesPriceSummary;
import build.buf.gen.surimi.v1.UpdateSpeciesPricesRequest;
import dev.hegel.HegelTest;
import dev.hegel.TestCase;
import eu.project.surimi.poseidon.scenarios.minimal.MinimalScenario;
import eu.project.surimi.poseidon.server.ServiceTest;
import java.math.BigDecimal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import uk.ac.ox.poseidon.fishing.catches.CatchCategory;
import uk.ac.ox.poseidon.fishing.market.BiomassMarket;

public class SetPricesTest extends ServiceTest {

  private static final BigDecimal HALF_HUNDREDTH = new BigDecimal("0.005");

  public SetPricesTest() {
    super(MinimalScenario.class);
  }

  private String simulationId;

  @BeforeEach
  protected void setUp() {
    super.setUp();
    simulationId = initialiseSimulation();
    step(simulationId, START_DATE_TIME);
  }

  @AfterEach
  protected void tearDown() {
    super.tearDown();
  }

  @HegelTest
  void marketTakesTheRequestedPriceToTheNearestCent(final TestCase testCase) {
    assertMarketTakesRequestedPriceToTwoDecimalPlaces(
      testCase.draw(doubles().min(0).max(1E6), "price"),
      testCase.draw(sampledFrom(MARKET_CODES), "marketCode"),
      testCase.draw(sampledFrom(GEAR_CODES), "gearCode"),
      testCase.draw(sampledFrom(SPECIES_CODES), "speciesCode")
    );
  }

  private void assertMarketTakesRequestedPriceToTwoDecimalPlaces(
    final double price,
    final String marketCode,
    final String gearCode,
    final String speciesCode
  ) {
    final BiomassMarket market = getMarketsById(
      simulationManager.getSimulation(simulationId)
    ).get(marketCode);

    // noinspection ResultOfMethodCallIgnored
    speciesPriceConsumerStub.updateSpeciesPrices(
      UpdateSpeciesPricesRequest.newBuilder()
        .setSimulationId(simulationId)
        .setSpeciesPriceSummary(
          SpeciesPriceSummary.newBuilder().addSpeciesPrices(
            SpeciesPrice.newBuilder()
              .setMarketCode(marketCode)
              .setCurrencyCode(market.getCurrencyUnit().getCode())
              .setCategoryCode(gearCode)
              .setSpecies(
                Species.newBuilder().setSpeciesCode(speciesCode).build()
              )
              .setPrice(price)
              .build()
          )
        )
        .build()
    );

    final BigDecimal priceInSimulation = market
      .getPrices()
      .get(new CatchCategory(gearCode))
      .get(
        new uk.ac.ox.poseidon.biology.species.Species(speciesCode, null, null)
      )
      .getAmount()
      .getAmount();
    assertThat(priceInSimulation).isCloseTo(
      BigDecimal.valueOf(price),
      within(HALF_HUNDREDTH)
    );
  }
}

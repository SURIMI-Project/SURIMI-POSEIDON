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

package eu.project.surimi.poseidon.scenarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import build.buf.gen.surimi.v1.Currency;
import build.buf.gen.surimi.v1.FinaliseSimulationRequest;
import build.buf.gen.surimi.v1.Items;
import build.buf.gen.surimi.v1.Market;
import eu.project.surimi.poseidon.scenarios.northwesternmed.NorthwesternMedScenario;
import eu.project.surimi.poseidon.server.MarketLookup;
import eu.project.surimi.poseidon.server.ServiceTest;
import eu.project.surimi.poseidon.server.fleet.FleetSegmentMapper;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import sim.util.Double2D;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.geography.bathymetry.BathymetricGrid;
import uk.ac.ox.poseidon.geography.grids.Cell;
import uk.ac.ox.poseidon.geography.ports.Port;
import uk.ac.ox.poseidon.geography.ports.Ports;
import uk.ac.ox.poseidon.geography.routes.Route;
import uk.ac.ox.poseidon.geography.routes.ShortestRouteFinder;

class NorthwesternMedScenarioTest extends ServiceTest {

  public NorthwesternMedScenarioTest() {
    super(NorthwesternMedScenario.class);
  }

  @Test
  void placesThePortsOnTheirSidesOfTheCape() {
    final Ports ports = simulationManager
      .getSimulation(initialiseSimulation())
      .getComponent(Ports.class);

    assertThat(ports.stream()).hasSize(36);
    final Port roses = ports.portWithCode("ESROS").orElseThrow();
    final Port portDeLaSelva = ports.portWithCode("ESQAJ").orElseThrow();
    assertThat(roses.getPoint().x).isBetween(50.0, 51.0);
    assertThat(roses.getPoint().y).isEqualTo(19);
    assertThat(portDeLaSelva.getPoint().x).isBetween(50.0, 51.0);
    assertThat(portDeLaSelva.getPoint().y).isEqualTo(18);
  }

  @Test
  void routesFromRosesAndPortDeLaSelvaDoNotCrossTheCapeOrAnyPortsCell() {
    final Simulation simulation = simulationManager.getSimulation(
      initialiseSimulation()
    );
    final Ports ports = simulation.getComponent(Ports.class);
    final BathymetricGrid bathymetricGrid = simulation.getComponent(
      BathymetricGrid.class
    );
    final ShortestRouteFinder routeFinder = new ShortestRouteFinder(
      bathymetricGrid
    );
    final Port roses = ports.portWithCode("ESROS").orElseThrow();
    final Port portDeLaSelva = ports.portWithCode("ESQAJ").orElseThrow();
    final Cell capeCell = new Cell(50, 18);
    final List<Cell> landCells = bathymetricGrid.getLandCells().toList();

    final List<Route> routes = new ArrayList<>();
    for (final Port origin : List.of(roses, portDeLaSelva)) {
      bathymetricGrid
        .getActiveWaterCells()
        .forEach(cell ->
          routeFinder
            .findRoute(origin.getPoint(), cell.getPoint())
            .ifPresent(routes::add)
        );
    }

    assertThat(routes).isNotEmpty();
    for (final Route route : routes) {
      final List<Double2D> points = route.getPoints();
      for (int i = 1; i < points.size(); i++) {
        final Double2D start = points.get(i - 1);
        final Double2D end = points.get(i);
        assertThat(segmentEntersCellInterior(start, end, capeCell))
          .as("route segment %s -> %s crosses cape %s", start, end, capeCell)
          .isFalse();
        for (final Cell landCell : landCells) {
          assertThat(segmentEntersCellInterior(start, end, landCell))
            .as(
              "route segment %s -> %s crosses land cell %s",
              start,
              end,
              landCell
            )
            .isFalse();
        }
      }
    }
  }

  private static boolean segmentEntersCellInterior(
    final Double2D start,
    final Double2D end,
    final Cell cell
  ) {
    final double dx = end.x - start.x;
    final double dy = end.y - start.y;
    final double[] xRange = slabRange(
      start.x,
      dx,
      cell.getX(),
      cell.getX() + 1
    );
    final double[] yRange = slabRange(
      start.y,
      dy,
      cell.getY(),
      cell.getY() + 1
    );
    final double enter = Math.max(0.0, Math.max(xRange[0], yRange[0]));
    final double exit = Math.min(1.0, Math.min(xRange[1], yRange[1]));
    return enter < exit;
  }

  private static double[] slabRange(
    final double origin,
    final double delta,
    final double minBound,
    final double maxBound
  ) {
    final double[] range;
    if (delta == 0.0) {
      range =
        origin > minBound && origin < maxBound
          ? new double[] { 0.0, 1.0 }
          : new double[] { 1.0, 0.0 };
    } else {
      final double first = (minBound - origin) / delta;
      final double second = (maxBound - origin) / delta;
      range = new double[] { Math.min(first, second), Math.max(first, second) };
    }
    return range;
  }

  @Test
  void exposesFleetSegmentMapperComponent() {
    final String simulationId = initialiseSimulation();
    assertThatCode(() ->
      simulationManager
        .getSimulation(simulationId)
        .getComponent(FleetSegmentMapper.class)
    ).doesNotThrowAnyException();
  }

  @Test
  void acceptsContractListingEveryMarketWithTheScenarioCurrency() {
    assertThatCode(() ->
      initialiseSimulation(
        UUID.randomUUID().toString(),
        NorthwesternMedScenario.class.getSimpleName(),
        contractListingScenarioMarkets("EUR")
      )
    ).doesNotThrowAnyException();
  }

  @Test
  void rejectsContractListingScenarioMarketsButNotTheirCurrency() {
    assertThatThrownBy(() ->
      initialiseSimulation(
        UUID.randomUUID().toString(),
        NorthwesternMedScenario.class.getSimpleName(),
        contractListingScenarioMarkets("USD")
      )
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error -> {
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.FAILED_PRECONDITION
      );
      assertThat(error.getStatus().getDescription())
        .contains("EUR")
        .contains("USD");
    });
  }

  /**
   * @return the default contract, with every market the NW Med scenario builds
   *         and {@code currencyCode} as its only currency.
   */
  private Items contractListingScenarioMarkets(final String currencyCode) {
    final Set<String> marketCodes = MarketLookup.biomassMarketsByCode(
      simulationManager.getSimulation(initialiseSimulation())
    ).keySet();
    return contractItems()
      .clearMarkets()
      .addAllMarkets(
        marketCodes
          .stream()
          .map(code -> Market.newBuilder().setMarketCode(code).build())
          .toList()
      )
      .clearCurrencies()
      .addCurrencies(Currency.newBuilder().setCurrencyCode(currencyCode))
      .build();
  }

  @SuppressWarnings("ResultOfMethodCallIgnored")
  @Test
  void canRunForAYear() {
    final int numYears = 1;
    final String simulationId = initialiseSimulation();
    LocalDateTime currentDateTime = START_DATE_TIME;
    final Period stepSize = Period.parse(STEP_SIZE);
    for (int i = 0; i < numYears * 12; i++) {
      step(simulationId, currentDateTime);
      currentDateTime = currentDateTime.plus(stepSize);
    }
    simulationStub.finaliseSimulation(
      FinaliseSimulationRequest.newBuilder()
        .setSimulationId(simulationId)
        .build()
    );
  }

  @Test
  void canRunSimulationsInParallel() {
    final Period stepSize = Period.parse(STEP_SIZE);
    final int numSteps = 12;
    final int numSimulations = 5;
    IntStream.range(0, numSimulations)
      .parallel()
      .mapToObj(i -> initialiseSimulation())
      .forEach(simulationId -> {
        try {
          LocalDateTime currentDateTime = START_DATE_TIME;
          for (int j = 0; j < numSteps; j++) {
            step(simulationId, currentDateTime);
            currentDateTime = currentDateTime.plus(stepSize);
          }
        } finally {
          simulationStub.finaliseSimulation(
            FinaliseSimulationRequest.newBuilder()
              .setSimulationId(simulationId)
              .build()
          );
        }
      });
  }
}

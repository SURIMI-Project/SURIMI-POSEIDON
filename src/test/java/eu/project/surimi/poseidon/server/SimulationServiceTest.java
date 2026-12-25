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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static tech.units.indriya.unit.Units.KILOGRAM;

import build.buf.gen.surimi.v1.*;
import eu.project.surimi.poseidon.scenarios.minimal.MinimalScenario;
import eu.project.surimi.poseidon.server.fleet.FleetSegmentMapper;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class SimulationServiceTest extends ServiceTest {

  public SimulationServiceTest() {
    super(MinimalScenario.class);
  }

  @Test
  void simulationCanBeStarted() {
    final String simulationId = UUID.randomUUID().toString();
    final InitialiseSimulationResponse response = initialiseSimulation(
      simulationId
    );
    assertThat(response.getSimulationId()).isEqualTo(simulationId);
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
  void rejectsFractionalStartDateTime() {
    final InitialiseSimulationRequest.Builder requestBuilder =
      initialiseSimulationRequest(
        UUID.randomUUID().toString(),
        MinimalScenario.class.getSimpleName(),
        contractItems().build(),
        KILOGRAM.getSymbol()
      );
    requestBuilder
      .getSimulationBuilder()
      .setStartDateTime(
        Server.toTimestamp(START_DATE_TIME).toBuilder().setNanos(500_000_000)
      );
    assertThatThrownBy(() ->
      simulationStub.initialiseSimulation(requestBuilder.build())
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error -> {
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.INVALID_ARGUMENT
      );
      assertThat(error.getStatus().getDescription()).contains(
        "simulation.start_date_time"
      );
    });
  }

  @Test
  void cantUseSameIdTwice() {
    final String simulationId = initialiseSimulation();
    assertThatThrownBy(() -> initialiseSimulation(simulationId)).isInstanceOf(
      StatusRuntimeException.class
    );
  }

  @Test
  void rejectsScenarioNameWithParentDirectoryTraversal() {
    assertThatThrownBy(() ->
      initialiseSimulation(UUID.randomUUID().toString(), "../MinimalScenario")
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error ->
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.INVALID_ARGUMENT
      )
    );
  }

  @Test
  void rejectsScenarioNameWithPathSeparator() {
    assertThatThrownBy(() ->
      initialiseSimulation(
        UUID.randomUUID().toString(),
        "minimal/MinimalScenario"
      )
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error ->
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.INVALID_ARGUMENT
      )
    );
  }

  @Test
  void acceptsContractWithSingleFleetSegment() {
    final String simulationId = UUID.randomUUID().toString();
    final InitialiseSimulationResponse response = initialiseSimulation(
      simulationId,
      MinimalScenario.class.getSimpleName(),
      contractItems()
        .clearFleetSegments()
        .addFleetSegments(
          FleetSegment.newBuilder()
            .setGearCode("G1")
            .setModel(Server.MODEL_NAME)
        )
        .build()
    );
    assertThat(response.getSimulationId()).isEqualTo(simulationId);
  }

  @Test
  void rejectsContractWithoutFleetSegments() {
    assertThatThrownBy(() ->
      initialiseSimulation(
        UUID.randomUUID().toString(),
        MinimalScenario.class.getSimpleName(),
        contractItems().clearFleetSegments().build()
      )
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error ->
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.INVALID_ARGUMENT
      )
    );
  }

  @Test
  void rejectsContractWhoseCurrenciesOmitAMarketCurrency() {
    assertThatThrownBy(() ->
      initialiseSimulation(
        UUID.randomUUID().toString(),
        MinimalScenario.class.getSimpleName(),
        contractItems()
          .clearCurrencies()
          .addCurrencies(Currency.newBuilder().setCurrencyCode("USD"))
          .build()
      )
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error -> {
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.FAILED_PRECONDITION
      );
      assertThat(error.getStatus().getDescription())
        .contains("GBP")
        .contains("USD")
        .containsAnyOf("'M1'", "'M2'");
    });
  }

  @Test
  void rejectsContractWithoutCurrencies() {
    assertThatThrownBy(() ->
      initialiseSimulation(
        UUID.randomUUID().toString(),
        MinimalScenario.class.getSimpleName(),
        contractItems().clearCurrencies().build()
      )
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error -> {
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.FAILED_PRECONDITION
      );
      assertThat(error.getStatus().getDescription()).contains(
        "lists no currencies"
      );
    });
  }

  @Test
  void acceptsContractListingMarketCurrencyAmongOthers() {
    assertThatCode(() ->
      initialiseSimulation(
        UUID.randomUUID().toString(),
        MinimalScenario.class.getSimpleName(),
        contractItems()
          .addCurrencies(Currency.newBuilder().setCurrencyCode("USD"))
          .build()
      )
    ).doesNotThrowAnyException();
  }

  @Test
  void ignoresCurrenciesOfMarketsOutsideTheContract() {
    assertThatCode(() ->
      initialiseSimulation(
        UUID.randomUUID().toString(),
        MinimalScenario.class.getSimpleName(),
        contractItems().clearCurrencies().clearMarkets().build()
      )
    ).doesNotThrowAnyException();
  }

  @Test
  void rejectsContractWithoutPoseidonFleetSegments() {
    assertThatThrownBy(() ->
      initialiseSimulation(
        UUID.randomUUID().toString(),
        MinimalScenario.class.getSimpleName(),
        contractItems()
          .clearFleetSegments()
          .addFleetSegments(
            FleetSegment.newBuilder().setGearCode("G1").setModel("EwE")
          )
          .addFleetSegments(FleetSegment.newBuilder().setGearCode("G2"))
          .build()
      )
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error ->
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.INVALID_ARGUMENT
      )
    );
  }

  @Test
  void rejectsContractWithOverlappingFleetSegments() {
    assertThatThrownBy(() ->
      initialiseSimulation(
        UUID.randomUUID().toString(),
        MinimalScenario.class.getSimpleName(),
        contractItems()
          .clearFleetSegments()
          .addFleetSegments(
            FleetSegment.newBuilder()
              .setGearCode("G1")
              .setModel(Server.MODEL_NAME)
          )
          .addFleetSegments(
            FleetSegment.newBuilder()
              .setGearCode("G1")
              .setCountryCode("ESP")
              .setModel(Server.MODEL_NAME)
          )
          .build()
      )
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error ->
      assertThat(error.getStatus().getCode()).isEqualTo(
        Status.Code.INVALID_ARGUMENT
      )
    );
  }

  @Test
  void canStartTwoSimulationsWithDifferentIds() {
    final String simulationId1 = UUID.randomUUID().toString();
    final String simulationId2 = UUID.randomUUID().toString();
    final InitialiseSimulationResponse response1 = initialiseSimulation(
      simulationId1
    );
    assertThat(response1.getSimulationId()).isEqualTo(simulationId1);
    final InitialiseSimulationResponse response2 = initialiseSimulation(
      simulationId2
    );
    assertThat(response2.getSimulationId()).isEqualTo(simulationId2);
  }

  @Test
  void canStartAndStepManySimulations() {
    for (int i = 0; i < 25; i++) {
      step(initialiseSimulation(), START_DATE_TIME);
    }
  }

  @Test
  void idBecomesAvailableAfterCancelling() {
    final String simulationId = initialiseSimulation();
    final CancelSimulationResponse cancelResponse =
      simulationStub.cancelSimulation(
        CancelSimulationRequest.newBuilder()
          .setSimulationId(simulationId)
          .build()
      );
    assertThat(cancelResponse.getSimulationId()).isEqualTo(simulationId);
    final InitialiseSimulationResponse initResponse = initialiseSimulation(
      simulationId
    );
    assertThat(initResponse.getSimulationId()).isEqualTo(simulationId);
  }

  @Test
  void idBecomesAvailableAfterFinalising() {
    final String simulationId = initialiseSimulation();
    final FinaliseSimulationResponse cancelResponse =
      simulationStub.finaliseSimulation(
        FinaliseSimulationRequest.newBuilder()
          .setSimulationId(simulationId)
          .build()
      );
    assertThat(cancelResponse.getSimulationId()).isEqualTo(simulationId);
    final InitialiseSimulationResponse initResponse = initialiseSimulation(
      simulationId
    );
    assertThat(initResponse.getSimulationId()).isEqualTo(simulationId);
  }

  @Test
  void canStep() {
    final String simulationId = initialiseSimulation();
    final SimulateStepResponse response1 = step(simulationId, START_DATE_TIME);
    assertThat(response1.getSimulationId()).isEqualTo(simulationId);
    final SimulateStepResponse response2 = step(
      simulationId,
      START_DATE_TIME.plus(Period.parse(STEP_SIZE))
    );
    assertThat(response2.getSimulationId()).isEqualTo(simulationId);
  }

  @Test
  void finalisingRunsTheFinalProcessesOnce() {
    final String simulationId = initialiseSimulation();
    final AtomicInteger finalProcessRuns = new AtomicInteger();
    simulationManager
      .getSimulation(simulationId)
      .addFinalProcess(finalProcessRuns::incrementAndGet);
    step(simulationId, START_DATE_TIME);
    assertThat(finalProcessRuns).hasValue(0);

    simulationStub.finaliseSimulation(
      FinaliseSimulationRequest.newBuilder()
        .setSimulationId(simulationId)
        .build()
    );

    assertThat(finalProcessRuns).hasValue(1);
  }

  @Test
  void cancellingDoesNotRunTheFinalProcesses() {
    final String simulationId = initialiseSimulation();
    final AtomicInteger finalProcessRuns = new AtomicInteger();
    simulationManager
      .getSimulation(simulationId)
      .addFinalProcess(finalProcessRuns::incrementAndGet);

    cancelSimulation(simulationId);

    assertThat(finalProcessRuns).hasValue(0);
  }

  @Test
  void startsAtTheRequestedDateTimeRatherThanTheScenarios() {
    final LocalDateTime requestedStart = LocalDateTime.of(1999, 6, 15, 12, 0);
    final String simulationId = UUID.randomUUID().toString();
    final InitialiseSimulationRequest.Builder request = validRequest();
    request.setSimulationId(simulationId);
    request
      .getSimulationBuilder()
      .setStartDateTime(Server.toTimestamp(requestedStart));

    simulationStub.initialiseSimulation(request.build());

    assertThat(
      simulationManager.getSimulation(simulationId).getTemporalSchedule().now()
    ).isEqualTo(requestedStart);
  }

  private static final String ID_IN_USE = UUID.randomUUID().toString();

  static Stream<Arguments> badInitialisationRequests() {
    return Stream.of(
      badInitialisationRequest(
        "ID already in use",
        request -> request.setSimulationId(ID_IN_USE),
        Status.Code.ALREADY_EXISTS,
        "Simulation already initialised"
      ),
      badInitialisationRequest(
        "ID that is not a UUID",
        request -> request.setSimulationId("simulation-1"),
        Status.Code.INVALID_ARGUMENT,
        "Invalid UUID: simulation-1"
      ),
      badInitialisationRequest(
        "Raster cell origin other than centroid",
        request ->
          request
            .getSimulationBuilder()
            .getGeographyBuilder()
            .setRasterCellOrigin(RasterCellOrigin.RASTER_CELL_ORIGIN_TOP_LEFT),
        Status.Code.FAILED_PRECONDITION,
        "Only centroid raster cell origin is supported"
      ),
      badInitialisationRequest(
        "No unit for mass",
        request ->
          request
            .getSimulationBuilder()
            .getStandardsBuilder()
            .getMeasurementsBuilder()
            .getUnitsBuilder(0)
            .setQuantity("speed"),
        Status.Code.NOT_FOUND,
        "Standard unit for mass not found"
      ),
      badInitialisationRequest(
        "Mass unit that cannot be read",
        request ->
          request
            .getSimulationBuilder()
            .getStandardsBuilder()
            .getMeasurementsBuilder()
            .getUnitsBuilder(0)
            .setUnit("stoneish"),
        Status.Code.INVALID_ARGUMENT,
        "stoneish"
      ),
      badInitialisationRequest(
        "Time step that is not a period",
        request -> request.getSimulationBuilder().setTimeStep("monthly"),
        Status.Code.INVALID_ARGUMENT,
        "Invalid period: monthly"
      )
    );
  }

  private static Arguments badInitialisationRequest(
    final String description,
    final Consumer<InitialiseSimulationRequest.Builder> mistake,
    final Status.Code expectedStatusCode,
    final String expectedMessage
  ) {
    return Arguments.of(
      Named.of(description, mistake),
      expectedStatusCode,
      expectedMessage
    );
  }

  @ParameterizedTest
  @MethodSource("badInitialisationRequests")
  void rejectsBadInitialisationRequests(
    final Consumer<InitialiseSimulationRequest.Builder> mistake,
    final Status.Code expectedStatusCode,
    final String expectedMessage
  ) {
    initialiseSimulation(ID_IN_USE);
    final InitialiseSimulationRequest.Builder request = validRequest();
    mistake.accept(request);

    assertThatThrownBy(() ->
      simulationStub.initialiseSimulation(request.build())
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error -> {
      assertThat(error.getStatus().getCode()).isEqualTo(expectedStatusCode);
      assertThat(error.getStatus().getDescription()).contains(expectedMessage);
    });
  }

  @Test
  void cannotStepACancelledSimulation() {
    final String simulationId = initialiseSimulation();
    cancelSimulation(simulationId);

    assertThatThrownBy(() ->
      step(simulationId, START_DATE_TIME)
    ).isInstanceOfSatisfying(StatusRuntimeException.class, error -> {
      assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND);
      assertThat(error.getStatus().getDescription()).contains(simulationId);
    });
  }

  @Test
  void reportsTheProtocolVersion() {
    assertThat(
      simulationStub
        .getProtocolVersion(GetProtocolVersionRequest.getDefaultInstance())
        .getProtocolVersion()
    ).isEqualTo(Server.PROTOCOL_VERSION);
  }

  @Test
  void checksTheInputsBeforeEachInitialisation() {
    assertThat(inputsChecks).hasValue(0);

    final String simulationId = initialiseSimulation();
    assertThat(inputsChecks).hasValue(1);

    step(simulationId, START_DATE_TIME);
    initialiseSimulation();
    assertThat(inputsChecks).hasValue(2);

    // Before anything else, so even when the request is then refused
    assertThatThrownBy(() -> initialiseSimulation("not a UUID")).isInstanceOf(
      StatusRuntimeException.class
    );
    assertThat(inputsChecks).hasValue(3);
  }

  private static InitialiseSimulationRequest.Builder validRequest() {
    return initialiseSimulationRequest(
      UUID.randomUUID().toString(),
      MinimalScenario.class.getSimpleName(),
      contractItems().build(),
      KILOGRAM.getSymbol()
    );
  }

  private void cancelSimulation(final String simulationId) {
    simulationStub.cancelSimulation(
      CancelSimulationRequest.newBuilder().setSimulationId(simulationId).build()
    );
  }
}

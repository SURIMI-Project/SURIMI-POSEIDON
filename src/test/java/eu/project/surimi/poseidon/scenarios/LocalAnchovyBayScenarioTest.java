/*
 * POSEIDON: an agent-based model of fisheries
 * Copyright (c) 2026, University of Oxford.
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

import static com.google.common.collect.MoreCollectors.onlyElement;
import static eu.project.surimi.poseidon.scenarios.anchovybay.AnchovyBayScenario.START_DATE;
import static java.time.ZoneOffset.UTC;
import static java.time.temporal.ChronoUnit.DAYS;
import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static uk.ac.ox.poseidon.core.Scope.resolve;
import static uk.ac.ox.poseidon.core.functions.VoidInputFunctions.toSupplier;
import static uk.ac.ox.poseidon.core.providers.constant.Factories.constant;
import static uk.ac.ox.poseidon.core.providers.temporal.Factories.now;
import static uk.ac.ox.poseidon.core.testing.ScenarioAddresses.addressOf;
import static uk.ac.ox.poseidon.core.testing.ScenarioAddresses.factoryAt;
import static uk.ac.ox.poseidon.core.time.Factories.duration;
import static uk.ac.ox.poseidon.core.time.Factories.hours;

import eu.project.surimi.poseidon.regulations.TotalAllowableCatchQuotas;
import eu.project.surimi.poseidon.scenarios.anchovybay.LocalAnchovyBayScenario;
import eu.project.surimi.poseidon.server.fleet.FleetSegment;
import eu.project.surimi.poseidon.server.fleet.FleetSegmentMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.Period;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.assertj.core.data.Offset;
import org.assertj.core.groups.Tuple;
import org.joda.money.CurrencyUnit;
import org.joda.money.Money;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.threeten.extra.Interval;
import tech.tablesaw.api.Row;
import tech.tablesaw.api.Table;
import uk.ac.ox.poseidon.biology.biomass.Biomass;
import uk.ac.ox.poseidon.biology.biomass.BiomassGrid;
import uk.ac.ox.poseidon.biology.buckets.Bucket;
import uk.ac.ox.poseidon.biology.species.Species;
import uk.ac.ox.poseidon.core.AgentLevelFactory;
import uk.ac.ox.poseidon.core.AgentScope;
import uk.ac.ox.poseidon.core.ComponentSelector;
import uk.ac.ox.poseidon.core.Factory;
import uk.ac.ox.poseidon.core.Reporter;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.core.ScenarioCheck;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.SimulationLevelFactory;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.core.events.SimpleListener;
import uk.ac.ox.poseidon.core.functions.MapEntryFactory;
import uk.ac.ox.poseidon.core.functions.MapLookupFactory;
import uk.ac.ox.poseidon.core.predicates.ConditionFactory;
import uk.ac.ox.poseidon.core.predicates.ContainsFactory;
import uk.ac.ox.poseidon.core.predicates.logical.AllOfFactory;
import uk.ac.ox.poseidon.core.predicates.logical.AnyOfFactory;
import uk.ac.ox.poseidon.core.providers.constant.ConstantFactory;
import uk.ac.ox.poseidon.core.utils.ObjectFactory;
import uk.ac.ox.poseidon.fishing.catches.CatchCategory;
import uk.ac.ox.poseidon.fishing.choices.EpsilonGreedyPickerFactory;
import uk.ac.ox.poseidon.fishing.choices.GreedyPickerFactory;
import uk.ac.ox.poseidon.fishing.choices.NearbyCellPickerFactory;
import uk.ac.ox.poseidon.fishing.choices.NetOptionValuesFactory;
import uk.ac.ox.poseidon.fishing.choices.OptionValues;
import uk.ac.ox.poseidon.fishing.market.BiomassMarket;
import uk.ac.ox.poseidon.fishing.market.HomePortCatchValuationFactory;
import uk.ac.ox.poseidon.fishing.market.MarketGrid;
import uk.ac.ox.poseidon.fishing.market.Sale;
import uk.ac.ox.poseidon.fishing.regulations.predicates.FishingAtCellIsPermittedFactory;
import uk.ac.ox.poseidon.fishing.tasks.fishing.FishingActionEvent;
import uk.ac.ox.poseidon.fishing.travel.TravelTimeHomeFromCellFactory;
import uk.ac.ox.poseidon.fishing.travel.TravelTimeToCellFactory;
import uk.ac.ox.poseidon.fishing.trips.BasicTripPlannerFactory;
import uk.ac.ox.poseidon.fishing.trips.FishingTripEndEvent;
import uk.ac.ox.poseidon.fishing.trips.FishingTripStartEvent;
import uk.ac.ox.poseidon.fishing.trips.PlannedInitialDestinationFactory;
import uk.ac.ox.poseidon.fishing.trips.TripPlan;
import uk.ac.ox.poseidon.fishing.trips.TripPlanner;
import uk.ac.ox.poseidon.fishing.vessels.DockingEvent;
import uk.ac.ox.poseidon.fishing.vessels.Trip;
import uk.ac.ox.poseidon.fishing.vessels.Vessel;
import uk.ac.ox.poseidon.fishing.vessels.VesselSpecification;
import uk.ac.ox.poseidon.fishing.vessels.holds.Hold;
import uk.ac.ox.poseidon.fishing.vessels.holds.StandardBiomassHoldFactory;
import uk.ac.ox.poseidon.geography.Coordinate;
import uk.ac.ox.poseidon.geography.Destination;
import uk.ac.ox.poseidon.geography.bathymetry.BathymetricGrid;
import uk.ac.ox.poseidon.geography.grids.Cell;
import uk.ac.ox.poseidon.geography.grids.ModelGrid;
import uk.ac.ox.poseidon.geography.grids.StaticNetCdfGridReader;
import uk.ac.ox.poseidon.geography.grids.extractors.GridReadingFactory;
import uk.ac.ox.poseidon.geography.ports.PortGrid;
import uk.ac.ox.poseidon.io.tables.DurationFromRowFactory;
import uk.ac.ox.poseidon.io.tables.MapFromTableFactory;

// The local scenario plays the pipeline's monthly biomass maps and prices in
// place of the controller's messages. Compare against pipeline files, whose
// contents can change with revisions of the model.
class LocalAnchovyBayScenarioTest {

  private static final Path INPUT_PATH = Path.of("inputs", "anchovy_bay");
  static final String GEAR_ATTRIBUTE = "main_fishing_gear";
  // Movement rounds up each hop. The planner rounds up the whole leg.
  private static final Duration TRAVEL_ROUNDING_TOLERANCE = Duration.ofSeconds(
    60
  );

  // Travel times are estimated from the vessel's cell, which can lie a hop,
  // under two hours of travel, from its position.
  private static final Duration TRAVEL_TIME_TOLERANCE = Duration.ofHours(2);

  private static final Offset<Double> CENT_ROUNDING_TOLERANCE = Offset.offset(
    0.005 + 1e-9
  );
  private Simulation simulation;
  private FactoryInventory factoryInventory;

  @BeforeEach
  void startSimulation() {
    factoryInventory = new FactoryInventory();
    simulation = new LocalAnchovyBayScenario()
      .get()
      .withComponent("factoryInventory", factoryInventory)
      .startNewSimulation(1);
  }

  @AfterEach
  void finishSimulation() {
    simulation.finish();
  }

  private void assertVesselsMatchTheRegisterAndHomePortCells() {
    final ModelGrid modelGrid = simulation.getComponent(ModelGrid.class);
    final var portCells = table("ports.csv")
      .stream()
      .collect(
        toMap(
          row -> row.getString("port_code"),
          row ->
            modelGrid.toCell(
              new Coordinate(row.getDouble("lon"), row.getDouble("lat"))
            )
        )
      );
    final var registeredVessels = table("fleet_register.csv")
      .stream()
      .map(row ->
        tuple(
          row.getString("cfr"),
          row.getString(GEAR_ATTRIBUTE),
          row.getString("place_of_registration"),
          portCells.get(row.getString("place_of_registration"))
        )
      )
      .toList();

    assertThat(vessels())
      .extracting(
        Vessel::getId,
        LocalAnchovyBayScenarioTest::gearCode,
        vessel -> vessel.getHomePort().orElseThrow().getCode(),
        vessel -> vessel.getHomePortCell().orElseThrow()
      )
      .containsExactlyInAnyOrderElementsOf(registeredVessels);
  }

  @Test
  void registeredFleetsSellCatchableSpeciesAtTheirCategoryPrices() {
    final var catchCategoryCodes = table("fleet_characteristics.csv")
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> row.getString("catch_category_code")
        )
      );
    final var catchableSpeciesKeys = table("catchabilities.csv")
      .stream()
      .filter(row -> row.getNumber("catchability") > 0)
      .map(row ->
        tuple(
          row.getString("gear_code"),
          row.getString("species_code"),
          row.isMissing("life_stage") ? null : row.getString("life_stage")
        )
      )
      .collect(toSet());
    final var pricesInEurosPerKg = pricesFromFile();
    final var holdSelector = holdSelector();
    final var valuationFactory = factoryInventory.onlyFactory(
      HomePortCatchValuationFactory.class
    );
    final var scope = SimulationScope.of(simulation);
    final List<Sale> sales = new ArrayList<>();
    simulation
      .getEventManager()
      .addListener(new SimpleListener<>(Sale.class, sales::add));
    simulation.getEventManager().addListener(
      new SimpleListener<>(FishingActionEvent.class, event -> {
        final Vessel vessel = event.getVessel();
        final Bucket retainedCatch = event
          .getOutcome()
          .getDisposition()
          .getRetained();
        if (!retainedCatch.isEmpty()) {
          final Hold hold = resolve(
            holdSelector,
            AgentScope.of(scope, vessel)
          ).get();
          assertThat(hold.getContent().getBuckets().keySet())
            .extracting(CatchCategory::getCode)
            .containsExactly(catchCategoryCodes.get(gearCode(vessel)));
        }
      })
    );

    runThroughFirstLandings();

    assertVesselsMatchTheRegisterAndHomePortCells();
    assertThat(
      sales
        .stream()
        .filter(sale -> !sale.getItems().isEmpty())
        .map(sale -> gearCode(sale.getVessel()))
        .collect(toSet())
    ).containsExactlyInAnyOrderElementsOf(gearCodesInSeasonAtStart());
    for (final Sale sale : sales) {
      assertThat(sale.getUnsold().isEmpty()).isTrue();
      for (final Sale.Item item : sale.getItems()) {
        final String gearCode = gearCode(sale.getVessel());
        assertThat(item.getContent().asKg()).isPositive();
        assertThat(catchableSpeciesKeys).contains(
          catchKey(gearCode, item.getSpecies())
        );
        assertThat(item.getCategory().getCode()).isEqualTo(
          catchCategoryCodes.get(gearCode)
        );
        final var priceKey = new PriceKey(
          sale.getMarket().getCode(),
          item.getSpecies().getCode(),
          item.getCategory().getCode()
        );
        final double priceInEurosPerKg = pricesInEurosPerKg
          .get(priceKey)
          .floorEntry(sale.getDateTime().toLocalDate())
          .getValue();
        assertThat(
          item.getPrice().valueFor(Biomass.ofKg(1)).getAmount().doubleValue()
        ).isEqualTo(priceInEurosPerKg);
      }
    }
    // The schedule leaves events at the run's end for the next step.
    final LocalDate lastProcessedDate = simulation
      .getTemporalSchedule()
      .now()
      .minusSeconds(1)
      .toLocalDate();
    for (final Vessel vessel : vessels()) {
      final String gearCode = gearCode(vessel);
      final var catchValuation = resolve(
        valuationFactory,
        AgentScope.of(scope, vessel)
      )
        .get()
        .forCurrentCircumstances();
      final String marketCode = vessel.getHomePort().orElseThrow().getCode();
      simulation
        .getComponents(Species.class)
        .stream()
        .filter(species ->
          catchableSpeciesKeys.contains(catchKey(gearCode, species))
        )
        .forEach(species -> {
          final var priceKey = new PriceKey(
            marketCode,
            species.getCode(),
            catchCategoryCodes.get(gearCode)
          );
          final double priceInEurosPerKg = pricesInEurosPerKg
            .get(priceKey)
            .floorEntry(lastProcessedDate)
            .getValue();
          assertThat(catchValuation.applyAsDouble(Bucket.of(species, 1.0)))
            .as(
              "value per kg of %s for gear %s at %s",
              species,
              gearCode,
              marketCode
            )
            .isEqualTo(priceInEurosPerKg);
        });
    }
  }

  @Test
  void vesselsRespectTheirGearHabitatRestrictions() {
    final var habitatsByGear = table("fishing_habitat_restrictions.csv")
      .stream()
      .collect(
        groupingBy(
          row -> row.getString("gear_code"),
          mapping(row -> row.getString("habitat"), toSet())
        )
      );
    final var bathymetricGrid = simulation.getComponent(BathymetricGrid.class);
    final var modelGrid = simulation.getComponent(ModelGrid.class);
    final Map<String, double[][]> habitatGrids;
    try (
      final var reader = new StaticNetCdfGridReader(
        INPUT_PATH.resolve("habitat_grids.nc"),
        "latitude",
        "longitude"
      )
    ) {
      habitatGrids = reader
        .getDataVariableNames()
        .stream()
        .collect(toMap(habitat -> habitat, reader::readGrid));
    }
    final List<FishingActionEvent> fishingEvents = new ArrayList<>();
    simulation
      .getEventManager()
      .addListener(
        new SimpleListener<>(FishingActionEvent.class, fishingEvents::add)
      );

    runThroughFirstLandings();

    assertThat(fishingEvents)
      .isNotEmpty()
      .allSatisfy(event -> {
        final String gearCode = gearCode(event.getVessel());
        final var cell = modelGrid.toCell(
          event.getAction().getStartCoordinate()
        );
        assertThat(bathymetricGrid.isActiveWater(cell))
          .as("water at %s", cell)
          .isTrue();
        if (habitatsByGear.containsKey(gearCode)) {
          assertThat(habitatsByGear.get(gearCode)).anySatisfy(habitat ->
            assertThat(habitatGrids.get(habitat)[cell.getX()][cell.getY()])
              .as("%s share at %s fished by %s", habitat, cell, gearCode)
              .isPositive()
          );
        }
      });
  }

  @Test
  void habitatBranchesMatchTheRestrictionTable() {
    final Set<String> habitats = table("fishing_habitat_restrictions.csv")
      .stringColumn("habitat")
      .asSet();

    assertThat(
      factoryInventory
        .factoriesOfClass(EpsilonGreedyPickerFactory.class)
        .toList()
    )
      .hasSize(2)
      .allSatisfy(picker -> {
        final var explorer = (NearbyCellPickerFactory<?>) picker.getExplorer();
        final var exploiter = (GreedyPickerFactory<?, ?>) picker.getExploiter();
        final var cellEligibility = (AllOfFactory<
          ?,
          ?
        >) explorer.getCellEligibilityCriterion();
        assertThat(exploiter.getOptionEligibilityCriterion()).isSameAs(
          cellEligibility
        );
        final var cellIsFishable = (AllOfFactory<?, ?>) cellEligibility
          .getPredicates()
          .getFirst();
        final var habitatAccess = (AnyOfFactory<?, ?>) cellIsFishable
          .getPredicates()
          .getLast();
        assertThat(
          habitatAccess
            .getPredicates()
            .stream()
            .skip(1)
            .map(branch -> habitatAndGridLayer((AllOfFactory<?, ?>) branch))
            .toList()
        ).containsExactlyInAnyOrderElementsOf(
          habitats
            .stream()
            .map(habitat -> tuple(habitat, habitat))
            .toList()
        );
      });
  }

  // Given different predicates, a vessel could plan a cell that the check
  // after its wait in port then rejects, and lose a day at each attempt.
  @Test
  void thePlannedCellIsCheckedWithThePredicateItWasPickedWith() {
    final ConditionFactory<?, ?, ?> plannedCellCheck = factoryInventory
      .factoriesOfClass(ConditionFactory.class)
      .map(condition -> (ConditionFactory<?, ?, ?>) condition)
      .filter(
        condition ->
          condition.getSubject() instanceof PlannedInitialDestinationFactory
      )
      .collect(onlyElement());

    assertThat(plannedCellCheck.getPredicate()).isSameAs(
      exploiterOf(departurePicker()).getOptionEligibilityCriterion()
    );
  }

  @Test
  void theScenarioHoldsOneFishingAtCellIsPermittedFactory() {
    factoryInventory.onlyFactory(FishingAtCellIsPermittedFactory.class);
  }

  private static Tuple habitatAndGridLayer(final AllOfFactory<?, ?> branch) {
    final var membership = (ConditionFactory<?, ?, ?>) branch
      .getPredicates()
      .getFirst();
    final var containsFactory = (ContainsFactory<
      ?,
      ?
    >) membership.getPredicate();
    final var constantFactory = (ConstantFactory<?>) containsFactory.getValue();
    final var habitat = (
      (ObjectFactory<?>) constantFactory.getObject()
    ).getValue();
    final var positiveShare = (ConditionFactory<?, ?, ?>) branch
      .getPredicates()
      .getLast();
    final var reading = (GridReadingFactory) positiveShare.getSubject();
    final var gridEntry = (MapEntryFactory<?, ?, ?>) reading.getGrid();
    return tuple(habitat, gridEntry.getKey());
  }

  @Test
  void vesselsWaitInPortAndCompleteTripsWithinTheirTimeLimits() {
    final var characteristics = table("fleet_characteristics.csv");
    final var minimumTimeInPort = characteristics
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> durationFromHoursColumn(row, "minimum_time_in_port_in_hours")
        )
      );
    final var tripLimits = characteristics
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> durationFromHoursColumn(row, "trip_limit_in_hours")
        )
      );
    // Registered vessels start docked when they are created. Docking events
    // supply the start times of their subsequent port stays.
    final var portStayStarts = table("fleet_register.csv")
      .stream()
      .collect(
        toMap(
          row -> row.getString("cfr"),
          row -> row.getDate("event_start_date").atStartOfDay()
        )
      );
    final List<FishingTripEndEvent> tripEndEvents = new ArrayList<>();
    simulation
      .getEventManager()
      .addListener(
        new SimpleListener<>(DockingEvent.class, event ->
          portStayStarts.put(event.getVessel().getId(), event.getDateTime())
        )
      );
    simulation.getEventManager().addListener(
      new SimpleListener<>(FishingTripStartEvent.class, departure -> {
        final Vessel vessel = departure.getVessel();
        final LocalDateTime stayStart = portStayStarts.remove(vessel.getId());
        assertThat(stayStart)
          .as("port stay before departure of %s", vessel.getId())
          .isNotNull();
        assertThat(Duration.between(stayStart, departure.getStartDateTime()))
          .as("time in port before departure of %s", vessel.getId())
          .isGreaterThanOrEqualTo(minimumTimeInPort.get(gearCode(vessel)));
      })
    );
    simulation
      .getEventManager()
      .addListener(
        new SimpleListener<>(FishingTripEndEvent.class, tripEndEvents::add)
      );

    runThroughFirstLandings();

    assertThat(
      tripEndEvents
        .stream()
        .map(event -> gearCode(event.getVessel()))
        .collect(toSet())
    ).containsExactlyInAnyOrderElementsOf(gearCodesInSeasonAtStart());
    assertThat(tripEndEvents).allSatisfy(event ->
      assertThat(event.getTotalTimeAtSea())
        .as("time at sea for %s", event.getVessel().getId())
        .isLessThanOrEqualTo(
          tripLimits
            .get(gearCode(event.getVessel()))
            .plus(TRAVEL_ROUNDING_TOLERANCE)
        )
    );
  }

  @Test
  void tripsPayForTimeAtSeaAndTimeFishedAndSellLandingsAtFilePrices() {
    final var costs = table("fleet_costs.csv");
    final Map<String, Double> costPerHourAtSeaInCostCurrency = costs
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> roundedToTheCent(row.getNumber("cost_per_hour_at_sea"))
        )
      );
    final Map<String, Double> costPerHourFishingInCostCurrency = costs
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> roundedToTheCent(row.getNumber("cost_per_hour_fishing"))
        )
      );
    final Map<String, CurrencyUnit> costCurrencies = costs
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> CurrencyUnit.of(row.getString("currency"))
        )
      );
    // Landings are valued at the file's prices, which share the costs'
    // currency.
    assertThat(
      table("prices.csv").stringColumn("currency").asSet()
    ).containsExactlyElementsOf(
      costCurrencies
        .values()
        .stream()
        .map(CurrencyUnit::getCode)
        .collect(toSet())
    );
    final var pricesPerKg = pricesFromFile();
    final Map<Vessel, Duration> timeFished = new HashMap<>();
    final Map<Vessel, Double> landingsValue = new HashMap<>();
    final Map<Vessel, Integer> roundingCounts = new HashMap<>();
    final List<FishingTripEndEvent> tripEndEvents = new ArrayList<>();
    final var eventManager = simulation.getEventManager();
    eventManager.addListener(
      new SimpleListener<>(FishingTripStartEvent.class, event -> {
        timeFished.put(event.getVessel(), Duration.ZERO);
        landingsValue.put(event.getVessel(), 0.0);
        // One rounding for each of the two costs.
        roundingCounts.put(event.getVessel(), 2);
      })
    );
    eventManager.addListener(
      new SimpleListener<>(FishingActionEvent.class, event ->
        timeFished.merge(
          event.getVessel(),
          event.getAction().getDuration(),
          Duration::plus
        )
      )
    );
    eventManager.addListener(
      new SimpleListener<>(Sale.class, sale -> {
        for (final Sale.Item item : sale.getItems()) {
          final double pricePerKg = pricesPerKg
            .get(
              new PriceKey(
                sale.getMarket().getCode(),
                item.getSpecies().getCode(),
                item.getCategory().getCode()
              )
            )
            .floorEntry(sale.getDateTime().toLocalDate())
            .getValue();
          landingsValue.merge(
            sale.getVessel(),
            item.getContent().asKg() * pricePerKg,
            Double::sum
          );
        }
        // A sale's total is rounded once.
        roundingCounts.merge(sale.getVessel(), 1, Integer::sum);
      })
    );
    eventManager.addListener(
      new SimpleListener<>(FishingTripEndEvent.class, event -> {
        final Vessel vessel = event.getVessel();
        final String gearCode = gearCode(vessel);
        final double expectedBalance =
          landingsValue.get(vessel) -
          inHours(event.getTotalTimeAtSea()) *
            costPerHourAtSeaInCostCurrency.get(gearCode) -
          inHours(timeFished.get(vessel)) *
            costPerHourFishingInCostCurrency.get(gearCode);
        // Each rounding is to the cent.
        final Money balance = requireNonNull(
          event.getBalances().get(costCurrencies.get(gearCode)),
          "no balance in the costs' currency"
        );
        assertThat(balance.getAmount().doubleValue())
          .as("balance of a trip of %s", vessel.getId())
          .isCloseTo(
            expectedBalance,
            Offset.offset(0.005 * roundingCounts.get(vessel))
          );
        tripEndEvents.add(event);
      })
    );

    runThroughFirstLandings();

    assertThat(
      tripEndEvents
        .stream()
        .map(event -> gearCode(event.getVessel()))
        .collect(toSet())
    ).containsExactlyInAnyOrderElementsOf(gearCodesInSeasonAtStart());
    assertThat(landingsValue.values()).anySatisfy(value ->
      assertThat(value).isPositive()
    );
    assertThat(timeFished.values()).anySatisfy(duration ->
      assertThat(duration).isPositive()
    );
  }

  @Test
  void tripsEndOnAFullHoldBeforeTheirTimeLimitWithNoMoreThanTheHoldOnBoard() {
    final var holdCapacities = holdCapacitiesInKg();
    final var tripLimits = table("fleet_characteristics.csv")
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> durationFromHoursColumn(row, "trip_limit_in_hours")
        )
      );
    final var holdSelector = holdSelector();
    final var scope = SimulationScope.of(simulation);
    final ModelGrid modelGrid = simulation.getComponent(ModelGrid.class);
    final PortGrid portGrid = simulation.getComponent(PortGrid.class);
    final Map<Vessel, Double> catchOnBoardInKg = new HashMap<>();
    final Map<Vessel, Cell> cellWhereHoldFilled = new HashMap<>();
    final List<FishingTripEndEvent> fullHoldTripEnds = new ArrayList<>();
    final var eventManager = simulation.getEventManager();
    eventManager.addListener(
      new SimpleListener<>(FishingTripStartEvent.class, event -> {
        final Vessel vessel = event.getVessel();
        catchOnBoardInKg.put(
          vessel,
          resolve(holdSelector, AgentScope.of(scope, vessel))
            .get()
            .getContent()
            .getTotalBiomassInKg()
        );
        cellWhereHoldFilled.remove(vessel);
      })
    );
    eventManager.addListener(
      new SimpleListener<>(FishingActionEvent.class, event -> {
        final Vessel vessel = event.getVessel();
        final double capacityInKg = holdCapacities.get(gearCode(vessel));
        assertThat(holdIsFull(catchOnBoardInKg.get(vessel), capacityInKg))
          .as("%s fishing with a full hold", vessel.getId())
          .isFalse();
        final double newCatchOnBoardInKg = catchOnBoardInKg.merge(
          vessel,
          event
            .getOutcome()
            .getDisposition()
            .getRetained()
            .getTotalBiomassInKg(),
          Double::sum
        );
        assertThat(newCatchOnBoardInKg)
          .as("catch on board of %s", vessel.getId())
          .isLessThanOrEqualTo(capacityInKg * (1 + Hold.FULLNESS_TOLERANCE));
        if (holdIsFull(newCatchOnBoardInKg, capacityInKg)) {
          cellWhereHoldFilled.put(
            vessel,
            modelGrid.toCell(event.getAction().getStartCoordinate())
          );
        }
      })
    );
    eventManager.addListener(
      new SimpleListener<>(FishingTripEndEvent.class, event -> {
        final Vessel vessel = event.getVessel();
        final Cell fillingCell = cellWhereHoldFilled.get(vessel);
        if (fillingCell != null) {
          // The last destination is the home port. No cell was chosen after
          // the set that filled the hold.
          final var destinations = event.getDestinations();
          assertThat(
            destinations.get(destinations.size() - 2).getCell(portGrid)
          )
            .as("last cell of a full-hold trip of %s", vessel.getId())
            .isEqualTo(fillingCell);
          fullHoldTripEnds.add(event);
        }
      })
    );

    runThroughFirstLandings();

    // A trip whose planned sum equals its limit is eligible, as the
    // eligibility predicate's not(greaterThan) allows. The planner's timing is
    // approximate and nothing guards the limit's edge, so the trip may end a
    // few seconds after it.
    assertThat(fullHoldTripEnds)
      .isNotEmpty()
      .allSatisfy(event ->
        assertThat(event.getTotalTimeAtSea())
          .as(
            "time at sea of a full-hold trip of %s",
            event.getVessel().getId()
          )
          .isLessThanOrEqualTo(
            tripLimits
              .get(gearCode(event.getVessel()))
              .plus(TRAVEL_ROUNDING_TOLERANCE)
          )
      );
  }

  @Test
  void fishingKillsNoDiscardsAndRetainsNoMoreThanTheHoldHasRoomFor() {
    final var holdCapacities = holdCapacitiesInKg();
    final var holdSelector = holdSelector();
    final var scope = SimulationScope.of(simulation);
    final List<FishingActionEvent> fishingEvents = new ArrayList<>();
    simulation.getEventManager().addListener(
      new SimpleListener<>(FishingActionEvent.class, event -> {
        final Vessel vessel = event.getVessel();
        final Hold hold = resolve(
          holdSelector,
          AgentScope.of(scope, vessel)
        ).get();
        final var disposition = event.getOutcome().getDisposition();
        final double retainedCatchInKg = disposition
          .getRetained()
          .getTotalBiomassInKg();
        final double capacityInKg = holdCapacities.get(gearCode(vessel));
        assertThat(hold.getTotalCapacityInKg()).isEqualTo(capacityInKg);
        // The event follows the set, so the hold already has its catch.
        final double roomInKg =
          capacityInKg -
          (hold.getContent().getTotalBiomassInKg() - retainedCatchInKg);
        assertThat(disposition.getDiscardedDead().getTotalBiomassInKg())
          .as("dead discards of %s", vessel.getId())
          .isZero();
        assertThat(retainedCatchInKg)
          .as("catch retained by %s", vessel.getId())
          .isLessThanOrEqualTo(
            roomInKg + capacityInKg * Hold.FULLNESS_TOLERANCE
          );
        fishingEvents.add(event);
      })
    );

    runThroughFirstLandings();

    assertThat(fishingEvents).isNotEmpty();
    assertThat(fishingEvents).anySatisfy(event ->
      assertThat(
        event
          .getOutcome()
          .getDisposition()
          .getDiscardedAlive()
          .getTotalBiomassInKg()
      ).isPositive()
    );
  }

  // The selector's entries are all hold factories, so it selects a vessel's
  // hold.
  @SuppressWarnings("unchecked")
  private ComponentSelector<Vessel, Hold> holdSelector() {
    final List<ComponentSelector<?, ?>> holdSelectors = factoryInventory
      .factoriesOfClass(ComponentSelector.class)
      .<ComponentSelector<?, ?>>map(selector -> selector)
      .filter(
        selector ->
          !selector.getEntries().isEmpty() &&
          selector
            .getEntries()
            .values()
            .stream()
            .allMatch(StandardBiomassHoldFactory.class::isInstance)
      )
      .toList();
    assertThat(holdSelectors).hasSize(1);
    return (ComponentSelector<Vessel, Hold>) holdSelectors.getFirst();
  }

  private static Map<String, Double> holdCapacitiesInKg() {
    return table("fleet_characteristics.csv")
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> row.getNumber("hold_capacity_in_kg")
        )
      );
  }

  private static boolean holdIsFull(
    final double catchOnBoardInKg,
    final double capacityInKg
  ) {
    return catchOnBoardInKg >= capacityInKg * (1 - Hold.FULLNESS_TOLERANCE);
  }

  // Money holds the hourly rates to the cent.
  private static double roundedToTheCent(final double amount) {
    return BigDecimal.valueOf(amount)
      .setScale(2, RoundingMode.HALF_EVEN)
      .doubleValue();
  }

  private static double inHours(final Duration duration) {
    return duration.toSeconds() / 3600.0;
  }

  @Test
  void vesselsLeaveInSeasonAtTheirPlannedDepartureAndFishWithinTheirHours() {
    final var characteristics = table("fleet_characteristics.csv");
    final Map<String, FishingHours> fishingHours = fishingHoursByGear();
    final Map<String, Season> seasons = seasonsByGear();
    final var minimumTimeInPort = characteristics
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> durationFromHoursColumn(row, "minimum_time_in_port_in_hours")
        )
      );
    // Each fleet's first full daily window of fishing hours that opens in its
    // season once its vessels' first minimum time in port is over.
    final LocalDateTime startDateTime = simulation.getTemporalSchedule().now();
    final Map<String, LocalDateTime> firstWindowEnds = new HashMap<>();
    seasons.forEach((gearCode, season) ->
      firstWindowEnds.put(
        gearCode,
        fishingHours
          .get(gearCode)
          .endOfFirstWindowOpeningAtOrAfter(
            max(
              season.nextOpeningAtOrAfter(startDateTime.toLocalDate()),
              startDateTime.plus(minimumTimeInPort.get(gearCode))
            )
          )
      )
    );
    final var tripPlannerFactory = factoryInventory.onlyFactory(
      BasicTripPlannerFactory.class
    );
    final var travelTimeFactory = factoryInventory.onlyFactory(
      TravelTimeToCellFactory.class
    );
    final var scope = SimulationScope.of(simulation);
    final PortGrid portGrid = simulation.getComponent(PortGrid.class);
    final ModelGrid modelGrid = simulation.getComponent(ModelGrid.class);
    final Map<String, LocalDateTime> portStayStarts = table(
      "fleet_register.csv"
    )
      .stream()
      .collect(
        toMap(
          row -> row.getString("cfr"),
          row -> row.getDate("event_start_date").atStartOfDay()
        )
      );
    final Map<Vessel, PlannedTrip> plannedTrips = new HashMap<>();
    final List<Map.Entry<String, LocalDateTime>> plannedArrivals =
      new ArrayList<>();
    final List<FishingTripStartEvent> departures = new ArrayList<>();
    final List<FishingActionEvent> sets = new ArrayList<>();
    final var eventManager = simulation.getEventManager();
    eventManager.addListener(
      new SimpleListener<>(DockingEvent.class, event ->
        portStayStarts.put(event.getVessel().getId(), event.getDateTime())
      )
    );
    eventManager.addListener(
      new SimpleListener<>(FishingTripStartEvent.class, departure -> {
        final Vessel vessel = departure.getVessel();
        final var vesselScope = AgentScope.of(scope, vessel);
        final TripPlanner<?> tripPlanner = resolvedFor(
          tripPlannerFactory,
          vesselScope
        );
        final TripPlan<?> plan = tripPlanner.getPlan().orElseThrow();
        final Cell plannedCell = plan.getInitialDestination().getCell(portGrid);
        final Duration plannedTravelTime = cellDurations(
          travelTimeFactory,
          vesselScope
        ).apply(vessel, plannedCell);
        final String vesselId = vessel.getId();
        assertThat(departure.getStartDateTime())
          .as("departure of %s", vesselId)
          .isEqualTo(plan.getDepartureDateTime());
        assertThat(
          Duration.between(
            portStayStarts.get(vesselId),
            departure.getStartDateTime()
          )
        )
          .as("time in port before departure of %s", vesselId)
          .isGreaterThanOrEqualTo(minimumTimeInPort.get(gearCode(vessel)));
        final LocalDateTime plannedArrival = departure
          .getStartDateTime()
          .plus(plannedTravelTime);
        assertThat(fishingHours.get(gearCode(vessel)).contain(plannedArrival))
          .as("%s arriving within its hours at %s", vesselId, plannedArrival)
          .isTrue();
        plannedTrips.put(vessel, new PlannedTrip(plannedCell, plannedArrival));
        plannedArrivals.add(Map.entry(gearCode(vessel), plannedArrival));
        departures.add(departure);
      })
    );
    eventManager.addListener(
      new SimpleListener<>(FishingActionEvent.class, event -> {
        final Vessel vessel = event.getVessel();
        final String vesselId = vessel.getId();
        assertThat(
          fishingHours.get(gearCode(vessel)).contain(event.getStartDateTime())
        )
          .as("%s setting within its hours at %s", vesselId, event)
          .isTrue();
        // Only the trip's first set is at the planned cell.
        final PlannedTrip plannedTrip = plannedTrips.remove(vessel);
        if (plannedTrip != null) {
          assertThat(modelGrid.toCell(event.getAction().getStartCoordinate()))
            .as("first cell fished by %s", vesselId)
            .isEqualTo(plannedTrip.cell());
          // The planner's timing is approximate and nothing guards the edge
          // of the hours: a vessel planned to arrive a few seconds before
          // they close arrives after, waits at sea for them to reopen and
          // sets then. That outcome is accepted as valid behaviour.
          if (
            !fishingHours
              .get(gearCode(vessel))
              .closeWithin(
                plannedTrip.arrivalDateTime(),
                TRAVEL_ROUNDING_TOLERANCE
              )
          ) {
            assertThat(event.getStartDateTime())
              .as("first set of %s", vesselId)
              .isBetween(
                plannedTrip.arrivalDateTime(),
                plannedTrip.arrivalDateTime().plus(TRAVEL_ROUNDING_TOLERANCE)
              );
          }
        }
        sets.add(event);
      })
    );

    simulation
      .getTemporalSchedule()
      .stepFor(
        simulation,
        Duration.between(
          startDateTime,
          firstWindowEnds
            .values()
            .stream()
            .max(LocalDateTime::compareTo)
            .orElseThrow()
            .plus(TRAVEL_ROUNDING_TOLERANCE)
        )
      );

    assertThat(departures).allSatisfy(departure ->
      assertThat(
        seasons
          .get(gearCode(departure.getVessel()))
          .allowsDepartureOn(departure.getStartDateTime().toLocalDate())
      )
        .as("departure in season of %s", departure)
        .isTrue()
    );
    assertThat(
      departures
        .stream()
        .filter(departure ->
          departure
            .getStartDateTime()
            .isBefore(firstWindowEnds.get(gearCode(departure.getVessel())))
        )
        .map(departure -> gearCode(departure.getVessel()))
        .collect(toSet())
    ).containsExactlyInAnyOrderElementsOf(registeredGearCodes());
    assertThat(sets).isNotEmpty();
    // Some vessels wait in port so as to arrive as their hours open.
    assertThat(plannedArrivals).anySatisfy(arrival -> {
      final FishingHours hours = fishingHours.get(arrival.getKey());
      assertThat(hours.aroundTheClock()).isFalse();
      assertThat(arrival.getValue().toLocalTime()).isEqualTo(hours.start());
    });
  }

  @Test
  void vesselsStopLeavingPortNoLaterThanADayAfterTheirSeasonCloses() {
    final Map<String, Season> seasons = seasonsByGear();
    // The one gear whose season closes, from a few days before it closes
    // until a trip leaving on the last day it may leave has ended.
    final Map.Entry<String, Season> closingSeason = seasons
      .entrySet()
      .stream()
      .filter(entry -> !entry.getValue().coversTheWholeYear())
      .collect(onlyElement());
    final String gearCode = closingSeason.getKey();
    final LocalDate close = closingSeason
      .getValue()
      .end()
      .atYear(START_DATE.getYear());
    restartSimulation(
      new LocalAnchovyBayScenario()
        .get()
        .withStartingDateTime(close.minusDays(3).atStartOfDay())
    );
    final List<FishingTripStartEvent> departures = recordedEvents(
      FishingTripStartEvent.class
    );

    final Duration tripLimit = table("fleet_characteristics.csv")
      .stream()
      .filter(row -> row.getString("gear_code").equals(gearCode))
      .map(row -> durationFromHoursColumn(row, "trip_limit_in_hours"))
      .collect(onlyElement());

    simulation
      .getTemporalSchedule()
      .stepUntil(
        simulation,
        close
          .plusDays(2)
          .atStartOfDay()
          .plus(tripLimit)
          .plus(TRAVEL_TIME_TOLERANCE)
      );

    assertThat(departures).allSatisfy(departure ->
      assertThat(
        seasons
          .get(gearCode(departure.getVessel()))
          .allowsDepartureOn(departure.getStartDateTime().toLocalDate())
      )
        .as("departure in season of %s", departure)
        .isTrue()
    );
    assertThat(departures).anySatisfy(departure ->
      assertThat(gearCode(departure.getVessel())).isEqualTo(gearCode)
    );
    assertThat(
      vessels()
        .stream()
        .filter(vessel -> gearCode(vessel).equals(gearCode))
    ).allSatisfy(vessel ->
      assertThat(vessel.isDockedAt(vessel.getHomePort().orElseThrow()))
        .as("%s in port after its season", vessel.getId())
        .isTrue()
    );
  }

  @Test
  void aVesselWithNoPossiblePlanWaitsADayInPortAndPlansAgain() {
    final Scenario scenario = new LocalAnchovyBayScenario()
      .get()
      .withComponent("factoryInventory", factoryInventory);
    // With no time for a trip, no cell is eligible.
    final Scenario withoutTripTime = scenario.with(
      addressOf(scenario, LocalAnchovyBayScenarioTest::isTripLimit),
      constant(hours(0))
    );
    final var tripPlannerAddress = addressOf(
      withoutTripTime,
      BasicTripPlannerFactory.class::isInstance
    );
    final var recordingTripPlanner = new RecordingTripPlannerFactory(
      factoryAt(withoutTripTime, tripPlannerAddress)
    );
    restartSimulation(
      withoutTripTime.with(tripPlannerAddress, recordingTripPlanner)
    );
    final List<FishingTripStartEvent> departures = new ArrayList<>();
    simulation
      .getEventManager()
      .addListener(
        new SimpleListener<>(FishingTripStartEvent.class, departures::add)
      );
    final Map<String, Season> seasons = seasonsByGear();
    final LocalDateTime startDateTime = simulation.getTemporalSchedule().now();

    simulation.getTemporalSchedule().stepFor(simulation, Duration.ofDays(4));

    final var scope = SimulationScope.of(simulation);
    final var inSeasonVessels = vessels()
      .stream()
      .filter(vessel ->
        seasons.get(gearCode(vessel)).contains(startDateTime.toLocalDate())
      )
      .toList();
    assertThat(departures).isEmpty();
    assertThat(inSeasonVessels)
      .isNotEmpty()
      .allSatisfy(vessel -> {
        final RecordingTripPlanner planner = resolve(
          recordingTripPlanner,
          AgentScope.of(scope, vessel)
        ).get();
        final List<LocalDateTime> planningDateTimes =
          planner.getPlanningDateTimes();
        assertThat(planningDateTimes)
          .as("planning of %s", vessel.getId())
          .hasSizeGreaterThanOrEqualTo(2);
        for (int i = 1; i < planningDateTimes.size(); i++) {
          assertThat(
            Duration.between(
              planningDateTimes.get(i - 1),
              planningDateTimes.get(i)
            )
          )
            .as("time between plans of %s", vessel.getId())
            .isEqualTo(Duration.ofDays(1));
        }
        assertThat(planner.getPlan()).isEmpty();
        assertThat(
          vessel.isDockedAt(vessel.getHomePort().orElseThrow())
        ).isTrue();
      });
  }

  @Test
  void cellValuesDeductTheWaitForTheFishingHoursAtSeaButNotAtDeparture() {
    final Map<String, FishingHours> fishingHours = fishingHoursByGear();
    final Map<String, Double> costPerHourAtSeaInCostCurrency = table(
      "fleet_costs.csv"
    )
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> roundedToTheCent(row.getNumber("cost_per_hour_at_sea"))
        )
      );
    final var departurePicker = departurePicker();
    final var atSeaPicker = factoryInventory
      .factoriesOfClass(EpsilonGreedyPickerFactory.class)
      .filter(picker -> picker != departurePicker)
      .collect(onlyElement());
    final Object departureExploiterValues = exploiterOf(
      departurePicker
    ).getOptionValues();
    final Object atSeaExploiterValues = exploiterOf(
      atSeaPicker
    ).getOptionValues();
    final var departureValuesFactory = (NetOptionValuesFactory<
      ?,
      ?
    >) departureExploiterValues;
    final var atSeaValuesFactory = (NetOptionValuesFactory<
      ?,
      ?
    >) atSeaExploiterValues;
    assertThat(atSeaValuesFactory.getOptionValues()).isSameAs(
      departureValuesFactory.getOptionValues()
    );
    final var travelTimeToCellFactory = factoryInventory.onlyFactory(
      TravelTimeToCellFactory.class
    );
    final var travelTimeHomeFactory = factoryInventory.onlyFactory(
      TravelTimeHomeFromCellFactory.class
    );
    runThroughFirstLandings();
    // When a fleet's hours close, its vessels would wait for them at every
    // cell they could reach before the hours open again.
    final LocalDateTime now = simulation.getTemporalSchedule().now();
    simulation
      .getTemporalSchedule()
      .stepFor(
        simulation,
        Duration.between(
          now,
          nextOccurrenceAtOrAfter(
            now,
            gearWithLongestClosure(fishingHours).getValue().end()
          )
        )
      );
    final LocalDateTime valuationDateTime = simulation
      .getTemporalSchedule()
      .now();

    final var scope = SimulationScope.of(simulation);
    final List<Duration> waits = new ArrayList<>();
    for (final Vessel vessel : vessels()) {
      final var vesselScope = AgentScope.of(scope, vessel);
      final Map<Cell, Double> catchValues = optionValues(
        departureValuesFactory.getOptionValues(),
        vesselScope
      );
      final Map<Cell, Double> departureValues = optionValues(
        departureValuesFactory,
        vesselScope
      );
      final Map<Cell, Double> atSeaValues = optionValues(
        atSeaValuesFactory,
        vesselScope
      );
      final var travelTimeToCell = cellDurations(
        travelTimeToCellFactory,
        vesselScope
      );
      final var travelTimeHome = cellDurations(
        travelTimeHomeFactory,
        vesselScope
      );
      final String gearCode = gearCode(vessel);
      final double hourlyCostInCostCurrency =
        costPerHourAtSeaInCostCurrency.get(gearCode);
      catchValues.forEach((cell, catchValue) -> {
        final Duration travelTime = travelTimeToCell.apply(vessel, cell);
        final Duration wait = fishingHours
          .get(gearCode)
          .durationUntilOpenAt(valuationDateTime.plus(travelTime));
        final Duration travelOutAndHome = travelTime.plus(
          travelTimeHome.apply(vessel, cell)
        );
        // Each cost is rounded to the cent, and the doubles may stray just
        // past half a cent.
        assertThat(departureValues.get(cell))
          .as("departure value of %s for %s", cell, vessel.getId())
          .isCloseTo(
            catchValue - inHours(travelOutAndHome) * hourlyCostInCostCurrency,
            CENT_ROUNDING_TOLERANCE
          );
        assertThat(atSeaValues.get(cell))
          .as("at-sea value of %s for %s", cell, vessel.getId())
          .isCloseTo(
            catchValue -
              inHours(travelOutAndHome.plus(wait)) * hourlyCostInCostCurrency,
            CENT_ROUNDING_TOLERANCE
          );
        waits.add(wait);
      });
    }
    assertThat(waits).anySatisfy(wait -> assertThat(wait).isPositive());
  }

  @Test
  void departureAcceptsCellsWhoseTripFitsTheLimitHoweverLongTheWaitInPort() {
    final Map<String, FishingHours> fishingHours = fishingHoursByGear();
    // At the close of a fleet's hours, a trip that fits a limit as long as the
    // closure no longer fits once the wait for the hours is added.
    final var closedFleet = gearWithLongestClosure(fishingHours);
    final String closedGearCode = closedFleet.getKey();
    final Duration tripLimit = closedFleet.getValue().closure();
    final Scenario scenario = new LocalAnchovyBayScenario()
      .get()
      .withComponent("factoryInventory", factoryInventory);
    restartSimulation(
      scenario.with(
        addressOf(scenario, LocalAnchovyBayScenarioTest::isTripLimit),
        constant(duration(tripLimit.toString()))
      )
    );
    final Map<String, Duration> setDurations = table(
      "fleet_characteristics.csv"
    )
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row -> durationFromHoursColumn(row, "set_duration_in_hours")
        )
      );
    final var eligibilityFactory = (AllOfFactory<?, ?>) exploiterOf(
      departurePicker()
    ).getOptionEligibilityCriterion();
    final var fishabilityFactory = eligibilityFactory
      .getPredicates()
      .getFirst();
    final var travelTimeToCellFactory = factoryInventory.onlyFactory(
      TravelTimeToCellFactory.class
    );
    final var travelTimeHomeFactory = factoryInventory.onlyFactory(
      TravelTimeHomeFromCellFactory.class
    );
    final LocalDateTime startDateTime = simulation.getTemporalSchedule().now();
    final LocalDateTime planningDateTime = nextOccurrenceAtOrAfter(
      startDateTime,
      closedFleet.getValue().end()
    );
    simulation
      .getTemporalSchedule()
      .stepFor(simulation, Duration.between(startDateTime, planningDateTime));

    final var scope = SimulationScope.of(simulation);
    final ModelGrid modelGrid = simulation.getComponent(ModelGrid.class);
    final List<Duration> eligibleTripDurationsWithTheWait = new ArrayList<>();
    final var closedFleetVessels = vessels()
      .stream()
      .filter(vessel -> gearCode(vessel).equals(closedGearCode))
      .toList();
    assertThat(closedFleetVessels).isNotEmpty();
    for (final Vessel vessel : closedFleetVessels) {
      assertThat(vessel.isDockedAt(vessel.getHomePort().orElseThrow()))
        .as("%s in port", vessel.getId())
        .isTrue();
      final var vesselScope = AgentScope.of(scope, vessel);
      final var cellIsEligible = cellPredicate(eligibilityFactory, vesselScope);
      final var cellIsFishable = cellPredicate(fishabilityFactory, vesselScope);
      final var travelTimeToCell = cellDurations(
        travelTimeToCellFactory,
        vesselScope
      );
      final var travelTimeHome = cellDurations(
        travelTimeHomeFactory,
        vesselScope
      );
      final String gearCode = gearCode(vessel);
      modelGrid
        .getAllCells()
        .filter(cell -> cellIsFishable.apply(vessel, cell))
        .forEach(cell -> {
          final Duration travelTime = travelTimeToCell.apply(vessel, cell);
          final Duration trip = travelTime
            .plus(setDurations.get(gearCode))
            .plus(travelTimeHome.apply(vessel, cell));
          assertThat(cellIsEligible.apply(vessel, cell))
            .as("%s eligible for %s", cell, vessel.getId())
            .isEqualTo(trip.compareTo(tripLimit) <= 0);
          if (trip.compareTo(tripLimit) <= 0) {
            eligibleTripDurationsWithTheWait.add(
              trip.plus(
                fishingHours
                  .get(gearCode)
                  .durationUntilOpenAt(planningDateTime.plus(travelTime))
              )
            );
          }
        });
    }
    assertThat(eligibleTripDurationsWithTheWait).anySatisfy(trip ->
      assertThat(trip).isGreaterThan(tripLimit)
    );
  }

  @Test
  void aVesselWhoseSegmentClosesDuringItsWaitInPortPlansAgainADayAfterItsPlannedDeparture() {
    final Scenario scenario = new LocalAnchovyBayScenario()
      .get()
      .withComponent("factoryInventory", factoryInventory);
    final var tripPlannerAddress = addressOf(
      scenario,
      BasicTripPlannerFactory.class::isInstance
    );
    final var recordingTripPlanner = new RecordingTripPlannerFactory(
      factoryAt(scenario, tripPlannerAddress)
    );
    restartSimulation(scenario.with(tripPlannerAddress, recordingTripPlanner));
    final List<FishingActionEvent> sets = recordedEvents(
      FishingActionEvent.class
    );
    final List<FishingTripStartEvent> departures = recordedEvents(
      FishingTripStartEvent.class
    );
    final var scope = SimulationScope.of(simulation);
    final Function<Vessel, RecordingTripPlanner> plannerOf = vessel ->
      resolve(recordingTripPlanner, AgentScope.of(scope, vessel)).get();
    // Record catches during a planned port wait, regardless of whether the
    // wait crosses the scheduled midnight quota step.
    final RegisteredQuota registeredQuota = registerQuotaClosingSegment(
      (vessel, closureDateTime) ->
        vessel.isDockedAt(vessel.getHomePort().orElseThrow()) &&
        plannerOf
          .apply(vessel)
          .getPlan()
          .filter(plan -> plan.getDepartureDateTime().isAfter(closureDateTime))
          .isPresent(),
      sets,
      Function.identity(),
      simulation.getTemporalSchedule().now().plusDays(10)
    );
    final Vessel vessel = registeredQuota.vessel();
    final RecordingTripPlanner planner = plannerOf.apply(vessel);
    final LocalDateTime plannedDeparture = planner
      .getPlan()
      .orElseThrow()
      .getDepartureDateTime();
    final int earlierPlanningCount = planner.getPlanningDateTimes().size();
    final LocalDateTime registrationDateTime = simulation
      .getTemporalSchedule()
      .now();

    // The quota lasts a year, so the closure covers every candidate's
    // expected set.
    simulation.getComponent(TotalAllowableCatchQuotas.class).step(simulation);
    assertQuotaClosure(registeredQuota);
    simulation
      .getTemporalSchedule()
      .stepUntil(simulation, plannedDeparture.plusDays(1).plusMinutes(1));

    assertThat(
      departures
        .stream()
        .filter(
          departure ->
            departure.getVessel() == vessel &&
            departure.getStartDateTime().isAfter(registrationDateTime)
        )
    ).isEmpty();
    final List<LocalDateTime> planningDateTimes =
      planner.getPlanningDateTimes();
    assertThat(
      planningDateTimes.subList(earlierPlanningCount, planningDateTimes.size())
    ).containsExactly(plannedDeparture.plusDays(1));
    assertThat(planner.getPlan()).isEmpty();
    assertThat(vessel.isDockedAt(vessel.getHomePort().orElseThrow())).isTrue();
  }

  @Test
  void aVesselWhoseSegmentClosesBeforeItsFirstSetHeadsHomeWithoutSetting() {
    assertHeadsHomeWithoutSettingOnceItsSegmentClosesAtSea(false);
  }

  @Test
  void aVesselWhoseSegmentClosesBeforeItsNextSetHeadsHomeWithoutSetting() {
    assertHeadsHomeWithoutSettingOnceItsSegmentClosesAtSea(true);
  }

  // Closes the segment of a vessel at sea, bound for a cell where it cannot
  // start a set before the next quota step, and that has or has not fished
  // this trip as asked.
  private void assertHeadsHomeWithoutSettingOnceItsSegmentClosesAtSea(
    final boolean hasFishedThisTrip
  ) {
    final List<FishingActionEvent> sets = recordedEvents(
      FishingActionEvent.class
    );
    final List<FishingTripEndEvent> tripEnds = recordedEvents(
      FishingTripEndEvent.class
    );
    final Map<String, FishingHours> fishingHours = fishingHoursByGear();
    final var travelTimeFactory = factoryInventory.onlyFactory(
      TravelTimeToCellFactory.class
    );
    final var scope = SimulationScope.of(simulation);
    final BiPredicate<Vessel, Trip> fishedThisTrip = (vessel, trip) ->
      sets
        .stream()
        .anyMatch(
          set ->
            set.getVessel() == vessel &&
            !set.getStartDateTime().isBefore(trip.getStartDateTime())
        );
    final BiFunction<Vessel, Cell, LocalDateTime> expectedSetStart = (
      vessel,
      cell
    ) -> {
      final Duration travelTime = cellDurations(
        travelTimeFactory,
        AgentScope.of(scope, vessel)
      ).apply(vessel, cell);
      final LocalDateTime arrival = simulation
        .getTemporalSchedule()
        .now()
        .plus(travelTime);
      return arrival.plus(
        fishingHours.get(gearCode(vessel)).durationUntilOpenAt(arrival)
      );
    };
    final RegisteredQuota registeredQuota =
      registerQuotaClosingSegmentAtNextQuotaStep((vessel, nextQuotaStep) -> {
        final Trip trip = vessel.getCurrentTrip();
        return (
          trip != null &&
          trip.getDestination() instanceof final Cell destinationCell &&
          fishedThisTrip.test(vessel, trip) == hasFishedThisTrip &&
          expectedSetStart
            .apply(vessel, destinationCell)
            .isAfter(nextQuotaStep.plus(TRAVEL_TIME_TOLERANCE))
        );
      }, sets);
    final Vessel vessel = registeredQuota.vessel();
    final Trip trip = vessel.getCurrentTrip();
    final List<Destination> destinationsSoFar = List.copyOf(
      trip.getDestinations()
    );
    final LocalDateTime registrationDateTime = simulation
      .getTemporalSchedule()
      .now();

    assertClosedFromTheNextQuotaStep(registeredQuota);
    // A trip lasts at most a week.
    simulation
      .getTemporalSchedule()
      .stepUntil(simulation, registrationDateTime.plusDays(8));

    assertThat(
      sets
        .stream()
        .filter(
          set ->
            set.getVessel() == vessel &&
            !set.getStartDateTime().isBefore(registrationDateTime)
        )
    ).isEmpty();
    final FishingTripEndEvent tripEnd = tripEnds
      .stream()
      .filter(
        end ->
          end.getVessel() == vessel &&
          end.getEndDateTime().isAfter(registrationDateTime)
      )
      .findFirst()
      .orElseThrow();
    assertThat(tripEnd.getDestinations()).containsExactlyElementsOf(
      Stream.concat(
        destinationsSoFar.stream(),
        Stream.of(trip.getOrigin())
      ).toList()
    );
    assertThat(vessel.isDockedAt(trip.getOrigin())).isTrue();
  }

  private record RegisteredQuota(
    Vessel vessel,
    FleetSegment fleetSegment,
    LocalDateTime closureDateTime,
    LocalDateTime quotaEnd
  ) {}

  private RegisteredQuota registerQuotaClosingSegmentAtNextQuotaStep(
    final BiPredicate<Vessel, LocalDateTime> vesselCriterion,
    final List<FishingActionEvent> sets
  ) {
    return registerQuotaClosingSegment(
      vesselCriterion,
      sets,
      now -> now.truncatedTo(DAYS).plusDays(1),
      simulation.getTemporalSchedule().now().plusDays(10)
    );
  }

  // Search for a vessel whose segment has catch awaiting quota registration.
  // A quota of half that catch closes the segment when the catch is recorded.
  private RegisteredQuota registerQuotaClosingSegment(
    final BiPredicate<Vessel, LocalDateTime> vesselCriterion,
    final List<FishingActionEvent> sets,
    final Function<LocalDateTime, LocalDateTime> closureDateTimeFromSearchTime,
    final LocalDateTime searchDeadline
  ) {
    final var schedule = simulation.getTemporalSchedule();
    assertThat(schedule.now())
      .as("search for a vessel meeting the criterion")
      .isBefore(searchDeadline);
    schedule.stepFor(simulation, Duration.ofHours(1));
    final LocalDateTime now = schedule.now();
    final LocalDateTime lastQuotaStep = now.truncatedTo(DAYS);
    final LocalDateTime closureDateTime = closureDateTimeFromSearchTime.apply(
      now
    );
    final FleetSegmentMapper fleetSegmentMapper = simulation.getComponent(
      FleetSegmentMapper.class
    );
    // The quota component steps daily from the start, at midnight. A step
    // dated now runs in the next call: search again then.
    final Optional<Map.Entry<Vessel, Map.Entry<Species, Double>>> found = now
      .toLocalTime()
      .equals(LocalTime.MIDNIGHT)
      ? Optional.empty()
      : vessels()
          .stream()
          .sorted(Comparator.comparing(Vessel::getId))
          .filter(vessel -> vesselCriterion.test(vessel, closureDateTime))
          .flatMap(vessel ->
            largestSpeciesCatchInKgSince(
              lastQuotaStep,
              fleetSegmentMapper.apply(vessel, null),
              sets
            )
              .map(largestSpeciesCatchInKg ->
                Map.entry(vessel, largestSpeciesCatchInKg)
              )
              .stream()
          )
          .findFirst();
    return found
      .map(vesselAndLargestSpeciesCatchInKg -> {
        final FleetSegment fleetSegment = fleetSegmentMapper.apply(
          vesselAndLargestSpeciesCatchInKg.getKey(),
          null
        );
        final LocalDateTime quotaEnd = now.plusYears(1);
        simulation
          .getComponent(TotalAllowableCatchQuotas.class)
          .setQuota(
            Interval.of(now.toInstant(UTC), quotaEnd.toInstant(UTC)),
            fleetSegment,
            vesselAndLargestSpeciesCatchInKg.getValue().getKey(),
            vesselAndLargestSpeciesCatchInKg.getValue().getValue() / 2
          );
        return new RegisteredQuota(
          vesselAndLargestSpeciesCatchInKg.getKey(),
          fleetSegment,
          closureDateTime,
          quotaEnd
        );
      })
      .orElseGet(() ->
        registerQuotaClosingSegment(
          vesselCriterion,
          sets,
          closureDateTimeFromSearchTime,
          searchDeadline
        )
      );
  }

  // The fleet segment's largest catch of one species in the sets that ended
  // after the given date-time.
  private Optional<Map.Entry<Species, Double>> largestSpeciesCatchInKgSince(
    final LocalDateTime dateTime,
    final FleetSegment fleetSegment,
    final List<FishingActionEvent> sets
  ) {
    final FleetSegmentMapper fleetSegmentMapper = simulation.getComponent(
      FleetSegmentMapper.class
    );
    final Map<Species, Double> catchesInKg = new HashMap<>();
    sets
      .stream()
      .filter(set -> set.getEndDateTime().isAfter(dateTime))
      .filter(set ->
        fleetSegmentMapper.apply(set.getVessel(), null).equals(fleetSegment)
      )
      .forEach(set ->
        set
          .getOutcome()
          .getGrossCatch()
          .forEachBiomassValue((species, kg) ->
            catchesInKg.merge(species, kg, Double::sum)
          )
      );
    return catchesInKg
      .entrySet()
      .stream()
      .filter(entry -> entry.getValue() > 0)
      .max(Map.Entry.comparingByValue());
  }

  // The closure starts at the quota step that first records enough catch to
  // exhaust the quota.
  private void assertClosedFromTheNextQuotaStep(
    final RegisteredQuota registeredQuota
  ) {
    simulation
      .getTemporalSchedule()
      .stepUntil(simulation, registeredQuota.closureDateTime().plusMinutes(1));
    assertQuotaClosure(registeredQuota);
  }

  private void assertQuotaClosure(final RegisteredQuota registeredQuota) {
    assertThat(
      simulation
        .getComponent(TotalAllowableCatchQuotas.class)
        .getEffectiveClosureIntervals(registeredQuota.fleetSegment())
    ).containsExactly(
      Interval.of(
        registeredQuota.closureDateTime().toInstant(UTC),
        registeredQuota.quotaEnd().toInstant(UTC)
      )
    );
  }

  private <E> List<E> recordedEvents(final Class<E> eventClass) {
    final List<E> events = new ArrayList<>();
    simulation
      .getEventManager()
      .addListener(new SimpleListener<>(eventClass, events::add));
    return events;
  }

  private void restartSimulation(final Scenario scenario) {
    simulation.finish();
    simulation = scenario.startNewSimulation(1);
  }

  private Object departurePicker() {
    return factoryInventory
      .onlyFactory(BasicTripPlannerFactory.class)
      .getInitialDestinationPicker();
  }

  private static boolean isTripLimit(final Object node) {
    return (
      node instanceof final MapLookupFactory<?, ?, ?, ?> lookup &&
      lookup.getMap() instanceof final MapFromTableFactory<?, ?, ?> map &&
      map.getValueBuilder() instanceof final DurationFromRowFactory<?> column &&
      column.getColumnName().equals("trip_limit_in_hours")
    );
  }

  // The caller names the type the factory builds for a vessel.
  @SuppressWarnings("unchecked")
  private static <T> T resolvedFor(
    final Object factory,
    final AgentScope<Vessel> scope
  ) {
    return (T) resolve(
      (Factory<? super AgentScope<Vessel>, ?>) factory,
      scope
    ).get();
  }

  private static Reporter<Vessel, Cell, Boolean> cellPredicate(
    final Object factory,
    final AgentScope<Vessel> scope
  ) {
    return resolvedFor(factory, scope);
  }

  private static Reporter<Vessel, Cell, Duration> cellDurations(
    final Object factory,
    final AgentScope<Vessel> scope
  ) {
    return resolvedFor(factory, scope);
  }

  private static Map<Cell, Double> optionValues(
    final Object factory,
    final AgentScope<Vessel> scope
  ) {
    final Map<Cell, Double> values = new HashMap<>();
    final OptionValues<Cell> optionValues = resolvedFor(factory, scope);
    optionValues.forEachEntry(values::put);
    return values;
  }

  private static GreedyPickerFactory<?, ?> exploiterOf(final Object picker) {
    final Object exploiter = (
      (EpsilonGreedyPickerFactory<?, ?>) picker
    ).getExploiter();
    return (GreedyPickerFactory<?, ?>) exploiter;
  }

  private record PlannedTrip(Cell cell, LocalDateTime arrivalDateTime) {}

  private record FishingHours(LocalTime start, LocalTime end) {
    boolean aroundTheClock() {
      return start.equals(end);
    }

    Duration closure() {
      final Duration sameDay = Duration.between(end, start);
      return sameDay.isNegative() ? sameDay.plusDays(1) : sameDay;
    }

    private boolean spansMidnight() {
      return end.isBefore(start);
    }

    boolean contain(final LocalDateTime dateTime) {
      final LocalTime time = dateTime.toLocalTime();
      final boolean afterOpening = !time.isBefore(start);
      final boolean beforeClose = time.isBefore(end);
      return (
        aroundTheClock() ||
        (spansMidnight()
          ? afterOpening || beforeClose
          : afterOpening && beforeClose)
      );
    }

    // Whether the hours close within the duration after the date-time.
    boolean closeWithin(final LocalDateTime dateTime, final Duration duration) {
      return (
        !aroundTheClock() &&
        !nextOccurrenceAtOrAfter(dateTime, end).isAfter(dateTime.plus(duration))
      );
    }

    Duration durationUntilOpenAt(final LocalDateTime dateTime) {
      return contain(dateTime)
        ? Duration.ZERO
        : Duration.between(dateTime, nextOccurrenceAtOrAfter(dateTime, start));
    }

    LocalDateTime endOfFirstWindowOpeningAtOrAfter(
      final LocalDateTime dateTime
    ) {
      return aroundTheClock()
        ? dateTime.plusDays(1)
        : nextOccurrenceAtOrAfter(
            nextOccurrenceAtOrAfter(dateTime, start),
            end
          );
    }
  }

  private record Season(MonthDay start, MonthDay end) {
    LocalDateTime nextOpeningAtOrAfter(final LocalDate date) {
      return openingsAround(date)
        .filter(opening -> !date.isAfter(closeOf(opening)))
        .findFirst()
        .map(opening -> (opening.isAfter(date) ? opening : date).atStartOfDay())
        .orElseThrow();
    }

    boolean contains(final LocalDate date) {
      return nextOpeningAtOrAfter(date).toLocalDate().equals(date);
    }

    // Whether the season opens the day after it closes.
    boolean coversTheWholeYear() {
      return MonthDay.from(end.atYear(2001).plusDays(1)).equals(start);
    }

    // A vessel decides only in season but may leave within the day after.
    boolean allowsDepartureOn(final LocalDate date) {
      return openingsAround(date).anyMatch(
        opening ->
          !date.isBefore(opening) && !date.isAfter(closeOf(opening).plusDays(1))
      );
    }

    private Stream<LocalDate> openingsAround(final LocalDate date) {
      return IntStream.rangeClosed(
        date.getYear() - 1,
        date.getYear() + 1
      ).mapToObj(start::atYear);
    }

    private LocalDate closeOf(final LocalDate opening) {
      final LocalDate sameYearClose = end.atYear(opening.getYear());
      return sameYearClose.isBefore(opening)
        ? sameYearClose.plusYears(1)
        : sameYearClose;
    }
  }

  private static Map<String, FishingHours> fishingHoursByGear() {
    return table("fleet_characteristics.csv")
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row ->
            new FishingHours(
              row.getTime("fishing_start_time"),
              row.getTime("fishing_end_time")
            )
        )
      );
  }

  private static Map.Entry<String, FishingHours> gearWithLongestClosure(
    final Map<String, FishingHours> fishingHours
  ) {
    return fishingHours
      .entrySet()
      .stream()
      .filter(entry -> !entry.getValue().aroundTheClock())
      .max(
        Map.Entry.comparingByValue(Comparator.comparing(FishingHours::closure))
      )
      .orElseThrow();
  }

  private static LocalDateTime nextOccurrenceAtOrAfter(
    final LocalDateTime dateTime,
    final LocalTime time
  ) {
    final LocalDateTime sameDay = dateTime.toLocalDate().atTime(time);
    return sameDay.isBefore(dateTime) ? sameDay.plusDays(1) : sameDay;
  }

  private static LocalDateTime max(
    final LocalDateTime first,
    final LocalDateTime second
  ) {
    return first.isAfter(second) ? first : second;
  }

  // Wraps each vessel's trip planner and records when it plans.
  // Public, so that the scenario walk can read its factory property.
  public static final class RecordingTripPlannerFactory
    extends AgentLevelFactory<Vessel, RecordingTripPlanner>
  {

    private final Factory<
      ? super AgentScope<Vessel>,
      ? extends TripPlanner<?>
    > tripPlanner;

    public Factory<
      ? super AgentScope<Vessel>,
      ? extends TripPlanner<?>
    > getTripPlanner() {
      return tripPlanner;
    }

    private RecordingTripPlannerFactory(
      final Factory<
        ? super AgentScope<Vessel>,
        ? extends TripPlanner<?>
      > tripPlanner
    ) {
      this.tripPlanner = tripPlanner;
    }

    @Override
    protected RecordingTripPlanner newInstance(final AgentScope<Vessel> scope) {
      return new RecordingTripPlanner(
        resolve(tripPlanner, scope).get(),
        toSupplier(contextualised(scope, now()))
      );
    }
  }

  private static final class RecordingTripPlanner
    implements TripPlanner<TripPlan<?>>
  {

    private final TripPlanner<?> tripPlanner;
    private final Supplier<LocalDateTime> now;
    private final List<LocalDateTime> planningDateTimes = new ArrayList<>();

    private RecordingTripPlanner(
      final TripPlanner<?> tripPlanner,
      final Supplier<LocalDateTime> now
    ) {
      this.tripPlanner = tripPlanner;
      this.now = now;
    }

    @Override
    public void planTrip() {
      planningDateTimes.add(now.get());
      tripPlanner.planTrip();
    }

    @Override
    public Optional<TripPlan<?>> getPlan() {
      return tripPlanner.getPlan().map(plan -> plan);
    }

    List<LocalDateTime> getPlanningDateTimes() {
      return planningDateTimes;
    }
  }

  @Test
  void biomassChangesMonthByMonth() {
    final List<Map<Species, Double>> monthlyBiomass = new ArrayList<>();
    for (int month = 0; month < 3; month++) {
      simulation.getTemporalSchedule().stepFor(simulation, Period.ofMonths(1));
      monthlyBiomass.add(biomassBySpecies());
    }

    assertThat(monthlyBiomass).allSatisfy(biomass ->
      assertThat(
        biomass.values().stream().mapToDouble(Double::doubleValue).sum()
      ).isPositive()
    );
    for (int month = 1; month < monthlyBiomass.size(); month++) {
      assertThat(monthlyBiomass.get(month))
        .as("biomass in month %d", month)
        .isNotEqualTo(monthlyBiomass.get(month - 1));
    }
  }

  @Test
  void marketsHoldThePipelinePrices() {
    simulation.getTemporalSchedule().stepFor(simulation, Duration.ofSeconds(1));

    final List<Tuple> marketPrices = new ArrayList<>();
    simulation
      .getComponent(MarketGrid.class)
      .stream()
      .map(BiomassMarket.class::cast)
      .forEach(market ->
        market.forEachPrice((category, species, price) ->
          marketPrices.add(
            tuple(
              market.getCode(),
              species.getCode(),
              category.getCode(),
              price.valueFor(Biomass.ofKg(1)).getAmount().doubleValue()
            )
          )
        )
      );

    assertThat(marketPrices).containsExactlyInAnyOrderElementsOf(
      Table.read()
        .csv(INPUT_PATH.resolve("prices.csv").toFile())
        .stream()
        .map(row ->
          tuple(
            row.getString("market_code"),
            row.getString("species_code"),
            row.getString("category_code"),
            row.getDouble("price")
          )
        )
        .toList()
    );
  }

  private Map<Species, Double> biomassBySpecies() {
    return simulation
      .getComponents(BiomassGrid.class)
      .stream()
      .collect(toMap(BiomassGrid::getSpecies, BiomassGrid::getSum));
  }

  private static Table table(final String fileName) {
    return Table.read().csv(INPUT_PATH.resolve(fileName).toFile());
  }

  private record PriceKey(
    String marketCode,
    String speciesCode,
    String categoryCode
  ) {}

  private static Map<
    PriceKey,
    NavigableMap<LocalDate, Double>
  > pricesFromFile() {
    final Map<PriceKey, NavigableMap<LocalDate, Double>> pricesInEurosPerKg =
      new HashMap<>();
    table("prices.csv").forEach(row -> {
      final var priceKey = new PriceKey(
        row.getString("market_code"),
        row.getString("species_code"),
        row.getString("category_code")
      );
      pricesInEurosPerKg
        .computeIfAbsent(priceKey, _ -> new TreeMap<>())
        .put(row.getDate("date"), row.getNumber("price"));
    });
    return pricesInEurosPerKg;
  }

  // Only fleets in season decide to leave port, so in the first days only
  // these fleets make trips.
  static Set<String> gearCodesInSeasonAtStart() {
    final Map<String, Season> seasons = seasonsByGear();
    return registeredGearCodes()
      .stream()
      .filter(gearCode -> seasons.get(gearCode).contains(START_DATE))
      .collect(toSet());
  }

  private static Map<String, Season> seasonsByGear() {
    return table("fleet_characteristics.csv")
      .stream()
      .collect(
        toMap(
          row -> row.getString("gear_code"),
          row ->
            new Season(
              MonthDay.parse(row.getString("season_start")),
              MonthDay.parse(row.getString("season_end"))
            )
        )
      );
  }

  private static Set<String> registeredGearCodes() {
    return table("fleet_register.csv").stringColumn(GEAR_ATTRIBUTE).asSet();
  }

  static Duration timeThroughFirstLandings() {
    return table("fleet_characteristics.csv")
      .stream()
      .map(row ->
        durationFromHoursColumn(row, "minimum_time_in_port_in_hours").plus(
          durationFromHoursColumn(row, "trip_limit_in_hours")
        )
      )
      .max(Duration::compareTo)
      .orElseThrow()
      .plusHours(1)
      .plus(TRAVEL_ROUNDING_TOLERANCE)
      .plusSeconds(1);
  }

  private void runThroughFirstLandings() {
    simulation
      .getTemporalSchedule()
      .stepFor(simulation, timeThroughFirstLandings());
  }

  private static Duration durationFromHoursColumn(
    final Row row,
    final String columnName
  ) {
    return Duration.ofSeconds(Math.round(row.getNumber(columnName) * 3600));
  }

  private Set<Vessel> vessels() {
    return simulation
      .getComponent(VesselSpecification.class)
      .getFleet()
      .getVessels();
  }

  private static String gearCode(final Vessel vessel) {
    return (String) vessel.getAttributes().get(GEAR_ATTRIBUTE);
  }

  private static Tuple catchKey(final String gearCode, final Species species) {
    return tuple(gearCode, species.getCode(), species.getLifeStage());
  }

  private static final class FactoryInventory
    extends SimulationLevelFactory<FactoryInventory>
    implements ScenarioCheck
  {

    private List<ReachedNode> reachedNodes;

    @Override
    public void check(final List<ReachedNode> nodes) {
      reachedNodes = List.copyOf(nodes);
    }

    @Override
    protected FactoryInventory newInstance(final SimulationScope<Void> scope) {
      return this;
    }

    <F> Stream<F> factoriesOfClass(final Class<F> factoryClass) {
      return reachedNodes
        .stream()
        .map(ReachedNode::getNode)
        .filter(factoryClass::isInstance)
        .map(factoryClass::cast);
    }

    <F> F onlyFactory(final Class<F> factoryClass) {
      final List<F> matches = factoriesOfClass(factoryClass).toList();
      assertThat(matches).hasSize(1);
      return matches.getFirst();
    }
  }
}

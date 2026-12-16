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

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static uk.ac.ox.poseidon.core.Scope.resolve;

import eu.project.surimi.poseidon.scenarios.anchovybay.LocalAnchovyBayScenario;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tech.tablesaw.api.Row;
import tech.tablesaw.api.Table;
import uk.ac.ox.poseidon.biology.biomass.BiomassGrid;
import uk.ac.ox.poseidon.biology.buckets.Bucket;
import uk.ac.ox.poseidon.biology.species.Species;
import uk.ac.ox.poseidon.core.AgentScope;
import uk.ac.ox.poseidon.core.ScenarioCheck;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.SimulationLevelFactory;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.core.events.SimpleListener;
import uk.ac.ox.poseidon.core.functions.MapEntryFactory;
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
import uk.ac.ox.poseidon.fishing.market.BiomassMarket;
import uk.ac.ox.poseidon.fishing.market.HomePortCatchValuationFactory;
import uk.ac.ox.poseidon.fishing.market.MarketGrid;
import uk.ac.ox.poseidon.fishing.market.Sale;
import uk.ac.ox.poseidon.fishing.tasks.fishing.FishingActionEvent;
import uk.ac.ox.poseidon.fishing.trips.FishingTripEndEvent;
import uk.ac.ox.poseidon.fishing.trips.FishingTripStartEvent;
import uk.ac.ox.poseidon.fishing.vessels.PortStayStartEvent;
import uk.ac.ox.poseidon.fishing.vessels.Vessel;
import uk.ac.ox.poseidon.fishing.vessels.VesselSpecification;
import uk.ac.ox.poseidon.fishing.vessels.holds.InfiniteBiomassHoldFactory;
import uk.ac.ox.poseidon.geography.Coordinate;
import uk.ac.ox.poseidon.geography.bathymetry.BathymetricGrid;
import uk.ac.ox.poseidon.geography.grids.ModelGrid;
import uk.ac.ox.poseidon.geography.grids.StaticNetCdfGridReader;
import uk.ac.ox.poseidon.geography.grids.extractors.GridReadingFactory;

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
    final var holdFactory = factoryInventory.onlyFactory(
      InfiniteBiomassHoldFactory.class
    );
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
          final var hold = resolve(
            holdFactory,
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
    ).containsExactlyInAnyOrderElementsOf(registeredGearCodes());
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
        assertThat(item.getPrice().valueForKgDouble(1.0)).isEqualTo(
          priceInEurosPerKg
        );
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
          ?,
          ?
        >) explorer.getCellEligibilityCriteria();
        assertThat(exploiter.getOptionEligibilityCriteria()).isSameAs(
          cellEligibility
        );
        final var cellIsFishable = (AllOfFactory<?, ?, ?>) cellEligibility
          .getPredicates()
          .getFirst();
        final var habitatAccess = (AnyOfFactory<?, ?, ?>) cellIsFishable
          .getPredicates()
          .getLast();
        assertThat(
          habitatAccess
            .getPredicates()
            .stream()
            .skip(1)
            .map(branch -> habitatAndGridLayer((AllOfFactory<?, ?, ?>) branch))
            .toList()
        ).containsExactlyInAnyOrderElementsOf(
          habitats
            .stream()
            .map(habitat -> tuple(habitat, habitat))
            .toList()
        );
      });
  }

  private static Tuple habitatAndGridLayer(final AllOfFactory<?, ?, ?> branch) {
    final var membership = (ConditionFactory<?, ?, ?, ?>) branch
      .getPredicates()
      .getFirst();
    final var containsFactory = (ContainsFactory<
      ?,
      ?,
      ?
    >) membership.getPredicate();
    final var constantFactory = (ConstantFactory<
      ?,
      ?
    >) containsFactory.getValue();
    final var habitat = (
      (ObjectFactory<?>) constantFactory.getObject()
    ).getValue();
    final var positiveShare = (ConditionFactory<?, ?, ?, ?>) branch
      .getPredicates()
      .getLast();
    final var reading = (GridReadingFactory<?>) positiveShare.getSubject();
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
        new SimpleListener<>(PortStayStartEvent.class, event ->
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
    ).containsExactlyInAnyOrderElementsOf(registeredGearCodes());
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
              price.valueForKgDouble(1.0)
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

  static Set<String> registeredGearCodes() {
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

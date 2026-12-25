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

package eu.project.surimi.poseidon.scenarios.anchovybay;

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static eu.project.surimi.poseidon.regulations.Factories.totalAllowableCatchQuotas;
import static eu.project.surimi.poseidon.server.fleet.Factories.fleetSegmentMapper;
import static eu.project.surimi.poseidon.vessels.Factories.euFleetRegister;
import static java.time.Period.ofDays;
import static java.util.Map.entry;
import static si.uom.NonSI.KNOT;
import static tech.units.indriya.unit.Units.KILOGRAM;
import static tech.units.indriya.unit.Units.LITRE;
import static uk.ac.ox.poseidon.biology.biomass.Factories.biomassGrids;
import static uk.ac.ox.poseidon.biology.biomass.Factories.fisheableBiomassGrids;
import static uk.ac.ox.poseidon.biology.species.Factories.speciesFromData;
import static uk.ac.ox.poseidon.biology.species.extractors.Factories.speciesProperty;
import static uk.ac.ox.poseidon.core.Factories.selectedBy;
import static uk.ac.ox.poseidon.core.aggregators.Factories.maxAggregator;
import static uk.ac.ox.poseidon.core.collectors.Factories.*;
import static uk.ac.ox.poseidon.core.functions.Factories.*;
import static uk.ac.ox.poseidon.core.predicates.Factories.*;
import static uk.ac.ox.poseidon.core.predicates.comparable.Factories.greaterThan;
import static uk.ac.ox.poseidon.core.predicates.logical.Factories.*;
import static uk.ac.ox.poseidon.core.predicates.temporal.Factories.dateTimeIsBefore;
import static uk.ac.ox.poseidon.core.providers.constant.Factories.constant;
import static uk.ac.ox.poseidon.core.providers.random.Factories.randomPoisson;
import static uk.ac.ox.poseidon.core.providers.temporal.Factories.*;
import static uk.ac.ox.poseidon.core.quantities.Factories.massOf;
import static uk.ac.ox.poseidon.core.quantities.Factories.volumeOf;
import static uk.ac.ox.poseidon.core.schedule.Factories.scheduledByDateTime;
import static uk.ac.ox.poseidon.core.schedule.Factories.scheduledRepeatingFromStart;
import static uk.ac.ox.poseidon.core.time.Factories.days;
import static uk.ac.ox.poseidon.core.time.Factories.hours;
import static uk.ac.ox.poseidon.core.time.Factories.period;
import static uk.ac.ox.poseidon.core.time.Factories.startOf;
import static uk.ac.ox.poseidon.core.time.windows.Factories.*;
import static uk.ac.ox.poseidon.core.utils.Factories.listOf;
import static uk.ac.ox.poseidon.core.utils.Factories.object;
import static uk.ac.ox.poseidon.core.utils.Utils.multiStringKey;
import static uk.ac.ox.poseidon.fishing.catches.Factories.catchCategory;
import static uk.ac.ox.poseidon.fishing.catches.Factories.uniformCatchCategoriser;
import static uk.ac.ox.poseidon.fishing.catches.disposition.Factories.proportionallyLimitingBiomassToHold;
import static uk.ac.ox.poseidon.fishing.catches.disposition.Factories.uniformDiscardMortality;
import static uk.ac.ox.poseidon.fishing.choices.Factories.*;
import static uk.ac.ox.poseidon.fishing.fields.Factories.vesselField;
import static uk.ac.ox.poseidon.fishing.fisheables.Factories.currentCellFisheable;
import static uk.ac.ox.poseidon.fishing.market.Factories.homePortCatchValuation;
import static uk.ac.ox.poseidon.fishing.market.Factories.marketGrid;
import static uk.ac.ox.poseidon.fishing.market.Factories.oneBiomassMarketPerPort;
import static uk.ac.ox.poseidon.fishing.money.Factories.moneyFromRow;
import static uk.ac.ox.poseidon.fishing.regulations.predicates.Factories.fishingAtCellIsPermitted;
import static uk.ac.ox.poseidon.fishing.social.Factories.*;
import static uk.ac.ox.poseidon.fishing.tasks.branches.Factories.doFallback;
import static uk.ac.ox.poseidon.fishing.tasks.branches.Factories.doSequence;
import static uk.ac.ox.poseidon.fishing.tasks.decorators.Factories.repeatUntilFailure;
import static uk.ac.ox.poseidon.fishing.tasks.destinations.Factories.chooseNextDestination;
import static uk.ac.ox.poseidon.fishing.tasks.destinations.Factories.planTrip;
import static uk.ac.ox.poseidon.fishing.tasks.fishing.Factories.fishing;
import static uk.ac.ox.poseidon.fishing.tasks.general.Factories.*;
import static uk.ac.ox.poseidon.fishing.tasks.landings.Factories.landCatches;
import static uk.ac.ox.poseidon.fishing.tasks.travel.Factories.*;
import static uk.ac.ox.poseidon.fishing.travel.Factories.timeCost;
import static uk.ac.ox.poseidon.fishing.travel.Factories.travelTimeHomeFromCell;
import static uk.ac.ox.poseidon.fishing.travel.Factories.travelTimeToCell;
import static uk.ac.ox.poseidon.fishing.trips.Factories.*;
import static uk.ac.ox.poseidon.fishing.vessels.Factories.*;
import static uk.ac.ox.poseidon.fishing.vessels.engines.Factories.simpleEngine;
import static uk.ac.ox.poseidon.fishing.vessels.gears.Factories.expectedFishingEventDuration;
import static uk.ac.ox.poseidon.fishing.vessels.gears.Factories.indexedBiomassCatchabilityGear;
import static uk.ac.ox.poseidon.fishing.vessels.holds.Factories.standardBiomassHold;
import static uk.ac.ox.poseidon.fishing.vessels.reporters.Factories.*;
import static uk.ac.ox.poseidon.fishing.vessels.reporters.attributes.Factories.stringAttribute;
import static uk.ac.ox.poseidon.fishing.vessels.tanks.Factories.infiniteFuelTank;
import static uk.ac.ox.poseidon.geography.allocators.Factories.filteredAllocator;
import static uk.ac.ox.poseidon.geography.allocators.Factories.supplierAllocator;
import static uk.ac.ox.poseidon.geography.bathymetry.Factories.bathymetricGridFromGridFile;
import static uk.ac.ox.poseidon.geography.distance.Factories.haversineDistanceCalculator;
import static uk.ac.ox.poseidon.geography.grids.Factories.*;
import static uk.ac.ox.poseidon.geography.grids.extractors.Factories.gridReading;
import static uk.ac.ox.poseidon.geography.paths.Factories.pathFinder;
import static uk.ac.ox.poseidon.geography.paths.Factories.pathLengthCalculator;
import static uk.ac.ox.poseidon.geography.ports.Factories.portGrid;
import static uk.ac.ox.poseidon.geography.ports.Factories.portsFromTable;
import static uk.ac.ox.poseidon.geography.predicates.Factories.isActiveWaterCell;
import static uk.ac.ox.poseidon.io.paths.Factories.path;
import static uk.ac.ox.poseidon.io.tables.Factories.*;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Supplier;
import tech.tablesaw.api.Table;
import uk.ac.ox.poseidon.core.Scenario;

/**
 * The SURIMI Anchovy Bay scenario, built from the pre-processing pipeline's
 * files in {@code inputs/anchovy_bay/}: the grid, active cells, bathymetry,
 * species, ports, habitats, and the fleets that fish from those ports.
 * Biomass starts at zero on active water cells, and markets start unpriced.
 * The controller supplies biomass and prices. It must price every species and
 * catch category the fleets land at each market for sales to complete.
 * Vessels pay their fleet's costs per hour at sea and per hour fishing, and
 * end a trip once their hold is full. They fish only within their fleet's
 * daily hours, decide to leave port only in their fleet's season, and plan
 * where to fish first and when to leave in one decision, waiting in port for
 * the planned departure. Once a fleet segment's catch reaches its quota from
 * the controller, its vessels neither leave for nor start a set that the
 * closure covers; local runs have no quotas.
 * The {@code writeAnchovyBayScenario} Gradle task writes it to
 * {@code scenarios/anchovy_bay.yaml} for the SURIMI server.
 */
public class AnchovyBayScenario implements Supplier<Scenario> {

  /** The start date of the Anchovy Bay simulation. */
  // A placeholder: the model has no calendar of its own. The pre-processing
  // pipeline uses the same start date for prices and fleet register events.
  // Keep the dates in sync. Starting in January lines up the months with the
  // fleets' seasons.
  public static final LocalDate START_DATE = LocalDate.of(2000, 1, 1);
  static final Path INPUT_PATH = Path.of("inputs", "anchovy_bay");

  /**
   * @return a freshly built Anchovy Bay {@link Scenario}.
   */
  @Override
  public Scenario get() {
    final var inputPath = path(INPUT_PATH);
    final var bathymetricGridPath = path(inputPath, "bathymetry_grid.asc");
    final var allCellsGrid = modelGridFromGridFile(bathymetricGridPath);
    final var modelGrid = modelGridWithActiveCells(
      allCellsGrid,
      cellSetFromGridFile(
        path(inputPath, "exclusion_grid.asc"),
        allCellsGrid,
        0
      )
    );
    final var bathymetricGrid = bathymetricGridFromGridFile(
      bathymetricGridPath,
      modelGrid,
      maxAggregator(),
      false
    );
    final var distanceCalculator = haversineDistanceCalculator(modelGrid);
    final var portGrid = portGrid(
      portsFromTable(
        tableFromCsvFile(path(inputPath, "ports.csv")),
        "port_code",
        "port_name",
        "lon",
        "lat"
      ),
      bathymetricGrid,
      distanceCalculator
    );
    final var marketGrid = marketGrid(
      portGrid,
      oneBiomassMarketPerPort(portGrid, "EUR")
    );
    final var species = speciesFromData(
      tableFromCsvFile(path(inputPath, "species.csv")),
      "species_code",
      "species_name",
      "life_stage"
    );
    final var zeroBiomassAllocator = filteredAllocator(
      supplierAllocator(0.0),
      isActiveWaterCell(bathymetricGrid)
    );
    final var biomassGrids = biomassGrids(
      modelGrid,
      species,
      listOf(zeroBiomassAllocator)
    );
    final var fisheableBiomassGrids = fisheableBiomassGrids(biomassGrids);

    final var gearCodes = List.of("LNB", "MHI", "OTB", "PS", "TBS");
    final var vesselGearCode = stringAttribute("main_fishing_gear");
    final var fleetCharacteristics = tableFromCsvFile(
      path(inputPath, "fleet_characteristics.csv")
    );
    final var cruisingSpeeds = mapFromTable(
      fleetCharacteristics,
      stringFromRow("gear_code"),
      speedFromRow("cruising_speed_in_knots", KNOT)
    );
    final var fishingEventDurations = mapFromTable(
      fleetCharacteristics,
      stringFromRow("gear_code"),
      hoursFromRow("set_duration_in_hours")
    );
    final var catchCategoryCodes = mapFromTable(
      fleetCharacteristics,
      stringFromRow("gear_code"),
      stringFromRow("catch_category_code")
    );
    final var maximumTripDuration = tableLookup(
      vesselGearCode,
      fleetCharacteristics,
      stringFromRow("gear_code"),
      hoursFromRow("trip_limit_in_hours")
    );
    final var holdCapacities = mapFromTable(
      fleetCharacteristics,
      stringFromRow("gear_code"),
      massFromRow("hold_capacity_in_kg", KILOGRAM)
    );
    final var minimumTimeInPort = tableLookup(
      vesselGearCode,
      fleetCharacteristics,
      stringFromRow("gear_code"),
      hoursFromRow("minimum_time_in_port_in_hours")
    );
    // Equal ends mean around the clock.
    final var fishingHours = dailyTimeWindow(
      tableLookup(
        vesselGearCode,
        fleetCharacteristics,
        stringFromRow("gear_code"),
        timeOfDayFromRow("fishing_start_time")
      ),
      tableLookup(
        vesselGearCode,
        fleetCharacteristics,
        stringFromRow("gear_code"),
        timeOfDayFromRow("fishing_end_time")
      )
    );
    // Gates only the decision to leave port: at sea, only the fishing hours
    // gate sets.
    final var season = yearlyTimeWindow(
      tableLookup(
        vesselGearCode,
        fleetCharacteristics,
        stringFromRow("gear_code"),
        monthDayFromRow("season_start")
      ),
      tableLookup(
        vesselGearCode,
        fleetCharacteristics,
        stringFromRow("gear_code"),
        monthDayFromRow("season_end")
      )
    );
    final var fleetCosts = tableFromCsvFile(path(inputPath, "fleet_costs.csv"));
    final var costPerHourAtSea = tableLookup(
      vesselGearCode,
      fleetCosts,
      stringFromRow("gear_code"),
      moneyFromRow("cost_per_hour_at_sea", "currency")
    );
    final var costPerHourFishing = tableLookup(
      vesselGearCode,
      fleetCosts,
      stringFromRow("gear_code"),
      moneyFromRow("cost_per_hour_fishing", "currency")
    );
    final var catchabilities = object(
      Table.read()
        .csv(INPUT_PATH.resolve("catchabilities.csv").toFile())
        .stream()
        .collect(
          toImmutableMap(
            row ->
              multiStringKey(
                row.getString("gear_code"),
                row.getString("species_code"),
                row.getString("life_stage")
              ),
            row -> row.getNumber("catchability")
          )
        )
    );
    final var gear = selectedBy(
      "main_fishing_gear",
      gearCodes
        .stream()
        .map(gearCode ->
          entry(
            gearCode,
            indexedBiomassCatchabilityGear(
              mapEntry(fishingEventDurations, gearCode),
              species,
              mapLookup(
                multiStringKeyFromFunctions(
                  constant(gearCode),
                  speciesProperty("code"),
                  speciesProperty("lifeStage")
                ),
                catchabilities
              ),
              massOf(1, KILOGRAM)
            )
          )
        )
        .toList()
    );
    final var engine = selectedBy(
      "main_fishing_gear",
      gearCodes
        .stream()
        .map(gearCode ->
          entry(
            gearCode,
            simpleEngine(mapEntry(cruisingSpeeds, gearCode), volumeOf(0, LITRE))
          )
        )
        .toList()
    );
    final var catchCategoriser = selectedBy(
      "main_fishing_gear",
      gearCodes
        .stream()
        .map(gearCode ->
          entry(
            gearCode,
            uniformCatchCategoriser(
              catchCategory(mapEntry(catchCategoryCodes, gearCode))
            )
          )
        )
        .toList()
    );
    final var hold = selectedBy(
      "main_fishing_gear",
      gearCodes
        .stream()
        .map(gearCode ->
          entry(
            gearCode,
            standardBiomassHold(
              mapEntry(holdCapacities, gearCode),
              catchCategoriser
            )
          )
        )
        .toList()
    );
    final var fuelTank = infiniteFuelTank();

    final var habitatGrids = staticGridsFromNetCdf(
      modelGrid,
      staticNetCdfGridReader(
        path(inputPath, "habitat_grids.nc"),
        "latitude",
        "longitude"
      )
    );
    final var fishingHabitatRestrictions = tableFromCsvFile(
      path(inputPath, "fishing_habitat_restrictions.csv")
    );
    final var fishingHabitatsByGearCode = collect(
      fishingHabitatRestrictions,
      groupingBy(
        stringFromRow("gear_code"),
        mapping(stringFromRow("habitat"), toSet())
      )
    );
    final var habitatRestrictedGearCodes = collect(
      fishingHabitatRestrictions,
      mapping(stringFromRow("gear_code"), toSet())
    );
    final var fishingHabitatsOfVesselGear = mapLookup(
      vesselGearCode,
      fishingHabitatsByGearCode
    );
    final var cellIsFishableWithVesselGear = allOf(
      isActiveWaterCell(bathymetricGrid),
      anyOf(
        condition(vesselGearCode, not(in(habitatRestrictedGearCodes))),
        allOf(
          condition(fishingHabitatsOfVesselGear, contains("Coastal")),
          condition(
            gridReading(mapEntry(habitatGrids, "Coastal")),
            greaterThan(0.0)
          )
        ),
        allOf(
          condition(fishingHabitatsOfVesselGear, contains("Sand")),
          condition(
            gridReading(mapEntry(habitatGrids, "Sand")),
            greaterThan(0.0)
          )
        ),
        allOf(
          condition(fishingHabitatsOfVesselGear, contains("Rocky")),
          condition(
            gridReading(mapEntry(habitatGrids, "Rocky")),
            greaterThan(0.0)
          )
        ),
        allOf(
          condition(fishingHabitatsOfVesselGear, contains("Deep")),
          condition(
            gridReading(mapEntry(habitatGrids, "Deep")),
            greaterThan(0.0)
          )
        )
      )
    );

    // Placeholders, NW Med's starting values for every gear, until
    // calibration sets them.
    final var ownCatchLearningRates = object(
      gearCodes.stream().collect(toImmutableMap(gearCode -> gearCode, _ -> 0.5))
    );
    final var sharedCatchLearningRates = object(
      gearCodes.stream().collect(toImmutableMap(gearCode -> gearCode, _ -> 0.2))
    );
    final var explorationProbabilities = object(
      gearCodes.stream().collect(toImmutableMap(gearCode -> gearCode, _ -> 0.2))
    );
    final var meanExplorationRadii = object(
      gearCodes.stream().collect(toImmutableMap(gearCode -> gearCode, _ -> 1.0))
    );
    final var explorationProbability = mapLookup(
      vesselGearCode,
      explorationProbabilities
    );
    // A draw of zero gives an empty neighbourhood. The search excludes its
    // centre and widens to the nearest ring.
    final var explorationRadiusSampler = randomPoisson(
      mapLookup(vesselGearCode, meanExplorationRadii)
    );
    final var catchMemory = catchesByCellPartitionedBy(vesselGearCode);
    final var cellCatchValues = memoryBasedOptionValues(
      catchMemory,
      homePortCatchValuation(catchCategoriser, marketGrid)
    );

    final var fleetSegmentMapper = fleetSegmentMapper(
      stringAttribute("main_fishing_gear"),
      stringAttribute("country_of_registration")
    );
    // The controller's catch quotas. Local runs have none.
    final var totalAllowableCatchQuotas = scheduledRepeatingFromStart(
      period(ofDays(1)),
      totalAllowableCatchQuotas(fleetSegmentMapper)
    );

    final var pathFinder = pathFinder(
      bathymetricGrid,
      portGrid,
      distanceCalculator
    );
    final var pathLengthCalculator = pathLengthCalculator(
      pathFinder,
      distanceCalculator
    );
    final var travelTimeToCell = travelTimeToCell(engine, pathLengthCalculator);
    final var travelTimeHomeFromCell = travelTimeHomeFromCell(
      engine,
      pathLengthCalculator
    );
    final var expectedFishingEventDuration = expectedFishingEventDuration(gear);
    final var earliestArrivalAtCell = dateTimeAfter(now(), travelTimeToCell);
    // The wait from arriving at a cell until the fishing hours open: at the
    // cell when at sea, in port before a planned departure.
    final var fishingHoursDelayForCell = durationUntilTimeWindowOpens(
      earliestArrivalAtCell,
      fishingHours
    );
    final var expectedStartOfFishingAtCell = dateTimeAfter(
      earliestArrivalAtCell,
      fishingHoursDelayForCell
    );
    final var fishingAtCellIsPermitted = fishingAtCellIsPermitted(
      gear,
      totalAllowableCatchQuotas,
      expectedStartOfFishingAtCell
    );
    final var departureDateTimeForCell = dateTimeAfter(
      now(),
      fishingHoursDelayForCell
    );
    // The planning timeCost of fishing.travel, the at-sea cost of the time an
    // option takes, not the trip's charge of fishing.vessels.reporters.
    // Valued at sea, a cell pays for the wait for the fishing hours there.
    // Valued at departure, it does not: the plan puts that wait in port, which
    // has no hourly cost.
    final var cellValuesAfterTravelAndWaitCosts = netOptionValues(
      cellCatchValues,
      timeCost(
        combinedDuration(
          travelTimeToCell,
          fishingHoursDelayForCell,
          travelTimeHomeFromCell
        ),
        costPerHourAtSea
      )
    );
    final var cellValuesAfterTravelCosts = netOptionValues(
      cellCatchValues,
      timeCost(
        combinedDuration(travelTimeToCell, travelTimeHomeFromCell),
        costPerHourAtSea
      )
    );
    final var cellIsEligibleAsInitialDestination = allOf(
      cellIsFishableWithVesselGear,
      condition(
        combinedDuration(
          travelTimeToCell,
          expectedFishingEventDuration,
          travelTimeHomeFromCell
        ),
        not(greaterThan(maximumTripDuration))
      ),
      fishingAtCellIsPermitted
    );
    final var cellIsEligibleAsNextDestination = allOf(
      cellIsFishableWithVesselGear,
      not(cellWasFishedThisTrip()),
      condition(
        combinedDuration(
          durationBetween(currentTripStartDateTime(), now()),
          travelTimeToCell,
          fishingHoursDelayForCell,
          expectedFishingEventDuration,
          travelTimeHomeFromCell
        ),
        not(greaterThan(maximumTripDuration))
      ),
      fishingAtCellIsPermitted
    );
    final var initialDestinationPicker = epsilonGreedyPicker(
      explorationProbability,
      nearbyCellPicker(
        pathFinder,
        cellIsEligibleAsInitialDestination,
        explorationRadiusSampler,
        fallbackPicker(
          greedyPicker(cellValuesAfterTravelCosts),
          alwaysPick(currentCell())
        )
      ),
      greedyPicker(
        cellValuesAfterTravelCosts,
        cellIsEligibleAsInitialDestination
      )
    );
    final var nextDestinationPicker = epsilonGreedyPicker(
      explorationProbability,
      nearbyCellPicker(
        pathFinder,
        cellIsEligibleAsNextDestination,
        explorationRadiusSampler,
        alwaysPick(currentCell())
      ),
      greedyPicker(
        cellValuesAfterTravelAndWaitCosts,
        cellIsEligibleAsNextDestination
      )
    );
    // The vessel plans its initial destination and its departure in one
    // decision. Each cell's departure is the earliest that brings the vessel
    // there within its fishing hours, so the wait for the hours falls in port,
    // and the cell is eligible only if its expected set is legal and the trip,
    // counted from that departure, fits the trip limit with that set. After
    // the wait in port, the planned cell is checked again with the same
    // predicate the picker used, which catches a closure of the vessel's fleet
    // segment that began during the wait: the vessel then waits a day and plans
    // again. Given different predicates, the check could reject a cell the
    // picker accepts, and the vessel would lose a day in port each time it
    // planned one, without an error.
    final var tripPlanner = basicTripPlanner(
      initialDestinationPicker,
      departureDateTimeForCell
    );
    final var earliestDepartureDateTime = dateTimeAfter(
      currentPortStayStartDateTime(),
      minimumTimeInPort
    );
    final var travelToTripDestination = travelAlongPathTo(
      engine,
      fuelTank,
      pathFinder,
      distanceCalculator,
      currentTripDestination(),
      currentTripEventManager()
    );
    final var travelHome = doSequence(
      checkThat(not(vesselIsDockedAt(homePort()))),
      makeTrip(homePort(), travelToTripDestination, dockAtDestination())
    );
    // In order of priority: each of these may rely on the ones above it not
    // having applied. The day's wait also follows a planned trip that falls
    // through after the wait in port.
    final var behaviour = doFallback(
      travelHome,
      doSequence(
        checkThat(
          condition(now(), dateTimeIsBefore(earliestDepartureDateTime))
        ),
        waitFor(durationBetween(now(), earliestDepartureDateTime))
      ),
      doSequence(
        checkThat(now(), not(withinTimeWindow(season))),
        waitFor(durationUntilTimeWindowOpens(now(), season))
      ),
      doSequence(
        planTrip(tripPlanner),
        waitFor(durationBetween(now(), plannedDepartureDateTime(tripPlanner))),
        checkThat(
          plannedInitialDestination(tripPlanner),
          cellIsEligibleAsInitialDestination
        ),
        makeFishingTrip(
          plannedInitialDestination(tripPlanner),
          List.of(
            timeAtSeaCost(costPerHourAtSea),
            timeFishedCost(costPerHourFishing)
          ),
          repeatUntilFailure(
            doSequence(
              travelToTripDestination,
              waitFor(durationUntilTimeWindowOpens(now(), fishingHours)),
              // Judges each set as it starts. The predicate's start is now,
              // plus the travel to the cell and the wait for the fishing
              // hours; at this point the vessel is in the cell and the hours
              // are open, so both are zero. A failure means the quotas
              // closed the vessel's fleet segment, so the vessel heads home.
              checkThat(currentCell(), fishingAtCellIsPermitted),
              fishing(
                gear,
                hold,
                fuelTank,
                currentCellFisheable(fisheableBiomassGrids),
                proportionallyLimitingBiomassToHold(),
                // Zero mortality is right only because the overflow of a
                // full hold is the only discard: the mortality step cannot
                // tell it from catch thrown back on purpose. The overflow
                // survives, but it still counts against the controller's
                // catch quotas, which count gross catch.
                uniformDiscardMortality(0)
              ),
              checkThat(not(vesselHoldIsFull(hold))),
              chooseNextDestination(nextDestinationPicker)
            )
          ),
          setDestinationToOrigin(),
          travelToTripDestination,
          dockAtDestination(),
          landCatches(hold, hours(1), marketGrid)
        )
      ),
      waitFor(days(1))
    );

    final var vesselField = vesselField(modelGrid);
    final var fleet = fleet(vesselField, portGrid);
    final var socialNetwork = socialNetwork(fleet);
    final var cliqueDynamics = cliqueDynamics(
      socialNetwork,
      List.of(homePort(), vesselGearCode),
      // One size for every fleet, NW Med's starting value, until each fleet
      // gets its own.
      5
    );
    final var vesselSpecification = vesselSpecification(
      fleet,
      behaviour,
      vesselEventListener(
        fishingActionRecorder(
          fishingCell(),
          retainedCatch(),
          catchMemory,
          exponentialMovingAverageOfBuckets(
            mapLookup(vesselGearCode, ownCatchLearningRates)
          )
        )
      ),
      sharedFishingActionListener(
        fishingActionRecorder(
          fishingCell(),
          retainedCatch(),
          catchMemory,
          exponentialMovingAverageOfBuckets(
            mapLookup(vesselGearCode, sharedCatchLearningRates)
          )
        ),
        fishingActionSharer(socialNetwork)
      )
    );
    final var vesselRegister = scheduledByDateTime(
      euFleetRegister(
        tableFromCsvFile(path(inputPath, "fleet_register.csv")),
        vesselSpecification,
        List.of("main_fishing_gear", "country_of_registration")
      )
    );

    return Scenario.builder()
      .startingDateTime(startOf(START_DATE))
      .component("modelGrid", modelGrid)
      .component("bathymetricGrid", bathymetricGrid)
      .component("portGrid", portGrid)
      .component("marketGrid", marketGrid)
      .component("species", species)
      .component("biomassGrids", biomassGrids)
      .component("fisheableBiomassGrids", fisheableBiomassGrids)
      .component("catchabilities", catchabilities)
      .component("ownCatchLearningRates", ownCatchLearningRates)
      .component("sharedCatchLearningRates", sharedCatchLearningRates)
      .component("explorationProbabilities", explorationProbabilities)
      .component("meanExplorationRadii", meanExplorationRadii)
      .component("vesselField", vesselField)
      .component("cliqueDynamics", cliqueDynamics)
      .component("vesselSpecification", vesselSpecification)
      .component("vesselRegister", vesselRegister)
      .component("totalAllowableCatchQuotas", totalAllowableCatchQuotas)
      .component("fleetSegmentMapper", fleetSegmentMapper)
      .build();
  }
}

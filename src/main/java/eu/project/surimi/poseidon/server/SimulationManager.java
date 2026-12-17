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

import static com.google.common.base.Preconditions.checkNotNull;
import static io.grpc.Status.*;
import static tech.units.indriya.quantity.Quantities.getQuantity;
import static tech.units.indriya.unit.Units.KILOGRAM;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.common.collect.ImmutableSet;
import eu.project.surimi.poseidon.server.fleet.FleetSegment;
import java.time.Period;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.measure.Unit;
import javax.measure.quantity.Mass;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import uk.ac.ox.poseidon.core.Simulation;

/**
 * Registry of live {@link Simulation}s, keyed by a {@link UUID} handed out at
 * {@code Initialise}-time, plus each simulation's immutable
 * {@link SimulationProperties} and its {@link StepEvents}. Entries are held in
 * unbounded Caffeine caches with no eviction policy: a simulation lives until {@link #remove} is called
 * (on {@code Finalise}/{@code Cancel}), and its properties and step events are held
 * with weak keys so they are reclaimable once the simulation is unreferenced.
 */
public class SimulationManager {

  private final Cache<UUID, Simulation> simulations =
    Caffeine.newBuilder().build();
  private final Cache<Simulation, SimulationProperties> simulationProperties =
    Caffeine.newBuilder().weakKeys().build();
  private final Cache<Simulation, StepEvents> stepEvents = Caffeine.newBuilder()
    .weakKeys()
    .build();

  /**
   * @return {@code id} parsed as a {@link UUID}, or throws
   *         {@code INVALID_ARGUMENT}.
   */
  public static UUID parseId(final String id) {
    try {
      return UUID.fromString(checkNotNull(id));
    } catch (final IllegalArgumentException e) {
      throw INVALID_ARGUMENT.withDescription(
        "Invalid UUID: " + id
      ).asRuntimeException();
    }
  }

  /**
   * @return whether a simulation is registered under {@code simulationId}.
   */
  public boolean contains(final String simulationId) {
    return contains(parseId(simulationId));
  }

  /**
   * @return whether a simulation is registered under {@code simulationId}.
   */
  public boolean contains(final UUID simulationId) {
    return simulations.asMap().containsKey(simulationId);
  }

  /**
   * @return the registered simulation, or throws {@code NOT_FOUND}.
   */
  public Simulation getSimulation(final String simulationId) {
    return getSimulation(parseId(simulationId));
  }

  /**
   * @return the registered simulation, or throws {@code NOT_FOUND}.
   */
  public Simulation getSimulation(final UUID simulationId) {
    final Simulation simulation = simulations.getIfPresent(simulationId);
    if (simulation == null) {
      throw NOT_FOUND.withDescription(
        "Simulation not found: " + simulationId
      ).asRuntimeException();
    }
    return simulation;
  }

  /**
   * @return the properties registered for {@code simulation} (via
   *         {@link #put}), or throws {@code INTERNAL} if none were registered.
   */
  public SimulationProperties getSimulationProperties(
    final Simulation simulation
  ) {
    final SimulationProperties properties = simulationProperties.getIfPresent(
      simulation
    );
    if (properties == null) throw INTERNAL.withDescription(
      "Unable to get simulation properties."
    ).asRuntimeException();
    return properties;
  }

  /**
   * @return the step events registered for the simulation, or throws
   *         {@code INTERNAL} if none were registered
   */
  public StepEvents getStepEvents(final Simulation simulation) {
    final StepEvents stepEvents = this.stepEvents.getIfPresent(simulation);
    if (stepEvents == null) {
      throw INTERNAL.withDescription(
        "Unable to get simulation step events."
      ).asRuntimeException();
    }
    return stepEvents;
  }

  /**
   * Registers a simulation, its properties and its step events.
   */
  public void put(
    final UUID simulationId,
    final Simulation simulation,
    final SimulationProperties properties,
    final StepEvents stepEvents
  ) {
    simulationProperties.put(simulation, properties);
    this.stepEvents.put(simulation, stepEvents);
    simulations.put(simulationId, simulation);
  }

  /**
   * A simulation's configuration facts needed to translate gRPC
   * requests/responses, fixed for the simulation's lifetime: its step size,
   * mass unit, and the set of market, price-category, species keys, and fleet
   * segments it was configured with.
   */
  @Data
  public static class SimulationProperties {

    private final Period stepSize;
    private final Unit<Mass> standardMassUnit;

    @Getter(AccessLevel.NONE)
    private final boolean massUnitIsKg;

    private final ImmutableSet<String> marketCodes;
    private final ImmutableSet<String> priceCategoryCodes;
    private final ImmutableSet<SpeciesKey> speciesKeys;
    private final ImmutableSet<FleetSegment> fleetSegments;

    /**
     * @param stepSize           the length of one simulation step
     * @param standardMassUnit   the unit masses cross the wire in
     * @param marketCodes        the contract's market codes; copied
     * @param priceCategoryCodes the contract's price category codes; copied
     * @param speciesKeys        the contract's species; copied
     * @param fleetSegments      the contract's fleet segments; copied
     */
    public SimulationProperties(
      final Period stepSize,
      final Unit<Mass> standardMassUnit,
      final Set<String> marketCodes,
      final Set<String> priceCategoryCodes,
      final Set<SpeciesKey> speciesKeys,
      final Set<FleetSegment> fleetSegments
    ) {
      this.stepSize = stepSize;
      this.standardMassUnit = standardMassUnit;
      this.massUnitIsKg = standardMassUnit.isEquivalentTo(KILOGRAM);
      this.marketCodes = ImmutableSet.copyOf(marketCodes);
      this.priceCategoryCodes = ImmutableSet.copyOf(priceCategoryCodes);
      this.speciesKeys = ImmutableSet.copyOf(speciesKeys);
      this.fleetSegments = ImmutableSet.copyOf(fleetSegments);
    }

    /**
     * @return the contract fleet segment covering {@code fleetSegment}, if any.
     *         Contract segments are checked not to overlap on initialisation,
     *         so there is at most one.
     */
    public Optional<FleetSegment> findContractFleetSegment(
      final FleetSegment fleetSegment
    ) {
      return fleetSegments
        .stream()
        .filter(contractSegment -> contractSegment.covers(fleetSegment))
        .findFirst();
    }

    /**
     * @return whether {@code fleetSegment} overlaps at least one contract fleet
     *         segment, i.e., whether it can apply to any vessel POSEIDON
     *         reports on.
     */
    public boolean overlapsContractFleetSegment(
      final FleetSegment fleetSegment
    ) {
      return fleetSegments
        .stream()
        .anyMatch(contractSegment -> contractSegment.overlaps(fleetSegment));
    }

    /**
     * @return {@code valueInKg} converted to {@link #standardMassUnit}.
     */
    public double convertKgToStandardMassUnit(final double valueInKg) {
      return massUnitIsKg
        ? valueInKg
        : getQuantity(valueInKg, KILOGRAM)
            .to(standardMassUnit)
            .getValue()
            .doubleValue();
    }

    /**
     * @return {@code mass}, expressed in {@link #standardMassUnit}, converted
     *         to kilograms.
     */
    public double convertMassInStandardUnitToKg(final double mass) {
      return massUnitIsKg
        ? mass
        : getQuantity(mass, standardMassUnit)
            .to(KILOGRAM)
            .getValue()
            .doubleValue();
    }
  }

  /**
   * Unregisters a simulation; its properties are reclaimed once it becomes
   * unreferenced.
   */
  public void remove(final String simulationId) {
    remove(parseId(simulationId));
  }

  /**
   * Unregisters a simulation; its properties are reclaimed once it becomes
   * unreferenced.
   */
  public void remove(final UUID simulationId) {
    simulations.invalidate(simulationId);
  }
}

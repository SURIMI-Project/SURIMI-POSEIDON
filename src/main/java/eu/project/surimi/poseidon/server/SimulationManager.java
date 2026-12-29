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
 * unbounded Caffeine caches with no eviction policy. A simulation lives until
 * {@link #remove} is called on {@code Finalise} or {@code Cancel}. Its
 * properties and step events use weak keys so they are reclaimable once the
 * simulation is unreferenced.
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
   * contract mass unit, and the sets of contract market codes, price category
   * codes, species keys, and fleet segments it was configured with.
   */
  @Data
  public static class SimulationProperties {

    private final Period stepSize;
    private final Unit<Mass> contractMassUnit;

    @Getter(AccessLevel.NONE)
    private final double kgPerContractMassUnit;

    private final ImmutableSet<String> contractMarketCodes;
    private final ImmutableSet<String> contractPriceCategoryCodes;
    private final ImmutableSet<SpeciesKey> contractSpeciesKeys;
    private final ImmutableSet<FleetSegment> contractFleetSegments;

    /**
     * @param stepSize                   the length of one simulation step
     * @param contractMassUnit           the unit masses cross the wire in
     * @param contractMarketCodes        the contract's market codes; copied
     * @param contractPriceCategoryCodes the contract's price category codes;
     *                                   copied
     * @param contractSpeciesKeys        the contract's species; copied
     * @param contractFleetSegments      the contract's fleet segments; copied
     */
    public SimulationProperties(
      final Period stepSize,
      final Unit<Mass> contractMassUnit,
      final Set<String> contractMarketCodes,
      final Set<String> contractPriceCategoryCodes,
      final Set<SpeciesKey> contractSpeciesKeys,
      final Set<FleetSegment> contractFleetSegments
    ) {
      this.stepSize = stepSize;
      this.contractMassUnit = contractMassUnit;
      this.kgPerContractMassUnit = getQuantity(1.0, contractMassUnit)
        .to(KILOGRAM)
        .getValue()
        .doubleValue();
      this.contractMarketCodes = ImmutableSet.copyOf(contractMarketCodes);
      this.contractPriceCategoryCodes = ImmutableSet.copyOf(
        contractPriceCategoryCodes
      );
      this.contractSpeciesKeys = ImmutableSet.copyOf(contractSpeciesKeys);
      this.contractFleetSegments = ImmutableSet.copyOf(contractFleetSegments);
    }

    /**
     * @return the contract fleet segment covering {@code fleetSegment}, if any.
     *         Contract segments are checked not to overlap on initialisation,
     *         so there is at most one.
     */
    public Optional<FleetSegment> findContractFleetSegment(
      final FleetSegment fleetSegment
    ) {
      return contractFleetSegments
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
      return contractFleetSegments
        .stream()
        .anyMatch(contractSegment -> contractSegment.overlaps(fleetSegment));
    }

    /**
     * @return {@code massInKg} converted to {@link #contractMassUnit}.
     */
    public double convertKgToContractMassUnit(final double massInKg) {
      return massInKg / kgPerContractMassUnit;
    }

    /**
     * @return {@code mass}, expressed in {@link #contractMassUnit}, converted
     *         to kilograms.
     */
    public double convertContractMassUnitToKg(final double mass) {
      return mass * kgPerContractMassUnit;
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

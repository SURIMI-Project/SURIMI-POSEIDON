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

import static java.util.function.UnaryOperator.identity;
import static java.util.stream.Collectors.toMap;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.fishing.market.BiomassMarket;
import uk.ac.ox.poseidon.fishing.market.Markets;

/**
 * Lookup of the markets of a simulation, shared by the handlers that need them.
 */
public final class MarketLookup {

  private MarketLookup() {}

  /**
   * @return every {@link BiomassMarket} across all of the simulation's
   *         {@link Markets} components, keyed by market code; empty when there
   *         is none, whether the simulation has no {@link Markets} component or
   *         none holds a {@link BiomassMarket}
   */
  public static Map<String, BiomassMarket> biomassMarketsByCode(
    final Simulation simulation
  ) {
    return marketsComponents(simulation)
      .stream()
      .flatMap(Markets::stream)
      .filter(BiomassMarket.class::isInstance)
      .map(BiomassMarket.class::cast)
      .collect(toMap(BiomassMarket::getCode, identity()));
  }

  // Simulation.getComponents throws when there is none; a scenario without
  // markets is valid.
  private static Set<Markets> marketsComponents(final Simulation simulation) {
    Set<Markets> marketsComponents;
    try {
      marketsComponents = simulation.getComponents(Markets.class);
    } catch (final NoSuchElementException e) {
      marketsComponents = Set.of();
    }
    return marketsComponents;
  }
}

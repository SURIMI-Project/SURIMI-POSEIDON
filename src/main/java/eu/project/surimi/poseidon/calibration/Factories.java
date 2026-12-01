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

package eu.project.surimi.poseidon.calibration;

import uk.ac.ox.poseidon.core.ReporterFactory;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.fishing.vessels.HasAttributes;

/**
 * Static entry points for building this package's calibration-support
 * factories, mirroring the YAML factory-method convention used throughout
 * POSEIDON scenarios.
 */
public final class Factories {

  private Factories() {}

  /**
   * @param gearCode the gear code, read from the attributes a sale recorded
   * @return a {@link LandingsAccumulatorFactory}.
   */
  public static LandingsAccumulatorFactory landingsAccumulator(
    final ReporterFactory<
      ? super SimulationScope,
      ? super HasAttributes,
      ? super Void,
      String
    > gearCode
  ) {
    return new LandingsAccumulatorFactory(gearCode);
  }
}

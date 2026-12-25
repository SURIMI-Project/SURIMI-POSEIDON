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

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static uk.ac.ox.poseidon.core.utils.Utils.multiStringKey;

import com.google.common.collect.ImmutableMap;
import java.nio.file.Path;
import tech.tablesaw.api.Table;

/**
 * Reads the landings a calibration fits, from the format every case study's
 * pre-processing pipeline writes them in.
 */
public final class TargetLandingsReader {

  private TargetLandingsReader() {}

  /**
   * @param path a CSV file with columns {@code year}, {@code gear_code},
   *             {@code species_code}, {@code life_stage} and
   *             {@code landings_in_kg}
   * @return the target landings in kg, in the order of the file's rows
   */
  public static ImmutableMap<
    LandingsAccumulator.Key,
    Double
  > readTargetLandings(final Path path) {
    return Table.read()
      .csv(path.toFile())
      .stream()
      .collect(
        toImmutableMap(
          row ->
            new LandingsAccumulator.Key(
              row.getInt("year"),
              row.getString("gear_code"),
              multiStringKey(
                row.getString("species_code"),
                row.getString("life_stage")
              )
            ),
          row -> row.getDouble("landings_in_kg")
        )
      );
  }
}

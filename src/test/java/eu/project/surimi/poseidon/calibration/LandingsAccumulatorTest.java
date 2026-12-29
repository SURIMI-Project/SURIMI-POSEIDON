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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static tech.units.indriya.unit.Units.KILOGRAM;

import java.time.LocalDateTime;
import java.util.List;
import org.joda.money.BigMoney;
import org.joda.money.CurrencyUnit;
import org.junit.jupiter.api.Test;
import tech.tablesaw.api.Table;
import uk.ac.ox.poseidon.biology.biomass.Biomass;
import uk.ac.ox.poseidon.biology.species.Species;
import uk.ac.ox.poseidon.fishing.catches.CatchCategory;
import uk.ac.ox.poseidon.fishing.market.Price;
import uk.ac.ox.poseidon.fishing.market.Sale;

final class LandingsAccumulatorTest {

  @Test
  void asTableReportsLandingsInKilograms() {
    final LandingsAccumulator accumulator = new LandingsAccumulator(
      (_, _) -> "OTB"
    );
    final Sale sale = mock(Sale.class);
    final Sale.Item item = new Sale.Item(
      new CatchCategory("fresh"),
      new Species("HKE", null, "Hake"),
      Biomass.ofKg(12.5),
      new Price(BigMoney.of(CurrencyUnit.EUR, 8.0), KILOGRAM)
    );
    when(sale.getDateTime()).thenReturn(LocalDateTime.of(2013, 1, 1, 0, 0));
    when(sale.getItems()).thenReturn(List.of(item));

    accumulator.receive(sale);
    final Table table = accumulator.asTable();

    assertThat(table.columnNames()).containsExactly(
      "year",
      "gear_code",
      "species_code",
      "landings_in_kg"
    );
    assertThat(table.doubleColumn("landings_in_kg").asList()).containsExactly(
      12.5
    );
  }
}

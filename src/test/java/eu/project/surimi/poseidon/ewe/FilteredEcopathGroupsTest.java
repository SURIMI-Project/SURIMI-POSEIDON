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

package eu.project.surimi.poseidon.ewe;

import static eu.project.surimi.poseidon.ewe.Factories.caughtInEcopath;
import static eu.project.surimi.poseidon.ewe.Factories.ecopathCatchesFromTable;
import static eu.project.surimi.poseidon.ewe.Factories.ecopathGroupProperty;
import static eu.project.surimi.poseidon.ewe.Factories.ecopathGroupsFromTable;
import static eu.project.surimi.poseidon.ewe.Factories.filteredEcopathGroups;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.ac.ox.poseidon.core.Scope.resolve;
import static uk.ac.ox.poseidon.core.predicates.Factories.condition;
import static uk.ac.ox.poseidon.core.predicates.Factories.in;
import static uk.ac.ox.poseidon.core.predicates.logical.Factories.anyOf;
import static uk.ac.ox.poseidon.core.predicates.logical.Factories.not;
import static uk.ac.ox.poseidon.core.utils.Factories.listOf;
import static uk.ac.ox.poseidon.io.tables.Factories.tableFromCsvString;

import org.junit.jupiter.api.Test;
import uk.ac.ox.poseidon.core.Scenario;
import uk.ac.ox.poseidon.core.Scope;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.SimulationScope;
import uk.ac.ox.poseidon.core.time.DateTimeFactory;

class FilteredEcopathGroupsTest {

  private final Simulation simulation = Scenario.builder()
    .startingDateTime(new DateTimeFactory(2000, 1, 1, 0, 0, 0))
    .build()
    .startNewSimulation();
  private final SimulationScope<Void> simulationScope = SimulationScope.of(
    simulation
  );

  private static final EcopathGroupsFromTableFactory<Scope> GROUPS =
    ecopathGroupsFromTable(
      tableFromCsvString(
        "GroupID,GroupName\n3,Shrimp\n1,Detritus\n2,Cod\n4,Whales\n"
      )
    );

  // Cod is landed and Shrimp only discarded; Whales has a row with no catch,
  // and Detritus no row at all
  private static final CaughtInEcopathFactory<Scope> GROUP_IS_CAUGHT_IN_ECOPATH =
    caughtInEcopath(
      ecopathCatchesFromTable(
        tableFromCsvString(
          "GroupID,FleetID,Landing,Discards\n2,1,0.5,0\n3,1,0,0.1\n4,1,0,0\n"
        )
      )
    );

  @Test
  void keepsTheGroupsCaughtInEcopathInTheirOrder() {
    assertThat(
      resolve(
        filteredEcopathGroups(GROUPS, GROUP_IS_CAUGHT_IN_ECOPATH),
        simulationScope
      ).get()
    )
      .extracting(EcopathGroup::getName)
      .containsExactly("Shrimp", "Cod");
  }

  @Test
  void takesAnyPredicate() {
    assertThat(
      resolve(
        filteredEcopathGroups(GROUPS, not(GROUP_IS_CAUGHT_IN_ECOPATH)),
        simulationScope
      ).get()
    )
      .extracting(EcopathGroup::getName)
      .containsExactly("Detritus", "Whales");
  }

  @Test
  void selectsGroupsByName() {
    assertThat(
      resolve(
        filteredEcopathGroups(
          GROUPS,
          condition(ecopathGroupProperty("name"), in(listOf("Cod", "Whales")))
        ),
        simulationScope
      ).get()
    )
      .extracting(EcopathGroup::getName)
      .containsExactly("Cod", "Whales");
  }

  @Test
  void selectsGroupsById() {
    assertThat(
      resolve(
        filteredEcopathGroups(
          GROUPS,
          condition(ecopathGroupProperty("id"), in(listOf(1, 3)))
        ),
        simulationScope
      ).get()
    )
      .extracting(EcopathGroup::getName)
      .containsExactly("Shrimp", "Detritus");
  }

  @Test
  void combinesTheRuleWithAList() {
    assertThat(
      resolve(
        filteredEcopathGroups(
          GROUPS,
          anyOf(
            GROUP_IS_CAUGHT_IN_ECOPATH,
            condition(ecopathGroupProperty("name"), in(listOf("Whales")))
          )
        ),
        simulationScope
      ).get()
    )
      .extracting(EcopathGroup::getName)
      .containsExactly("Shrimp", "Cod", "Whales");
  }

  @Test
  void failsIfNoGroupPasses() {
    final var groups = ecopathGroupsFromTable(
      tableFromCsvString("GroupID,GroupName\n1,Detritus\n")
    );
    assertThatThrownBy(() ->
      resolve(
        filteredEcopathGroups(groups, GROUP_IS_CAUGHT_IN_ECOPATH),
        simulationScope
      ).get()
    )
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessageContaining("None of the groups");
  }
}

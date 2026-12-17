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

import static com.google.common.base.Preconditions.checkArgument;
import static io.grpc.Status.OUT_OF_RANGE;

import com.google.common.collect.Range;
import java.time.LocalDateTime;
import java.util.stream.Stream;
import uk.ac.ox.poseidon.core.Clock;
import uk.ac.ox.poseidon.core.Simulation;
import uk.ac.ox.poseidon.core.events.EventAccumulator;
import uk.ac.ox.poseidon.fishing.market.Sale;
import uk.ac.ox.poseidon.fishing.tasks.fishing.FishingActionEvent;

/** Sales and fishing actions recorded since the start of the latest step. */
public final class StepEvents {

  private final EventAccumulator<Sale> saleAccumulator = new EventAccumulator<>(
    Sale.class
  );
  private final EventAccumulator<FishingActionEvent> fishingActionAccumulator =
    new EventAccumulator<>(FishingActionEvent.class);
  private final Clock clock;
  private LocalDateTime stepStart;

  /** Registers the listeners on this simulation. */
  public StepEvents(final Simulation simulation) {
    clock = simulation.getTemporalSchedule();
    stepStart = clock.now();
    simulation.getEventManager().addListener(saleAccumulator);
    simulation.getEventManager().addListener(fishingActionAccumulator);
  }

  /** Starts recording a new step at the current date-time. */
  public void discardEvents() {
    saleAccumulator.clear();
    fishingActionAccumulator.clear();
    stepStart = clock.now();
  }

  /** @return sales dated within the requested window */
  public Stream<Sale> salesWithin(final Range<LocalDateTime> window) {
    checkReadWindowWithinStep(window);
    return saleAccumulator
      .getEvents()
      .filter(sale -> window.contains(sale.getDateTime()));
  }

  /** @return fishing actions ending within the requested window */
  public Stream<FishingActionEvent> fishingActionsWithin(
    final Range<LocalDateTime> window
  ) {
    checkReadWindowWithinStep(window);
    return fishingActionAccumulator
      .getEvents()
      .filter(fishingAction -> window.contains(fishingAction.getEndDateTime()));
  }

  private void checkReadWindowWithinStep(final Range<LocalDateTime> window) {
    checkArgument(
      !window.lowerEndpoint().isBefore(stepStart),
      "Requested start date-time %s is before the latest step start %s.",
      window.lowerEndpoint(),
      stepStart
    );
    final LocalDateTime currentDateTime = clock.now();
    if (window.upperEndpoint().isAfter(currentDateTime)) {
      throw OUT_OF_RANGE.withDescription(
        "Requested end date-time " +
          window.upperEndpoint() +
          " is after the simulation date-time " +
          currentDateTime +
          "."
      ).asRuntimeException();
    }
  }
}

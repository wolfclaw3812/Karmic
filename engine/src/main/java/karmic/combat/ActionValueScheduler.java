package karmic.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Action Value / Time Gauge turn scheduler.
 * - Processes ready actors (accumulatedSpeed >= threshold) before advancing time.
 * - Orders ready actors by: accumulatedSpeed desc, speed desc, player first, entityId asc.
 * - When threshold <= 0 (all active participants have speed <= 0), skips readiness checks
 *   and immediately signals player defeat.
 * - Uses direct time-jump advancement with Math.ceil((threshold - accumulatedSpeed) / speed).
 */
public final class ActionValueScheduler {
    public static final Comparator<CombatParticipant> READY_ORDER = Comparator
        .comparingDouble(CombatParticipant::accumulatedSpeed).reversed()
        .thenComparing(Comparator.comparingDouble(CombatParticipant::speed).reversed())
        .thenComparing((CombatParticipant a, CombatParticipant b) -> Boolean.compare(b.isPlayer(), a.isPlayer()))
        .thenComparingInt(CombatParticipant::entityId);

    public double calculateThreshold(List<CombatParticipant> activeParticipants) {
        Objects.requireNonNull(activeParticipants, "activeParticipants must not be null");
        double maxSpeed = 0.0;
        boolean found = false;
        for (CombatParticipant participant : activeParticipants) {
            if (!participant.isAlive()) {
                continue;
            }
            if (!found || participant.speed() > maxSpeed) {
                maxSpeed = participant.speed();
                found = true;
            }
        }
        return found ? maxSpeed : 0.0;
    }

    /**
     * Selects the next actor, advancing the time gauge directly only if no active participant is already ready.
     * Subtracts {@code threshold} from the selected actor's {@code accumulatedSpeed}.
     */
    public ScheduleResult nextActor(List<CombatParticipant> participants) {
        Objects.requireNonNull(participants, "participants must not be null");
        List<CombatParticipant> active = new ArrayList<>();
        for (CombatParticipant participant : participants) {
            if (participant.isAlive()) {
                active.add(participant);
            }
        }
        if (active.isEmpty()) {
            return ScheduleResult.allZeroSpeedDefeat(0.0);
        }

        double threshold = calculateThreshold(active);
        if (threshold <= 0.0) {
            // Spec: whenever threshold <= 0, skip readiness checks and immediately end combat as a player loss.
            return ScheduleResult.allZeroSpeedDefeat(threshold);
        }

        List<CombatParticipant> ready = findReady(active, threshold);
        long ticksAdvanced = 0L;

        if (ready.isEmpty()) {
            long minTicks = Long.MAX_VALUE;
            for (CombatParticipant participant : active) {
                double speed = participant.speed();
                if (speed <= 0.0) {
                    continue;
                }
                double remaining = threshold - participant.accumulatedSpeed();
                long ticksNeeded = (long) Math.ceil(remaining / speed);
                if (ticksNeeded < minTicks) {
                    minTicks = ticksNeeded;
                }
            }
            if (minTicks <= 0L || minTicks == Long.MAX_VALUE) {
                // Defensive guard: if floating-point rounding yielded <= 0 ticks, treat as ready without non-positive jump.
                minTicks = 0L;
            } else {
                ticksAdvanced = minTicks;
                for (CombatParticipant participant : active) {
                    double positiveSpeed = Math.max(0.0, participant.speed());
                    participant.addAccumulatedSpeed(ticksAdvanced * positiveSpeed);
                }
            }
            ready = findReady(active, threshold);
            if (ready.isEmpty()) {
                // Handle rare floating-point epsilon where accumulatedSpeed is 1 ULP below threshold after jump.
                CombatParticipant closest = active.stream()
                    .filter(p -> p.speed() > 0.0)
                    .min(Comparator.comparingDouble(p -> threshold - p.accumulatedSpeed()))
                    .orElseThrow();
                closest.setAccumulatedSpeed(threshold);
                ready = List.of(closest);
            }
        }

        ready.sort(READY_ORDER);
        CombatParticipant selected = ready.get(0);
        selected.addAccumulatedSpeed(-threshold);
        return ScheduleResult.selected(selected, ticksAdvanced, threshold);
    }

    private static List<CombatParticipant> findReady(List<CombatParticipant> active, double threshold) {
        List<CombatParticipant> ready = new ArrayList<>();
        for (CombatParticipant participant : active) {
            if (participant.accumulatedSpeed() >= threshold) {
                ready.add(participant);
            }
        }
        return ready;
    }

    public record ScheduleResult(
        boolean allZeroSpeedDefeat,
        CombatParticipant actor,
        long ticksAdvanced,
        double threshold
    ) {
        public static ScheduleResult allZeroSpeedDefeat(double threshold) {
            return new ScheduleResult(true, null, 0L, threshold);
        }

        public static ScheduleResult selected(CombatParticipant actor, long ticksAdvanced, double threshold) {
            Objects.requireNonNull(actor, "actor must not be null");
            return new ScheduleResult(false, actor, ticksAdvanced, threshold);
        }
    }
}

package karmic.desktop.game;

import karmic.combat.CombatSnapshot;
import karmic.combat.CombatSnapshot.ParticipantSnapshot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Predicts the next actors for the turn-order strip by replaying the Action Value scheduler rules
 * (spec 4.4.2) on a snapshot copy, without touching the live combat.
 */
public final class TurnOrderPreview {
    private TurnOrderPreview() {}

    public static List<Integer> predict(CombatSnapshot snapshot, int count) {
        List<Integer> order = new ArrayList<>(count);
        if (count <= 0) {
            return order;
        }
        Map<Integer, ParticipantSnapshot> alive = new LinkedHashMap<>();
        Map<Integer, Double> gauge = new LinkedHashMap<>();
        for (ParticipantSnapshot participant : snapshot.participants()) {
            if (participant.alive()) {
                alive.put(participant.entityId(), participant);
                gauge.put(participant.entityId(), participant.accumulatedSpeed());
            }
        }
        Integer active = snapshot.activeActorEntityId();
        if (active != null && alive.containsKey(active)) {
            order.add(active);
        }
        double threshold = alive.values().stream().mapToDouble(ParticipantSnapshot::speed).max().orElse(0.0);
        if (threshold <= 0.0) {
            return order;
        }
        Comparator<ParticipantSnapshot> readyOrder = Comparator
            .<ParticipantSnapshot>comparingDouble(p -> -gauge.get(p.entityId()))
            .thenComparingDouble(p -> -p.speed())
            .thenComparing(p -> !p.player())
            .thenComparingInt(ParticipantSnapshot::entityId);
        int guard = 0;
        while (order.size() < count && guard++ < 10_000) {
            final double limit = threshold;
            ParticipantSnapshot ready = alive.values().stream()
                .filter(p -> gauge.get(p.entityId()) >= limit)
                .min(readyOrder)
                .orElse(null);
            if (ready != null) {
                gauge.put(ready.entityId(), gauge.get(ready.entityId()) - threshold);
                order.add(ready.entityId());
                continue;
            }
            long minTicks = Long.MAX_VALUE;
            for (ParticipantSnapshot participant : alive.values()) {
                if (participant.speed() > 0) {
                    long ticks = (long) Math.ceil((threshold - gauge.get(participant.entityId())) / participant.speed());
                    minTicks = Math.min(minTicks, Math.max(1, ticks));
                }
            }
            if (minTicks == Long.MAX_VALUE) {
                break;
            }
            for (ParticipantSnapshot participant : alive.values()) {
                gauge.merge(participant.entityId(), minTicks * Math.max(0.0, participant.speed()), Double::sum);
            }
        }
        return order;
    }
}

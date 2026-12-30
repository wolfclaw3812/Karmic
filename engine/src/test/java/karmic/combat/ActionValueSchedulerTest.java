package karmic.combat;

import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.engine.EffectRegistries;
import karmic.engine.GameRandom;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static karmic.combat.CombatTestSupport.DEFAULT_CONFIG;
import static karmic.combat.CombatTestSupport.encounter;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ActionValueSchedulerTest {

    private static CombatParticipant participant(int entityId, CombatSide side, boolean player, double speed) {
        return new CombatParticipant(
            entityId, entityId, side, player, "Unit-" + entityId, player ? null : 1,
            50, 50, speed, Map.of(), 0, 1024, List.of(), List.of()
        );
    }

    private static CombatParticipant participantWithGauge(int entityId, CombatSide side, boolean player, double speed, double gauge) {
        CombatParticipant participant = participant(entityId, side, player, speed);
        participant.setAccumulatedSpeed(gauge);
        return participant;
    }

    /** Speeds 100 (player, id 0), 50 (id 2) and 10 (id 1) over the first 16 turns, i.e. 10 ticks at threshold 100. */
    @Nested
    class MixedSpeedsOverTenTicks {
        private final Map<Integer, Integer> turnsByEntity = new HashMap<>();
        private final List<Integer> tickTenOrder = new ArrayList<>();
        private long totalTicks;

        private void runSixteenTurns() {
            ActionValueScheduler scheduler = new ActionValueScheduler();
            List<CombatParticipant> participants = List.of(
                participant(1, CombatSide.ENEMY_SIDE, false, 10.0),
                participant(2, CombatSide.ENEMY_SIDE, false, 50.0),
                participant(0, CombatSide.PLAYER_SIDE, true, 100.0)
            );
            for (int turn = 0; turn < 16; turn++) {
                ActionValueScheduler.ScheduleResult step = scheduler.nextActor(participants);
                assertFalse(step.allZeroSpeedDefeat());
                totalTicks += step.ticksAdvanced();
                if (totalTicks == 10) {
                    tickTenOrder.add(step.actor().entityId());
                }
                turnsByEntity.merge(step.actor().entityId(), 1, Integer::sum);
            }
        }

        @Test
        void turnCountsAreProportionalToSpeed() {
            runSixteenTurns();

            assertEquals(10L, totalTicks);
            assertEquals(Map.of(0, 10, 2, 5, 1, 1), turnsByEntity);
        }

        @Test
        void simultaneousReadinessResolvesFastestFirst() {
            runSixteenTurns();

            assertEquals(List.of(0, 2, 1), tickTenOrder);
        }
    }

    @Test
    void readyActorsOrderByGaugeThenSpeedThenPlayerThenEntityId() {
        ActionValueScheduler scheduler = new ActionValueScheduler();
        List<CombatParticipant> all = List.of(
            participantWithGauge(4, CombatSide.ENEMY_SIDE, false, 20.0, 100.0),
            participantWithGauge(1, CombatSide.ENEMY_SIDE, false, 20.0, 100.0),
            participantWithGauge(0, CombatSide.PLAYER_SIDE, true, 20.0, 100.0),
            participantWithGauge(2, CombatSide.ENEMY_SIDE, false, 50.0, 100.0),
            participantWithGauge(3, CombatSide.ENEMY_SIDE, false, 10.0, 150.0)
        );

        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ActionValueScheduler.ScheduleResult step = scheduler.nextActor(all);
            assertEquals(0L, step.ticksAdvanced(), "Ready actors must be processed before advancing time");
            order.add(step.actor().entityId());
        }

        assertEquals(List.of(3, 2, 0, 1, 4), order);
    }

    @Nested
    class ZeroSpeed {
        private final ActionValueScheduler scheduler = new ActionValueScheduler();
        private final CombatParticipant zeroSpeedReady = participantWithGauge(0, CombatSide.PLAYER_SIDE, true, 0.0, 50.0);
        private final List<CombatParticipant> all =
            List.of(zeroSpeedReady, participant(1, CombatSide.ENEMY_SIDE, false, 50.0));

        @Test
        void alreadyReadyZeroSpeedParticipantActsWithoutAdvancingTime() {
            ActionValueScheduler.ScheduleResult first = scheduler.nextActor(all);

            assertEquals(0, first.actor().entityId());
            assertEquals(0L, first.ticksAdvanced());
            assertEquals(0.0, zeroSpeedReady.accumulatedSpeed());
        }

        @Test
        void zeroSpeedParticipantGainsNoGaugeAndDoesNotActAgain() {
            scheduler.nextActor(all);

            for (int i = 0; i < 3; i++) {
                ActionValueScheduler.ScheduleResult step = scheduler.nextActor(all);
                assertEquals(1, step.actor().entityId());
                assertEquals(1L, step.ticksAdvanced());
                assertEquals(0.0, zeroSpeedReady.accumulatedSpeed());
            }
        }
    }

    @Test
    void allZeroSpeedEndsCombatImmediatelyAsPlayerDefeat() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(EffectRegistries.Definitions.empty());
        PlayerCombatSetup player = new PlayerCombatSetup("Hero", 100, 100, 0.0, Map.of(), 0, List.of(), List.of());
        EnemyTemplate statue = new EnemyTemplate(1, "Statue", 50, 0.0, Map.of(), 0, List.of(), List.of());
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(42L), player, encounter(1), Map.of(1, statue)
        );
        // Even with a positive gauge, a threshold <= 0 skips readiness checks.
        session.player().setAccumulatedSpeed(10.0);

        session.startCombat();

        assertEquals(CombatOutcome.DEFEAT, session.outcome());
        assertEquals(CombatSnapshot.CombatPhase.ENDED, session.phase());
        assertFalse(session.toCombatResolution().victory());
    }

    @Test
    void midCombatSpeedDropLowersThresholdAndQueuesNewlyReadyActorWithGaugePreserved() {
        ActionValueScheduler scheduler = new ActionValueScheduler();
        CombatParticipant fast = participant(0, CombatSide.PLAYER_SIDE, true, 100.0);
        CombatParticipant slow = participant(1, CombatSide.ENEMY_SIDE, false, 40.0);
        List<CombatParticipant> all = List.of(fast, slow);
        scheduler.nextActor(all);
        assertEquals(40.0, slow.accumulatedSpeed());

        // Threshold drops from 100 to 40; slow already holds 40 gauge.
        fast.setSpeed(30.0);
        ActionValueScheduler.ScheduleResult second = scheduler.nextActor(all);

        assertEquals(1, second.actor().entityId());
        assertEquals(0L, second.ticksAdvanced());
        assertEquals(40.0, second.threshold());
    }
}

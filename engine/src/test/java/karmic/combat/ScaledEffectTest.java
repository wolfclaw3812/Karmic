package karmic.combat;

import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.EffectTargeting;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.HybridChildEffect;
import karmic.engine.EngineContracts.HybridChildTargeting;
import karmic.engine.EngineContracts.HybridLingeringDefinition;
import karmic.engine.EngineContracts.HybridScalingMode;
import karmic.engine.EngineContracts.HybridStackLossRule;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.StatusPolarity;
import karmic.engine.EngineContracts.TargetingRule;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static karmic.combat.CombatTestSupport.active;
import static karmic.combat.CombatTestSupport.defaultRegistries;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.hero;
import static karmic.combat.CombatTestSupport.startedDuel;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScaledEffectTest {

    private static EffectInvocation scaled(Map<String, Object> params) {
        return EffectInvocation.of("scaled_effect", params);
    }

    /** Started session with two 100 HP dummies against the given player abilities. */
    private static CombatSession twoDummySession(Ability... abilities) {
        return startedSession(defaultRegistries(), 31L, hero(100, abilities), encounter(1, 1), Map.of(1, dummy(1, 100)));
    }

    private static void addNegativeStatus(CombatParticipant participant, String statusId, int stacks) {
        participant.statusesInternal().put(statusId,
            new CombatParticipant.ActiveStatus(statusId, StatusPolarity.NEGATIVE, stacks));
    }

    @Nested
    class Metrics {
        @Test
        void selfBlockPercentScalesAttack() {
            CombatSession session = twoDummySession(active("block_bash", TargetingRule.TARGET_ENEMY,
                new EffectInvocation("defend", Map.of("amount", 10), EffectTargeting.SELF),
                scaled(Map.of("effect", "attack", "source", "SELF", "metric", "BLOCK", "percent", 150))));

            session.activatePlayerAbility("block_bash", 1);

            assertEquals(10, session.player().block());
            assertEquals(85, session.participant(1).currentHp());
        }

        private CombatSession sessionAfterAgonyBurst() {
            CombatSession session = twoDummySession(active("agony_burst", TargetingRule.ALL_ENEMIES,
                scaled(Map.of("effect", "effect_damage", "source", "TARGET", "metric", "NEGATIVE_STATUS_TYPES",
                    "multiplier", 4, "base", 2, "cap", 8))));
            addNegativeStatus(session.participant(1), "poison", 3);
            addNegativeStatus(session.participant(2), "poison", 3);
            addNegativeStatus(session.participant(2), "vulnerable", 1);
            session.activatePlayerAbility("agony_burst", null);
            return session;
        }

        @Test
        void targetMetricIsEvaluatedPerTargetWithBaseAndMultiplier() {
            // One negative status type: 2 + 1 * 4 = 6.
            assertEquals(94, sessionAfterAgonyBurst().participant(1).currentHp());
        }

        @Test
        void capLimitsScaledAmount() {
            // Two negative status types: min(8, 2 + 2 * 4) = 8.
            assertEquals(92, sessionAfterAgonyBurst().participant(2).currentHp());
        }

        @Test
        void selfTotalQiMultiplierScalesDefend() {
            CombatSession session = twoDummySession(active("qi_guard", TargetingRule.SELF,
                scaled(Map.of("effect", "defend", "source", "SELF", "metric", "TOTAL_QI", "multiplier", 2))));
            session.player().qiPool().gain(Element.FIRE, 2);
            session.player().qiPool().gain(Element.WATER, 1);

            session.activatePlayerAbility("qi_guard", null);

            assertEquals(6, session.player().block());
        }

        @Test
        void negativePercentOfMaxHpScalesDirectHpLoss() {
            CombatSession session = twoDummySession(active("blood_cost", TargetingRule.SELF,
                scaled(Map.of("effect", "direct_hp", "source", "SELF", "metric", "MAX_HP", "percent", -15))));

            session.activatePlayerAbility("blood_cost", null);

            assertEquals(85, session.player().currentHp());
        }

        @Test
        void allEnemiesStatusStacksScaleAppliedStatus() {
            CombatSession session = twoDummySession(active("spread_poison", TargetingRule.TARGET_ENEMY,
                scaled(Map.of("effect", "apply_status", "statusId", "weak", "source", "ALL_ENEMIES",
                    "metric", "STATUS_STACKS", "metricStatusId", "poison", "percent", 50))));
            addNegativeStatus(session.participant(1), "poison", 3);
            addNegativeStatus(session.participant(2), "poison", 3);

            session.activatePlayerAbility("spread_poison", 1);

            // Total enemy poison 6 * 50% = 3 Weak.
            assertEquals(3, session.participant(1).status("weak").stacks());
        }
    }

    /**
     * Ordered script: setup_block, hp_diff_block(2), spirit_barrage(1), echo_loss, spirit_barrage(2).
     * Each test replays the script up to the step it verifies.
     */
    @Nested
    class Extensions {
        private CombatSession sessionAfterSteps(int steps) {
            HybridLingeringDefinition blockLostAura = new HybridLingeringDefinition(
                CombatEvents.ON_BLOCK_LOST, 2, HybridScalingMode.FIXED, HybridStackLossRule.onTrigger(1),
                List.of(new HybridChildEffect("scaled_effect",
                    Map.of("effect", "effect_damage", "source", "SELF", "metric", "EVENT_AMOUNT", "percent", 50),
                    HybridChildTargeting.ALL_ENEMIES))
            );
            Ability setupBlock = active("setup_block", TargetingRule.SELF,
                EffectInvocation.of("defend", Map.of("amount", 10)),
                EffectInvocation.hybrid(blockLostAura, EffectTargeting.SELF, null),
                new EffectInvocation("scaled_effect", Map.of("effect", "apply_lingering", "lingeringId", "sharpness",
                    "source", "SELF", "metric", "BLOCK", "multiplier", 1.5, "consumeMetric", true), EffectTargeting.SELF));
            Ability hpDiffBlock = active("hp_diff_block", TargetingRule.TARGET_ENEMY,
                new EffectInvocation("scaled_effect",
                    Map.of("effect", "defend", "source", "TARGET", "metric", "CURRENT_HP_DIFF", "percent", 100),
                    EffectTargeting.SELF));
            Ability echoMaxLoss = active("echo_loss", TargetingRule.SELF,
                new EffectInvocation("scaled_effect",
                    Map.of("effect", "modify_max_hp", "source", "SELF", "metric", "MAX_ENEMY_HP_LOSS", "percent", 100),
                    EffectTargeting.SELF));
            Ability spiritBarrage = active("spirit_barrage", TargetingRule.TARGET_ENEMY,
                scaled(Map.of("effect", "attack", "base", 4, "source", "SELF", "metric", "ADAMANCE", "multiplier", 1.0,
                    "repeatMetric", "TRANSCENDANCE", "repeatMultiplier", 0.5)));
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Hero", 40, 50, 100.0, Map.of(), 0,
                List.of(setupBlock, hpDiffBlock, echoMaxLoss, spiritBarrage), List.of(),
                Map.of(SpiritCategory.ADAMANCE, 6, SpiritCategory.TRANSCENDANCE, 4),
                Map.of("spirit_barrage", 50.0)
            );
            EnemyTemplate boss = new EnemyTemplate(2, "Boss", 100, 10.0, Map.of(), 0, List.of(), List.of());
            CombatSession session = startedSession(defaultRegistries(), 99L, player, encounter(1, 2),
                Map.of(1, dummy(1, 20), 2, boss));

            List<Runnable> script = List.of(
                () -> session.activatePlayerAbility("setup_block", null),
                () -> session.activatePlayerAbility("hp_diff_block", 2),
                () -> session.activatePlayerAbility("spirit_barrage", 1),
                () -> session.activatePlayerAbility("echo_loss", null),
                () -> session.activatePlayerAbility("spirit_barrage", 2)
            );
            script.subList(0, steps).forEach(Runnable::run);
            return session;
        }

        @Test
        void consumeMetricConvertsBlockIntoScaledStacksAndClearsIt() {
            CombatSession session = sessionAfterSteps(1);

            assertEquals(0, session.player().block());
            assertEquals(15, session.player().lingeringStacks("sharpness"));
        }

        @Test
        void eventAmountMetricScalesFromTheTriggeringBlockLoss() {
            CombatSession session = sessionAfterSteps(1);

            // ON_BLOCK_LOST(10) * 50% = 5 effect damage to both enemies.
            assertEquals(15, session.participant(1).currentHp());
            assertEquals(95, session.participant(2).currentHp());
        }

        @Test
        void currentHpDiffReadsTheChosenTargetEvenWhenEffectTargetsSelf() {
            // |40 - 95| = 55 Block.
            assertEquals(55, sessionAfterSteps(2).player().block());
        }

        @Test
        void defeatingHitRecordsMaxSingleEnemyHpLoss() {
            CombatSession session = sessionAfterSteps(3);

            assertFalse(session.participant(1).isAlive());
            assertEquals(15, session.maxSingleEnemyHpLoss());
        }

        @Test
        void defeatingAbilityIsRecorded() {
            assertTrue(sessionAfterSteps(3).abilitiesThatDefeatedEnemy().contains("spirit_barrage"));
        }

        @Test
        void maxEnemyHpLossMetricIsReadableAfterThatEnemyDies() {
            assertEquals(65, sessionAfterSteps(4).player().maxHp());
        }

        @Test
        void repeatMetricRepeatsPotencyScaledAttack() {
            // floor(4 Transcendance * 0.5) = 2 hits of (4 + 6 Adamance) * 1.5 potency = 30 damage.
            assertEquals(65, sessionAfterSteps(5).participant(2).currentHp());
        }
    }

    @Nested
    class RepeatMetricOne {
        private CombatSession session() {
            return startedDuel(hero(100,
                active("repeat_once", TargetingRule.TARGET_ENEMY, scaled(Map.of("effect", "attack", "source", "SELF",
                    "metric", "ONE", "multiplier", 4, "repeatMetric", "ONE", "repeatMultiplier", 1))),
                active("repeat_twice", TargetingRule.TARGET_ENEMY, scaled(Map.of("effect", "attack", "source", "SELF",
                    "metric", "ONE", "multiplier", 3, "repeatMetric", "ONE", "repeatMultiplier", 2)))), 100);
        }

        @Test
        void repeatMultiplierOneHitsOnce() {
            CombatSession session = session();

            session.activatePlayerAbility("repeat_once", 1);

            assertEquals(96, session.participant(1).currentHp());
        }

        @Test
        void repeatMultiplierTwoHitsTwice() {
            CombatSession session = session();

            session.activatePlayerAbility("repeat_twice", 1);

            assertEquals(94, session.participant(1).currentHp());
        }
    }
}

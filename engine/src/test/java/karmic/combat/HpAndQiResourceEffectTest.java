package karmic.combat;

import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.run.CombatResolution;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

class HpAndQiResourceEffectTest {

    private static Ability self(String id, String effectId, Map<String, Object> params) {
        return active(id, TargetingRule.SELF, EffectInvocation.of(effectId, params));
    }

    private static Ability onEnemy(String id, String effectId, Map<String, Object> params) {
        return active(id, TargetingRule.TARGET_ENEMY, EffectInvocation.of(effectId, params));
    }

    @Nested
    class PermanentMaxHp {
        /** Player at 30/50 HP with +100% potency on perm_gain and temp_gain, against a 20 HP dummy. */
        private CombatSession session() {
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Hero", 30, 50, 100, Map.of(), 0,
                List.of(
                    self("perm_gain", "permanent_max_hp", Map.of("amount", 5)),
                    self("temp_gain", "modify_max_hp", Map.of("amount", 5)),
                    onEnemy("enemy_buff", "permanent_max_hp", Map.of("amount", 4)),
                    onEnemy("finisher", "attack", Map.of("amount", 50))
                ),
                List.of(), Map.of(), Map.of("perm_gain", 100.0, "temp_gain", 100.0)
            );
            return startedDuel(player, 20);
        }

        @Test
        void permanentGainIsFlatAndRaisesMaxAndCurrentHp() {
            CombatSession session = session();

            session.activatePlayerAbility("perm_gain", null);

            assertEquals(55, session.player().maxHp());
            assertEquals(35, session.player().currentHp());
            assertEquals(5, session.permanentPlayerMaxHpGain());
        }

        @Test
        void temporaryMaxHpScalesWithPotencyWithoutHealingOrCountingAsPermanent() {
            CombatSession session = session();

            session.activatePlayerAbility("temp_gain", null);

            assertEquals(60, session.player().maxHp());
            assertEquals(30, session.player().currentHp());
            assertEquals(0, session.permanentPlayerMaxHpGain());
        }

        @Test
        void permanentGainOnEnemyRaisesItsHpWithoutCountingForThePlayer() {
            CombatSession session = session();

            session.activatePlayerAbility("enemy_buff", 1);

            assertEquals(24, session.participant(1).maxHp());
            assertEquals(24, session.participant(1).currentHp());
            assertEquals(0, session.permanentPlayerMaxHpGain());
        }

        @Test
        void combatResolutionCarriesPermanentGainAndResultingHp() {
            CombatSession session = session();
            session.activatePlayerAbility("perm_gain", null);
            session.activatePlayerAbility("finisher", 1);

            CombatResolution resolution = session.toCombatResolution();

            assertTrue(resolution.victory());
            assertEquals(35, resolution.resultingHp());
            assertEquals(5, resolution.permanentMaxHpDelta());
            assertTrue(resolution.abilitiesThatDefeatedEnemy().contains("finisher"));
        }
    }

    @Nested
    class LoseQi {
        /** Player holds 2 FIRE, 2 WATER and 2 WOOD (6 total). */
        private CombatSession session() {
            CombatSession session = startedSession(defaultRegistries(), 71L, hero(100,
                self("lose_fire", "lose_qi", Map.of("element", "fire", "amount", 3)),
                self("lose_random", "lose_qi", Map.of("amount", 2)),
                self("lose_half", "scaled_effect", Map.of("effect", "lose_qi", "source", "SELF", "metric", "TOTAL_QI", "percent", 50))
            ), encounter(1), Map.of(1, dummy(1, 100)));
            session.player().qiPool().gain(Element.FIRE, 2);
            session.player().qiPool().gain(Element.WATER, 2);
            session.player().qiPool().gain(Element.WOOD, 2);
            return session;
        }

        @Test
        void specificElementLossIsCappedAtTheAvailableAmount() {
            CombatSession session = session();

            session.activatePlayerAbility("lose_fire", null);

            assertEquals(0, session.player().qiPool().amount(Element.FIRE));
            assertEquals(4, session.player().qiPool().total());
        }

        @Test
        void randomModeRemovesTheRequestedAmountAcrossPools() {
            CombatSession session = session();

            session.activatePlayerAbility("lose_random", null);

            assertEquals(4, session.player().qiPool().total());
        }

        @Test
        void scaledEffectCanDriveLoseQi() {
            CombatSession session = session();

            session.activatePlayerAbility("lose_half", null);

            assertEquals(3, session.player().qiPool().total());
        }
    }

    @Nested
    class ParticipantCounters {
        /** Player at 95/100 HP against two 100 HP dummies. */
        private CombatSession session() {
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Hero", 95, 100, 100.0, Map.of(), 0,
                List.of(
                    active("double_strike", TargetingRule.TARGET_ENEMY,
                        EffectInvocation.of("attack", Map.of("amount", 4)),
                        EffectInvocation.of("attack", Map.of("amount", 4))),
                    active("cleave", TargetingRule.ALL_ENEMIES, EffectInvocation.of("attack", Map.of("amount", 5))),
                    onEnemy("effect_hit", "effect_damage", Map.of("amount", 6)),
                    onEnemy("direct_loss", "direct_hp", Map.of("amount", -5)),
                    onEnemy("poison_hit", "apply_status", Map.of("statusId", "poison", "stacks", 3)),
                    self("heal_self", "direct_hp", Map.of("amount", 10))
                ),
                List.of()
            );
            return startedSession(defaultRegistries(), 21L, player, encounter(1, 1), Map.of(1, dummy(1, 100)));
        }

        @Test
        void multiHitAbilityCountsAsOneAttackAndOnlyHpDamageCountsAsDealt() {
            CombatSession session = session();
            session.participant(1).setBlock(5);

            session.activatePlayerAbility("double_strike", 1);

            // 4 + 4 into 5 Block -> 3 HP damage.
            assertEquals(1, session.player().attacksMadeThisTurn());
            assertEquals(1, session.player().attacksMadeThisCombat());
            assertEquals(3, session.player().damageDealtThisTurn());
            assertEquals(3, session.player().damageDealtThisCombat());
        }

        @Test
        void areaAttackCountsOnceAndSumsDamageAcrossTargets() {
            CombatSession session = session();

            session.activatePlayerAbility("cleave", null);

            assertEquals(1, session.player().attacksMadeThisTurn());
            assertEquals(10, session.player().damageDealtThisTurn());
        }

        @Test
        void effectDamageCountsHpDamageButNotAttacks() {
            CombatSession session = session();
            session.participant(2).setBlock(4);

            session.activatePlayerAbility("effect_hit", 2);

            assertEquals(0, session.player().attacksMadeThisTurn());
            assertEquals(2, session.player().damageDealtThisTurn());
        }

        @Test
        void fullyBlockedEffectDamageAddsNoDamageDealt() {
            CombatSession session = session();
            session.participant(2).setBlock(10);

            session.activatePlayerAbility("effect_hit", 2);

            assertEquals(0, session.player().damageDealtThisTurn());
        }

        @Test
        void directHpLossAndPoisonDoNotCountAsDamageDealtOrAttacks() {
            CombatSession session = session();

            session.activatePlayerAbility("direct_loss", 1);
            session.activatePlayerAbility("poison_hit", 1);

            assertEquals(0, session.player().attacksMadeThisTurn());
            assertEquals(0, session.player().damageDealtThisTurn());
        }

        @Test
        void healthHealedCountsAttemptedHealingIncludingOverheal() {
            CombatSession session = session();

            session.activatePlayerAbility("heal_self", null);
            session.activatePlayerAbility("heal_self", null);

            assertEquals(20, session.player().healthHealedThisTurn());
            assertEquals(20, session.player().healthHealedThisCombat());
        }

        @Test
        void turnCountersResetOnNextTurnWhileCombatCountersPersist() {
            CombatSession session = session();
            session.participant(1).setBlock(5);
            session.activatePlayerAbility("double_strike", 1);
            session.activatePlayerAbility("cleave", null);
            session.activatePlayerAbility("heal_self", null);
            session.activatePlayerAbility("heal_self", null);

            session.endPlayerTurn();
            while (session.phase() == CombatSnapshot.CombatPhase.ENEMY_TURN) {
                session.executeCurrentEnemyTurn();
            }

            assertEquals(CombatSnapshot.CombatPhase.AWAITING_PLAYER_ACTION, session.phase());
            assertEquals(0, session.player().healthHealedThisTurn());
            assertEquals(0, session.player().damageDealtThisTurn());
            assertEquals(0, session.player().attacksMadeThisTurn());
            assertEquals(20, session.player().healthHealedThisCombat());
            assertEquals(13, session.player().damageDealtThisCombat());
            assertEquals(2, session.player().attacksMadeThisCombat());
        }
    }
}

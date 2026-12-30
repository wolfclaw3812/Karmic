package karmic.combat;

import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.combat.CombatSnapshot.CombatPhase;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.run.CombatResolution;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.lingering;
import static karmic.combat.CombatTestSupport.passiveWithEffectIds;
import static karmic.combat.CombatTestSupport.registries;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BaselineAiAndCombatEndTest {

    private static Ability qiCostingAttack(String id, String effectId) {
        return Ability.withEffectIds(id, id, AbilityType.ACTIVE, List.of(QiCostTerm.any(1)),
            Set.of(TargetingRule.TARGET_ENEMY), List.of(effectId));
    }

    /**
     * Wolf (Speed 100, draws 2 Qi, Claw costs 1 for 3 damage) vs Hero (Speed 50) whose passives
     * trigger an explicit win at the start of the player's turn and carry a persist-after-combat aura.
     */
    @Nested
    class EnemyAiAndExplicitWin {
        private CombatSession startedSession() {
            CombatEffects.CombatLingeringEffect persistentAura = new CombatEffects.CombatLingeringEffect() {
                @Override
                public String id() {
                    return "persistent_aura";
                }

                @Override
                public String triggerEvent() {
                    return CombatEvents.ON_TURN_END;
                }

                @Override
                public boolean persistAfterCombat() {
                    return true;
                }

                @Override
                public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                }
            };
            EffectRegistries registries = registries(
                List.of(BuiltInCombatEffects.attack("enemy_hit_3", 3.0)),
                List.of(
                    lingering("instant_win_on_turn_start", CombatEvents.ON_TURN_START, (context, payload) -> {
                        if (payload instanceof CombatEvents.TurnPayload turn && turn.actorEntityId() == context.ownerEntityId()) {
                            context.triggerExplicitWinCondition("ascension");
                        }
                    }),
                    persistentAura
                ),
                List.of()
            );
            EnemyTemplate wolf = new EnemyTemplate(1, "Wolf", 40, 100.0, Map.of(Element.WOOD, 10), 2,
                List.of(qiCostingAttack("e_hit", "enemy_hit_3")), List.of());
            PlayerCombatSetup player = new PlayerCombatSetup("Hero", 50, 50, 50.0, Map.of(), 0, List.of(),
                List.of(passiveWithEffectIds("p_win", "instant_win_on_turn_start", "persistent_aura")));
            return CombatTestSupport.startedSession(registries, 42L, player, encounter(1), Map.of(1, wolf));
        }

        private CombatSession sessionAfterEnemyTurns() {
            CombatSession session = startedSession();
            session.runEnemyTurnsUntilPlayerTurnOrEnd();
            return session;
        }

        @Test
        void fasterEnemyActsFirst() {
            assertEquals(CombatPhase.ENEMY_TURN, startedSession().phase());
        }

        @Test
        void baselineAiSpendsAllAffordableQiEachTurn() {
            // Two enemy turns before the player's (Speed 100 vs 50), each casting Claw twice: 50 - 12 = 38.
            assertEquals(38, sessionAfterEnemyTurns().player().currentHp());
        }

        @Test
        void explicitWinConditionEndsCombatInVictory() {
            CombatSession session = sessionAfterEnemyTurns();

            assertEquals(CombatOutcome.VICTORY, session.outcome());
            CombatResolution resolution = session.toCombatResolution();
            assertTrue(resolution.victory());
            assertEquals(38, resolution.resultingHp());
        }

        @Test
        void combatEndPurgesOnlyNonPersistentLingeringEffects() {
            CombatSession session = sessionAfterEnemyTurns();

            assertEquals(1, session.player().lingeringEffects().size());
            assertEquals("persistent_aura", session.player().lingeringEffects().get(0).effectId());
        }

        @Test
        void snapshotReflectsTheEndedCombat() {
            CombatSession session = sessionAfterEnemyTurns();

            CombatSnapshot snapshot = session.snapshot();

            assertEquals(CombatOutcome.VICTORY, snapshot.outcome());
            assertEquals(CombatPhase.ENDED, snapshot.phase());
            assertFalse(session.presentationEvents().isEmpty());
        }
    }

    /** Spirit Fox (Speed 100, draws 1 Qi, 10-damage strike) is summoned on the player side against a 25 HP Bandit. */
    @Nested
    class SummonedPlayerSideAlly {
        private CombatSession session;
        private CombatParticipant ally;

        private void summonAllyAndEndPlayerTurn() {
            EffectRegistries registries = registries(
                List.of(BuiltInCombatEffects.attack("ally_strike_10", 10.0)), List.of(), List.of()
            );
            EnemyTemplate fox = new EnemyTemplate(10, "Spirit Fox", 30, 100.0, Map.of(Element.FIRE, 10), 1,
                List.of(qiCostingAttack("ally_hit", "ally_strike_10")), List.of());
            EnemyTemplate bandit = new EnemyTemplate(1, "Bandit", 25, 10.0, Map.of(), 0, List.of(), List.of());
            PlayerCombatSetup player = new PlayerCombatSetup("Hero", 50, 50, 50.0, Map.of(), 0, List.of(), List.of());
            session = startedSession(registries, 21L, player, encounter(1), Map.of(1, bandit));
            ally = session.summonParticipant(CombatSide.PLAYER_SIDE, 1, fox);
            session.endPlayerTurn();
        }

        @Test
        void fasterAllyTakesTheNextNonPlayerTurn() {
            summonAllyAndEndPlayerTurn();

            assertEquals(CombatSide.PLAYER_SIDE, ally.side());
            assertEquals(CombatPhase.ENEMY_TURN, session.phase());
            assertEquals(ally.entityId(), session.activeActorEntityId());
        }

        @Test
        void allyBaselineAiAttacksEnemiesNotThePlayer() {
            summonAllyAndEndPlayerTurn();

            session.executeCurrentEnemyTurn();

            assertEquals(15, session.participant(1).currentHp());
            assertEquals(50, session.player().currentHp());
        }
    }
}

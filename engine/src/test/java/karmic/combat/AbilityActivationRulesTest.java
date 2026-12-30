package karmic.combat;

import karmic.combat.CombatEffects.ActivationRestriction;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.BonusConditionGroup;
import karmic.engine.EngineContracts.ConditionCombinator;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.PreviousAbilityCondition;
import karmic.engine.EngineContracts.PreviousAbilityConditionType;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.EngineContracts.UseCondition;
import karmic.engine.GameRandom;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.combat.CombatTestSupport.DEFAULT_CONFIG;
import static karmic.combat.CombatTestSupport.active;
import static karmic.combat.CombatTestSupport.activeWithEffectIds;
import static karmic.combat.CombatTestSupport.defaultRegistries;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.hero;
import static karmic.combat.CombatTestSupport.registries;
import static karmic.combat.CombatTestSupport.startedDuel;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AbilityActivationRulesTest {

    private static Ability limitedDefend(String id, int amount, UseCondition condition) {
        return new Ability(id, id, AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("defend", Map.of("amount", amount))), null, null, Set.of(condition));
    }

    @Nested
    class UseConditions {
        private CombatSession session() {
            return startedDuel(hero(100,
                limitedDefend("once_turn", 2, UseCondition.ONCE_PER_TURN),
                limitedDefend("once_combat", 3, UseCondition.ONCE_PER_COMBAT),
                limitedDefend("opener", 4, UseCondition.FIRST_ACTION_ONLY)), 100);
        }

        @Test
        void firstActionOnlySucceedsAsFirstActionAndFailsAfterwards() {
            CombatSession session = session();

            session.activatePlayerAbility("opener", null);

            assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("opener", null));
        }

        @Test
        void oncePerTurnFailsOnSecondUseInTheSameTurn() {
            CombatSession session = session();

            session.activatePlayerAbility("once_turn", null);

            assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("once_turn", null));
        }

        @Test
        void oncePerTurnResetsOnTheNextTurn() {
            CombatSession session = session();
            session.activatePlayerAbility("once_turn", null);

            session.endPlayerTurn();

            assertDoesNotThrow(() -> session.activatePlayerAbility("once_turn", null));
        }

        @Test
        void oncePerCombatStaysBlockedForTheRestOfCombat() {
            CombatSession session = session();
            session.activatePlayerAbility("once_combat", null);
            assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("once_combat", null));

            session.endPlayerTurn();

            assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("once_combat", null));
        }

        @Test
        void firstActionOnlyFailsAfterAnotherActionInALaterTurn() {
            CombatSession session = session();
            session.activatePlayerAbility("opener", null);
            session.endPlayerTurn();
            session.activatePlayerAbility("once_turn", null);

            assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("opener", null));
        }
    }

    @Nested
    class FrontendQueries {
        private CombatSession session() {
            Ability poke = active("poke", TargetingRule.TARGET_ENEMY, EffectInvocation.of("effect_damage", Map.of("amount", 1)));
            Ability followUp = active("follow_up", TargetingRule.ALL_ENEMIES,
                new EffectInvocation("attack", Map.of("amount", 2), null,
                    new BonusConditionGroup(ConditionCombinator.OR, List.of(
                        new PreviousAbilityCondition(PreviousAbilityConditionType.ID_EQUALS, "poke")))));
            return startedSession(defaultRegistries(), 5L,
                hero(100, poke, followUp, limitedDefend("once_turn", 2, UseCondition.ONCE_PER_TURN)),
                encounter(1, 1), Map.of(1, dummy(1, 100)));
        }

        @Test
        void targetOptionsListEachLivingEnemyForATargetedAbility() {
            assertEquals(List.of(List.of(1), List.of(2)), session().playerTargetOptions("poke"));
        }

        @Test
        void targetOptionsAreEmptyForAnUnequippedAbility() {
            assertEquals(List.of(), session().playerTargetOptions("not_equipped"));
        }

        @Test
        void bonusConditionQueryReflectsThePreviousAbility() {
            CombatSession session = session();
            assertFalse(session.playerBonusConditionsSatisfied("follow_up", null));

            session.activatePlayerAbility("poke", 1);

            assertTrue(session.playerBonusConditionsSatisfied("follow_up", null));
        }

        @Test
        void useLimitQueryReflectsOncePerTurnUsage() {
            CombatSession session = session();
            assertTrue(session.isPlayerAbilityWithinUseLimits("once_turn"));

            session.activatePlayerAbility("once_turn", null);

            assertFalse(session.isPlayerAbilityWithinUseLimits("once_turn"));
        }

        @Test
        void queriesHaveNoSideEffects() {
            CombatSession session = session();

            session.playerTargetOptions("poke");
            session.playerBonusConditionsSatisfied("follow_up", null);
            session.isPlayerAbilityWithinUseLimits("once_turn");

            assertEquals(100, session.participant(1).currentHp());
            assertEquals(0, session.player().block());
            assertTrue(session.isPlayerAbilityWithinUseLimits("once_turn"));
            assertFalse(session.playerBonusConditionsSatisfied("follow_up", null));
        }
    }

    @Nested
    class TargetingRulesAndRestrictions {
        private CombatSession session;
        private CombatParticipant ally;

        /** Two 30 HP enemies plus a summoned player-side ally at 10 HP; a_self is FIRST_ACTION_ONLY, a_all_enemies ONCE_PER_TURN. */
        private void start() {
            var registries = registries(
                List.of(
                    BuiltInCombatEffects.defend("def_5", 5),
                    BuiltInCombatEffects.attack("atk_4", 4),
                    BuiltInCombatEffects.directHpChange("heal_6", 6)
                ),
                List.of(),
                List.of()
            );
            var player = hero(50,
                activeWithEffectIds("a_self", TargetingRule.SELF, "def_5"),
                activeWithEffectIds("a_enemy", TargetingRule.TARGET_ENEMY, "atk_4"),
                activeWithEffectIds("a_all_enemies", TargetingRule.ALL_ENEMIES, "atk_4"),
                activeWithEffectIds("a_ally", TargetingRule.TARGET_ALLY, "heal_6"),
                activeWithEffectIds("a_all_allies", TargetingRule.ALL_ALLIES, "def_5"));
            var enemy = dummy(1, 30);
            session = new CombatSession(
                DEFAULT_CONFIG, registries, new GameRandom(1L), player, encounter(1, 1), Map.of(1, enemy),
                Map.of("a_self", ActivationRestriction.FIRST_ACTION_ONLY, "a_all_enemies", ActivationRestriction.ONCE_PER_TURN)
            );
            session.startCombat();
            ally = session.summonParticipant(CombatSide.PLAYER_SIDE, 2, enemy);
            ally.setCurrentHp(10);
        }

        @Test
        void selfTargetingAppliesToThePlayer() {
            start();

            session.activatePlayerAbility("a_self", null);

            assertEquals(5, session.player().block());
        }

        @Test
        void firstActionOnlyRestrictionRejectsLaterUse() {
            start();
            session.activatePlayerAbility("a_self", null);

            assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("a_self", null));
        }

        @Test
        void targetEnemyRejectsSelfAndAllies() {
            start();

            assertThrows(IllegalArgumentException.class, () -> session.activatePlayerAbility("a_enemy", 0));
            assertThrows(IllegalArgumentException.class, () -> session.activatePlayerAbility("a_enemy", ally.entityId()));
        }

        @Test
        void targetEnemyHitsOnlyTheChosenEnemy() {
            start();

            session.activatePlayerAbility("a_enemy", 1);

            assertEquals(26, session.participant(1).currentHp());
            assertEquals(30, session.participant(2).currentHp());
        }

        @Test
        void allEnemiesHitsEveryEnemy() {
            start();

            session.activatePlayerAbility("a_all_enemies", null);

            assertEquals(26, session.participant(1).currentHp());
            assertEquals(26, session.participant(2).currentHp());
        }

        @Test
        void oncePerTurnRestrictionRejectsSecondUse() {
            start();
            session.activatePlayerAbility("a_all_enemies", null);

            assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("a_all_enemies", null));
        }

        @Test
        void targetAllyRejectsSelfAndAppliesToTheChosenAlly() {
            start();

            assertThrows(IllegalArgumentException.class, () -> session.activatePlayerAbility("a_ally", 0));
            session.activatePlayerAbility("a_ally", ally.entityId());

            assertEquals(16, ally.currentHp());
        }

        @Test
        void allAlliesAppliesToPlayerAndAllies() {
            start();

            session.activatePlayerAbility("a_all_allies", null);

            assertEquals(5, session.player().block());
            assertEquals(5, ally.block());
        }

        @Test
        void playerAbilitiesCanBeReorderedMidCombat() {
            start();

            session.reorderPlayerAbilities(AbilityType.ACTIVE, 0, 2);

            assertEquals("a_self", session.player().activeAbilities().get(2).id());
        }
    }
}

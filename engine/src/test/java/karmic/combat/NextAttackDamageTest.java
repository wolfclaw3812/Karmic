package karmic.combat;

import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.BonusConditionGroup;
import karmic.engine.EngineContracts.ConditionCombinator;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.EffectTargeting;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.PreviousAbilityCondition;
import karmic.engine.EngineContracts.PreviousAbilityConditionType;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.TargetingRule;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.combat.CombatTestSupport.active;
import static karmic.combat.CombatTestSupport.defaultRegistries;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.eventsOf;
import static karmic.combat.CombatTestSupport.hasLingering;
import static karmic.combat.CombatTestSupport.hero;
import static karmic.combat.CombatTestSupport.lingering;
import static karmic.combat.CombatTestSupport.startedDuel;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NextAttackDamageTest {

    private static final String NEXT_ATTACK_DAMAGE = "next_attack_damage";

    @Nested
    class StackTimingWithinOneAbility {
        private static final EffectInvocation ATTACK_3 = EffectInvocation.of("attack", Map.of("amount", 3));
        private static final EffectInvocation GRANT_ONE =
            new EffectInvocation(NEXT_ATTACK_DAMAGE, Map.of("stacks", 1), EffectTargeting.SELF);
        private static final EffectInvocation GRANT_TWO =
            new EffectInvocation(NEXT_ATTACK_DAMAGE, Map.of("stacks", 2), EffectTargeting.SELF);

        private CombatSession session() {
            Ability seed = active("seed", TargetingRule.SELF, GRANT_ONE);
            Ability combo = active("combo", TargetingRule.TARGET_ENEMY, GRANT_TWO, ATTACK_3, GRANT_ONE, ATTACK_3, GRANT_TWO);
            Ability after = active("after", TargetingRule.TARGET_ENEMY, ATTACK_3, GRANT_ONE);
            Ability strike = active("strike", TargetingRule.TARGET_ENEMY, ATTACK_3);
            return startedDuel(hero(50, seed, combo, after, strike), 100);
        }

        private CombatSession sessionAfterSeedAndCombo() {
            CombatSession session = session();
            session.activatePlayerAbility("seed", null);
            session.activatePlayerAbility("combo", 1);
            return session;
        }

        @Test
        void eachHitIsBoostedByTheStacksPresentWhenItResolves() {
            CombatSession session = sessionAfterSeedAndCombo();

            assertEquals(87, session.participant(1).currentHp(), "three stacks boost the first hit and four the second");
        }

        @Test
        void onlyStacksGrantedAfterTheLastHitPersist() {
            CombatSession session = sessionAfterSeedAndCombo();

            assertEquals(2, session.player().lingeringStacks(NEXT_ATTACK_DAMAGE));
            assertTrue(eventsOf(session, CombatPresentationEvent.LingeringEffectStacksChanged.class).stream()
                .anyMatch(event -> event.effectId().equals(NEXT_ATTACK_DAMAGE) && event.stacks() == 2));
        }

        @Test
        void persistedStacksAreConsumedByTheNextAttack() {
            CombatSession session = sessionAfterSeedAndCombo();

            session.activatePlayerAbility("strike", 1);

            assertEquals(82, session.participant(1).currentHp());
            assertTrue(session.player().lingeringEffects().isEmpty());
        }

        @Test
        void stacksFirstGrantedAfterAnAttackSurviveThatAbility() {
            CombatSession session = session();

            session.activatePlayerAbility("after", 1);

            assertEquals(97, session.participant(1).currentHp());
            assertEquals(1, session.player().lingeringStacks(NEXT_ATTACK_DAMAGE),
                "an effect first granted after an attack must survive that ability");
        }

        @Test
        void stacksSurvivingAnAbilityBoostAndExpireOnTheFollowingAttack() {
            CombatSession session = session();
            session.activatePlayerAbility("after", 1);

            session.activatePlayerAbility("strike", 1);

            assertEquals(93, session.participant(1).currentHp());
            assertTrue(session.player().lingeringEffects().isEmpty());
        }
    }

    @Nested
    class AcrossTurnsAndTargets {
        private CombatSession sessionWithTwoBuffsAndAPoke() {
            Ability buff = active("buff", TargetingRule.SELF,
                EffectInvocation.of("apply_lingering", Map.of("lingeringId", NEXT_ATTACK_DAMAGE)));
            Ability poke = active("poke", TargetingRule.TARGET_ENEMY,
                EffectInvocation.of("effect_damage", Map.of("amount", 1)));
            Ability sweep = active("sweep", TargetingRule.ALL_ENEMIES,
                EffectInvocation.of("attack", Map.of("amount", 3)),
                EffectInvocation.of("attack", Map.of("amount", 1)),
                new EffectInvocation("attack", Map.of("amount", 2), null,
                    new BonusConditionGroup(ConditionCombinator.OR, List.of(
                        new PreviousAbilityCondition(PreviousAbilityConditionType.ID_EQUALS, "poke")
                    ))));
            Ability enemyAttack = new Ability("enemy_attack", "Attack", AbilityType.ACTIVE, List.of(QiCostTerm.any(1)),
                Set.of(TargetingRule.TARGET_ENEMY), List.of(EffectInvocation.of("attack", Map.of("amount", 1))));
            EnemyTemplate enemy = new EnemyTemplate(
                1, "Enemy", 60, 100, Map.of(Element.FIRE, 1), 1, List.of(enemyAttack), List.of()
            );
            CombatSession session = startedSession(
                defaultRegistries(), 7, hero(50, buff, poke, sweep), encounter(1, 1), Map.of(1, enemy)
            );
            session.activatePlayerAbility("buff", null);
            session.activatePlayerAbility("buff", null);
            session.activatePlayerAbility("poke", 1);
            return session;
        }

        private CombatSession sessionAfterEnemyTurns() {
            CombatSession session = sessionWithTwoBuffsAndAPoke();
            session.endPlayerTurn();
            session.executeCurrentEnemyTurn();
            session.executeCurrentEnemyTurn();
            return session;
        }

        private CombatSession sessionAfterBoostedSweep() {
            CombatSession session = sessionAfterEnemyTurns();
            session.activatePlayerAbility("sweep", null);
            return session;
        }

        @Test
        void effectDamageNeitherIsBoostedNorConsumesStacks() {
            CombatSession session = sessionWithTwoBuffsAndAPoke();

            assertEquals(59, session.participant(1).currentHp());
            assertEquals(2, session.player().lingeringStacks(NEXT_ATTACK_DAMAGE));
        }

        @Test
        void stacksPersistThroughEnemyTurnsAndDoNotBoostEnemyAttacks() {
            CombatSession session = sessionAfterEnemyTurns();

            assertEquals(48, session.player().currentHp());
            assertEquals(2, session.player().lingeringStacks(NEXT_ATTACK_DAMAGE));
        }

        @Test
        void stacksBoostEveryHitAgainstEveryTargetOfTheAbility() {
            CombatSession session = sessionAfterBoostedSweep();

            assertEquals(47, session.participant(1).currentHp());
            assertEquals(48, session.participant(2).currentHp());
        }

        @Test
        void stacksExpireExactlyOnceAfterTheBoostedAbility() {
            CombatSession session = sessionAfterBoostedSweep();

            assertTrue(session.player().lingeringEffects().isEmpty());
            assertEquals(1, eventsOf(session, CombatPresentationEvent.LingeringEffectExpired.class).stream()
                .filter(event -> event.effectId().equals(NEXT_ATTACK_DAMAGE)).count());
        }

        @Test
        void attacksAfterExpiryDealUnboostedDamage() {
            CombatSession session = sessionAfterBoostedSweep();

            session.activatePlayerAbility("sweep", null);

            assertEquals(43, session.participant(1).currentHp());
            assertEquals(44, session.participant(2).currentHp());
        }
    }

    @Test
    void bonusAddsToBaseDamageBeforeAttackMultipliers() {
        Ability weaken = active("weaken", TargetingRule.TARGET_ENEMY,
            EffectInvocation.of("apply_status", Map.of("statusId", "vulnerable", "stacks", 1)));
        Ability buff = active("buff", TargetingRule.SELF,
            EffectInvocation.of("apply_lingering", Map.of("lingeringId", NEXT_ATTACK_DAMAGE)));
        Ability attack = active("attack", TargetingRule.TARGET_ENEMY,
            EffectInvocation.of("attack", Map.of("amount", 2)));
        CombatSession session = startedDuel(hero(50, weaken, buff, attack), 50);

        session.activatePlayerAbility("weaken", 1);
        session.activatePlayerAbility("buff", null);
        session.activatePlayerAbility("attack", 1);

        // base=2 + next_attack_damage=1 (baseAdd) = 3; * 1.4 (Vulnerable) = 4.2 -> floor 4 -> 50 - 4 = 46
        assertEquals(46, session.participant(1).currentHp());
    }

    @Nested
    class AttacksFromLingeringTriggers {
        private CombatSession sessionAfterRetaliation() {
            var retaliation = lingering("retaliation", CombatEvents.ON_BLOCK_GAINED, (context, payload) -> {
                if (payload instanceof CombatEvents.BlockGainedPayload block
                    && block.targetEntityId() == context.ownerEntityId()) {
                    context.dealAttackDamage(context.ownerEntityId(), 1, 1);
                }
            });
            var defaults = BuiltInCombatEffects.defaultDefinitions();
            EffectRegistries registries = new EffectRegistries();
            registries.initialize(new EffectRegistries.Definitions(
                defaults.immediate(), List.of(BuiltInCombatEffects.nextAttackDamage(), retaliation),
                defaults.status(), defaults.runStart(), defaults.upgradeAndModifier()
            ));
            Ability setup = active("setup", TargetingRule.SELF,
                EffectInvocation.of("apply_lingering", Map.of("lingeringId", NEXT_ATTACK_DAMAGE)),
                EffectInvocation.of("retaliation"));
            Ability defend = active("defend", TargetingRule.SELF, EffectInvocation.of("defend", Map.of("amount", 1)));
            Ability attack = active("attack", TargetingRule.TARGET_ENEMY, EffectInvocation.of("attack", Map.of("amount", 1)));
            CombatSession session = startedSession(
                registries, 7, hero(50, setup, defend, attack), encounter(1), Map.of(1, dummy(1, 50))
            );
            session.activatePlayerAbility("setup", null);
            session.activatePlayerAbility("defend", null);
            return session;
        }

        @Test
        void triggeredAttackIsBoostedWithoutConsumingTheCardBonus() {
            CombatSession session = sessionAfterRetaliation();

            assertEquals(48, session.participant(1).currentHp());
            assertTrue(hasLingering(session.player(), NEXT_ATTACK_DAMAGE));
        }

        @Test
        void nextCardAttackStillConsumesTheBonus() {
            CombatSession session = sessionAfterRetaliation();

            session.activatePlayerAbility("attack", 1);

            assertEquals(46, session.participant(1).currentHp());
            assertFalse(hasLingering(session.player(), NEXT_ATTACK_DAMAGE));
        }
    }
}

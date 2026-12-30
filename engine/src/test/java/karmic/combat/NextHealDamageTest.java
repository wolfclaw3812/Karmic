package karmic.combat;

import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.EffectInvocation;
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

class NextHealDamageTest {

    private static final String NEXT_HEAL_DAMAGE = "next_heal_damage";

    private static Ability heal(String id, TargetingRule rule, int amount) {
        return active(id, rule, EffectInvocation.of("direct_hp", Map.of("amount", amount)));
    }

    /**
     * Ordered script against a 30 HP dummy with the player at 45/50 HP:
     * prep_enemy (3 Block + 2 Vulnerable), stack1, stack2, heal7, heal6, heal_enemy, heal4, heal4.
     */
    @Nested
    class StackConsumption {
        private static final List<String> SCRIPT =
            List.of("prep_enemy", "stack1", "stack2", "heal7", "heal6", "heal_enemy", "heal4", "heal4");

        private CombatSession sessionAfterSteps(int steps) {
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Hero", 45, 50, 100.0, Map.of(), 0,
                List.of(
                    active("stack1", TargetingRule.SELF, EffectInvocation.of(NEXT_HEAL_DAMAGE, Map.of("stacks", 1))),
                    active("stack2", TargetingRule.SELF,
                        EffectInvocation.of("apply_lingering", Map.of("lingeringId", NEXT_HEAL_DAMAGE, "stacks", 2))),
                    heal("heal7", TargetingRule.SELF, 7),
                    heal("heal6", TargetingRule.SELF, 6),
                    heal("heal4", TargetingRule.SELF, 4),
                    heal("heal_enemy", TargetingRule.TARGET_ENEMY, 5),
                    active("prep_enemy", TargetingRule.TARGET_ENEMY,
                        EffectInvocation.of("defend", Map.of("amount", 3)),
                        EffectInvocation.of("apply_status", Map.of("statusId", "vulnerable", "stacks", 2)))
                ),
                List.of()
            );
            CombatSession session = startedDuel(player, 30);
            for (String abilityId : SCRIPT.subList(0, steps)) {
                boolean targetsEnemy = abilityId.equals("prep_enemy") || abilityId.equals("heal_enemy");
                session.activatePlayerAbility(abilityId, targetsEnemy ? 1 : null);
            }
            return session;
        }

        @Test
        void stacksFromInvocationAndApplyLingeringAccumulate() {
            assertEquals(3, sessionAfterSteps(3).player().lingeringStacks(NEXT_HEAL_DAMAGE));
        }

        @Test
        void partialOverhealConsumesOneStackAndDealsBlockableEffectDamageIgnoringVulnerable() {
            CombatSession session = sessionAfterSteps(4);

            // Attempted heal 7 (45 -> 50): 7 effect damage, 3 absorbed by Block, Vulnerable ignored.
            assertEquals(50, session.player().currentHp());
            assertEquals(2, session.player().lingeringStacks(NEXT_HEAL_DAMAGE));
            assertEquals(0, session.participant(1).block());
            assertEquals(26, session.participant(1).currentHp());
        }

        @Test
        void healAtFullHpStillTriggersWithTheAttemptedAmount() {
            CombatSession session = sessionAfterSteps(5);

            assertEquals(1, session.player().lingeringStacks(NEXT_HEAL_DAMAGE));
            assertEquals(20, session.participant(1).currentHp());
        }

        @Test
        void healingAnEnemyDoesNotTriggerThePlayersEffect() {
            CombatSession session = sessionAfterSteps(6);

            assertEquals(1, session.player().lingeringStacks(NEXT_HEAL_DAMAGE));
            assertEquals(25, session.participant(1).currentHp());
        }

        @Test
        void finalStackTriggersThenExpires() {
            CombatSession session = sessionAfterSteps(7);

            assertTrue(session.player().lingeringEffects().isEmpty());
            assertEquals(21, session.participant(1).currentHp());
        }

        @Test
        void healWithoutStacksDealsNoDamage() {
            assertEquals(21, sessionAfterSteps(8).participant(1).currentHp());
        }
    }

    @Nested
    class RandomTargeting {
        /** Three 30 HP enemies; enemy 1 is killed, then three stacked 5-point heals trigger effect damage. */
        private CombatSession run(long seed) {
            CombatSession session = startedSession(defaultRegistries(), seed,
                hero(50,
                    active("stack3", TargetingRule.SELF, EffectInvocation.of(NEXT_HEAL_DAMAGE, Map.of("stacks", 3))),
                    heal("heal5", TargetingRule.SELF, 5),
                    active("kill", TargetingRule.TARGET_ENEMY, EffectInvocation.of("effect_damage", Map.of("amount", 50)))),
                encounter(1, 1, 1), Map.of(1, dummy(1, 30)));
            session.activatePlayerAbility("kill", 1);
            assertFalse(session.participant(1).isAlive());
            session.activatePlayerAbility("stack3", null);
            for (int i = 0; i < 3; i++) {
                session.activatePlayerAbility("heal5", null);
            }
            return session;
        }

        @Test
        void damageOnlyTargetsLivingEnemies() {
            CombatSession session = run(42L);

            assertEquals(0, session.participant(1).currentHp());
            int totalDamage = (30 - session.participant(2).currentHp()) + (30 - session.participant(3).currentHp());
            assertEquals(15, totalDamage);
        }

        @Test
        void sameSeedSelectsTheSameTargets() {
            CombatSession first = run(42L);
            CombatSession second = run(42L);

            assertEquals(first.participant(2).currentHp(), second.participant(2).currentHp());
            assertEquals(first.participant(3).currentHp(), second.participant(3).currentHp());
        }
    }
}

package karmic.combat;

import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.BonusConditionGroup;
import karmic.engine.EngineContracts.ConditionCombinator;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.EffectTargeting;
import karmic.engine.EngineContracts.HybridChildEffect;
import karmic.engine.EngineContracts.HybridChildTargeting;
import karmic.engine.EngineContracts.HybridLingeringDefinition;
import karmic.engine.EngineContracts.HybridScalingMode;
import karmic.engine.EngineContracts.HybridStackLossRule;
import karmic.engine.EngineContracts.PreviousAbilityCondition;
import karmic.engine.EngineContracts.PreviousAbilityConditionType;
import karmic.engine.EngineContracts.SelfHasLingeringCondition;
import karmic.engine.EngineContracts.TargetingRule;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static karmic.combat.CombatTestSupport.active;
import static karmic.combat.CombatTestSupport.activeWithEffectIds;
import static karmic.combat.CombatTestSupport.defaultRegistries;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.hero;
import static karmic.combat.CombatTestSupport.passive;
import static karmic.combat.CombatTestSupport.passiveWithEffectIds;
import static karmic.combat.CombatTestSupport.registries;
import static karmic.combat.CombatTestSupport.startedDuel;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatusAndLingeringEffectTest {

    @Nested
    class ReviveAndStackCap {
        private CombatSession session() {
            CombatEffects.CombatLingeringEffect phoenixRevive = new CombatEffects.CombatLingeringEffect() {
                @Override
                public String id() {
                    return "phoenix_revive";
                }

                @Override
                public String triggerEvent() {
                    return "ON_REVIVE";
                }

                @Override
                public Integer initialCharges() {
                    return 1;
                }

                @Override
                public boolean canRevive(CombatParticipant owner, int stacks) {
                    return true;
                }

                @Override
                public int reviveHp(CombatParticipant owner, int stacks) {
                    return 25;
                }

                @Override
                public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                }
            };
            EffectRegistries registries = registries(
                List.of(
                    BuiltInCombatEffects.directHpChange("lethal_self", -200),
                    BuiltInCombatEffects.applyStatus("huge_poison", "poison", 70000)
                ),
                List.of(phoenixRevive),
                List.of(BuiltInCombatEffects.poisonStatus())
            );
            return startedSession(registries, 5L,
                hero(100,
                    List.of(activeWithEffectIds("a_lethal", TargetingRule.SELF, "lethal_self"),
                        activeWithEffectIds("a_poison", TargetingRule.TARGET_ENEMY, "huge_poison")),
                    List.of(passiveWithEffectIds("p_revive", "phoenix_revive"))),
                encounter(1), Map.of(1, dummy(1, 100)));
        }

        @Test
        void statusStacksCapAtConfiguredMaximum() {
            CombatSession session = session();

            session.activatePlayerAbility("a_poison", 1);

            assertEquals(65535, session.participant(1).status("poison").stacks());
        }

        @Test
        void reviveEffectPreventsDefeatAndRestoresReviveHp() {
            CombatSession session = session();

            session.activatePlayerAbility("a_lethal", null);

            assertEquals(CombatOutcome.ONGOING, session.outcome());
            assertTrue(session.player().isAlive());
            assertEquals(25, session.player().currentHp());
        }

        @Test
        void reviveChargeIsSpentSoTheNextLethalHitDefeats() {
            CombatSession session = session();
            session.activatePlayerAbility("a_lethal", null);

            session.activatePlayerAbility("a_lethal", null);

            assertEquals(CombatOutcome.DEFEAT, session.outcome());
            assertFalse(session.player().isAlive());
        }
    }

    @Nested
    class TransferRandomDebuff {
        /** Player holds Poison, Strength and next_attack_damage, then transfers a debuff while targeting enemy 2. */
        private CombatSession sessionAfterTransfer() {
            Ability setup = active("setup", TargetingRule.SELF,
                EffectInvocation.of("apply_status", Map.of("statusId", "poison", "stacks", 2)),
                EffectInvocation.of("apply_status", Map.of("statusId", "strength", "stacks", 3)),
                EffectInvocation.of("apply_lingering", Map.of("lingeringId", "next_attack_damage", "stacks", 2)));
            Ability cleanse = active("cleanse", TargetingRule.TARGET_ENEMY,
                new EffectInvocation("transfer_random_debuff", Map.of("stacks", 2), EffectTargeting.SELF));
            CombatSession session = startedSession(defaultRegistries(), 12L, hero(100, setup, cleanse),
                encounter(1, 1), Map.of(1, dummy(1, 100)));
            session.activatePlayerAbility("setup", null);
            session.activatePlayerAbility("cleanse", 2);
            return session;
        }

        @Test
        void negativeStatusIsRemovedFromTheCaster() {
            assertNull(sessionAfterTransfer().player().status("poison"));
        }

        @Test
        void positiveStatusesAndLingeringEffectsAreNotTransferred() {
            CombatSession session = sessionAfterTransfer();

            assertEquals(3, session.player().status("strength").stacks());
            assertEquals(2, session.player().lingeringStacks("next_attack_damage"));
        }

        @Test
        void debuffMovesToTheAbilitysEnemyTarget() {
            CombatSession session = sessionAfterTransfer();

            assertEquals(2, session.participant(2).status("poison").stacks());
            assertNull(session.participant(1).status("poison"));
        }
    }

    @Nested
    class InlineHybridLingering {
        /** Burn applied twice (merging to 4 stacks), then the player's turn ends. */
        private CombatSession sessionAfterTurnEnd() {
            HybridLingeringDefinition turnEndBurn = new HybridLingeringDefinition(
                CombatEvents.ON_TURN_END, 2, HybridScalingMode.PER_STACK, HybridStackLossRule.onTrigger(1),
                List.of(new HybridChildEffect("effect_damage", Map.of("amount", 3), HybridChildTargeting.ALL_ENEMIES))
            );
            HybridLingeringDefinition onAnyDefeat = new HybridLingeringDefinition(
                CombatEvents.ON_ANY_PARTICIPANT_DEFEATED, 1, HybridScalingMode.FIXED, HybridStackLossRule.none(),
                List.of(new HybridChildEffect("defend", Map.of("amount", 5), HybridChildTargeting.SELF,
                    new BonusConditionGroup(ConditionCombinator.AND, List.of(
                        new PreviousAbilityCondition(PreviousAbilityConditionType.ID_CONTAINS, "fire"),
                        new PreviousAbilityCondition(PreviousAbilityConditionType.ID_NOT_CONTAINS, "basic")
                    ))))
            );
            var player = hero(100,
                List.of(active("apply_burn", TargetingRule.SELF, EffectInvocation.hybrid(turnEndBurn, null, null)),
                    active("fire_finisher", TargetingRule.TARGET_ENEMY, EffectInvocation.of("attack", Map.of("amount", 10)))),
                List.of(passive("p_defeat", EffectInvocation.hybrid(onAnyDefeat, null, null))));
            CombatSession session = startedSession(defaultRegistries(), 13L, player, encounter(1, 2),
                Map.of(1, dummy(1, 10), 2, dummy(2, 100)));
            session.activatePlayerAbility("apply_burn", null);
            session.activatePlayerAbility("apply_burn", null);
            session.endPlayerTurn();
            return session;
        }

        @Test
        void perStackChildEffectScalesWithMergedStacks() {
            CombatSession session = sessionAfterTurnEnd();

            // 4 stacks * 3 = 12 effect damage to every enemy.
            assertFalse(session.participant(1).isAlive());
            assertEquals(88, session.participant(2).currentHp());
        }

        @Test
        void stackLossAppliesAfterTheTriggerResolves() {
            CombatSession session = sessionAfterTurnEnd();

            int burnStacks = session.player().lingeringEffects().stream()
                .filter(effect -> effect.triggerEvent().equals(CombatEvents.ON_TURN_END))
                .findFirst().orElseThrow().stacks();
            assertEquals(3, burnStacks);
        }

        @Test
        void anyParticipantDefeatedChildIsSkippedWhenItsBonusConditionsFail() {
            // The previous ability is "apply_burn" (no "fire"), so the defeat-triggered defend does not run.
            assertEquals(0, sessionAfterTurnEnd().player().block());
        }
    }

    @Nested
    class AttackToDrainAndLiveBonusConditions {
        private CombatSession session() {
            HybridLingeringDefinition drainMaxHpAura = new HybridLingeringDefinition(
                CombatEvents.ON_HP_DRAINED, 1, HybridScalingMode.FIXED, HybridStackLossRule.none(),
                List.of(new HybridChildEffect("scaled_effect",
                    Map.of("effect", "modify_max_hp", "source", "SELF", "metric", "EVENT_AMOUNT", "percent", -100),
                    HybridChildTargeting.EVENT_TARGET))
            );
            Ability fireCreation = active("fire_creation", TargetingRule.TARGET_ENEMY,
                EffectInvocation.hybrid(drainMaxHpAura, EffectTargeting.SELF, null),
                new EffectInvocation("apply_status", Map.of("statusId", "strength", "stacks", 3), EffectTargeting.SELF),
                new EffectInvocation("apply_lingering", Map.of("lingeringId", "attack_to_drain", "stacks", 1), EffectTargeting.SELF),
                EffectInvocation.of("attack", Map.of("amount", 7)));
            BonusConditionGroup needTwoFerocity = new BonusConditionGroup(ConditionCombinator.OR,
                List.of(new SelfHasLingeringCondition("ferocity", 2)));
            Ability bodySpell = active("body_spell", TargetingRule.TARGET_ENEMY,
                new EffectInvocation("apply_status", Map.of("statusId", "poison", "stacks", 5), null, needTwoFerocity),
                new EffectInvocation("trigger_turn_effects", Map.of("phase", "TURN_START", "statusId", "poison"), null, needTwoFerocity),
                new EffectInvocation("remove_lingering", Map.of("lingeringId", "ferocity", "stacks", 2), EffectTargeting.SELF, needTwoFerocity));
            Ability gainFerocity = active("gain_ferocity", TargetingRule.SELF,
                EffectInvocation.of("apply_lingering", Map.of("lingeringId", "ferocity", "stacks", 2)));
            return startedDuel(hero(50, fireCreation, bodySpell, gainFerocity), 60);
        }

        /** Enemy has 20 Block; attack_to_drain converts the (7 + 3 Strength) attack into a 10 HP drain. */
        private CombatSession sessionAfterDrain() {
            CombatSession session = session();
            session.participant(1).setBlock(20);
            session.activatePlayerAbility("fire_creation", 1);
            return session;
        }

        @Test
        void attackToDrainConvertsAttackIntoHpDrainIgnoringBlockAndIsConsumed() {
            CombatSession session = sessionAfterDrain();

            assertEquals(20, session.participant(1).block());
            assertEquals(50, session.participant(1).currentHp());
            assertEquals(0, session.player().lingeringStacks("attack_to_drain"));
        }

        @Test
        void hpDrainedEventCanReduceTheDrainedTargetsMaxHp() {
            assertEquals(50, sessionAfterDrain().participant(1).maxHp());
        }

        @Test
        void gatedEffectsAreSkippedWithoutTheRequiredLingeringStacks() {
            CombatSession session = sessionAfterDrain();

            session.activatePlayerAbility("body_spell", 1);

            assertEquals(0, session.participant(1).statusStacks("poison"));
            assertEquals(50, session.participant(1).currentHp());
        }

        @Test
        void gatedEffectsApplyTickAndSpendWhenConditionHolds() {
            CombatSession session = sessionAfterDrain();
            session.activatePlayerAbility("gain_ferocity", null);

            session.activatePlayerAbility("body_spell", 1);

            // 5 Poison applied and immediately ticked (bypassing Block), and 2 Ferocity spent.
            assertEquals(0, session.player().lingeringStacks("ferocity"));
            assertEquals(5, session.participant(1).statusStacks("poison"));
            assertEquals(45, session.participant(1).currentHp());
        }
    }
}

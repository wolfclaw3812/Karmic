package karmic.combat;

import karmic.combat.CombatEvents.DamagePayload;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.LingeringEffectDefinition;
import karmic.engine.EngineContracts.TargetingRule;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static karmic.combat.CombatTestSupport.activeWithEffectIds;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.hero;
import static karmic.combat.CombatTestSupport.passiveWithEffectIds;
import static karmic.combat.CombatTestSupport.registries;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LingeringTriggerGuardTest {

    private static CombatSession strikeOnceWith(LingeringEffectDefinition... lingering) {
        List<String> ids = new ArrayList<>();
        for (LingeringEffectDefinition definition : lingering) {
            ids.add(definition.id());
        }
        EffectRegistries registries = registries(
            List.of(BuiltInCombatEffects.attack("atk_1", 1.0)), List.of(lingering), List.of()
        );
        CombatSession session = startedSession(registries, 1L,
            hero(100,
                List.of(activeWithEffectIds("a_atk1", TargetingRule.TARGET_ENEMY, "atk_1")),
                List.of(passiveWithEffectIds("p_lingering", ids.toArray(String[]::new)))),
            encounter(1), Map.of(1, dummy(1, 200)));
        session.activatePlayerAbility("a_atk1", 1);
        return session;
    }

    @Nested
    class SelfTriggerGuard {
        private final AtomicInteger selfEffectHits = new AtomicInteger();

        /** ON_DAMAGE_DEALT effect with 3 charges whose trigger deals damage again (which would re-trigger itself). */
        private CombatSession strikeWithSelfEcho() {
            return strikeOnceWith(new CombatEffects.CombatLingeringEffect() {
                @Override
                public String id() {
                    return "self_echo";
                }

                @Override
                public String triggerEvent() {
                    return CombatEvents.ON_DAMAGE_DEALT;
                }

                @Override
                public Integer initialCharges() {
                    return 3;
                }

                @Override
                public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                    selfEffectHits.incrementAndGet();
                    context.dealEffectDamage(context.ownerEntityId(), 1, 1.0);
                }
            });
        }

        @Test
        void preventsRecursiveSelfActivation() {
            strikeWithSelfEcho();

            assertEquals(1, selfEffectHits.get(), "Self-trigger guard must prevent recursive self-activation");
        }

        @Test
        void cancelledSelfTriggerDoesNotConsumeACharge() {
            CombatSession session = strikeWithSelfEcho();

            assertEquals(2, session.player().lingeringEffects().get(0).remainingCharges(),
                "Cancelled self-trigger must not consume an extra charge (3 -> 2)");
        }
    }

    @Nested
    class CrossEffectChainDepth {
        private final List<Integer> triggeredDepths = new ArrayList<>();

        /** 12 single-charge effects where chain_n reacts only to damage n and deals damage n + 1. */
        private CombatSession strikeWithTwelveLinkChain() {
            LingeringEffectDefinition[] chain = new LingeringEffectDefinition[12];
            for (int i = 1; i <= 12; i++) {
                final int step = i;
                chain[i - 1] = new CombatEffects.CombatLingeringEffect() {
                    @Override
                    public String id() {
                        return "chain_" + step;
                    }

                    @Override
                    public String triggerEvent() {
                        return CombatEvents.ON_DAMAGE_DEALT;
                    }

                    @Override
                    public Integer initialCharges() {
                        return 1;
                    }

                    @Override
                    public boolean testCondition(CombatEffects.CombatTriggerView view, Object payload) {
                        return payload instanceof DamagePayload damage && damage.amount() == step;
                    }

                    @Override
                    public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                        triggeredDepths.add(context.depth());
                        context.dealEffectDamage(context.ownerEntityId(), 1, step + 1);
                    }
                };
            }
            return strikeOnceWith(chain);
        }

        @Test
        void chainStopsAtMaximumNestedDepth() {
            strikeWithTwelveLinkChain();

            assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), triggeredDepths,
                "Cross-effect chain must terminate strictly at depth 10");
        }

        @Test
        void effectsCancelledByTheDepthLimitKeepTheirCharges() {
            CombatSession session = strikeWithTwelveLinkChain();

            assertEquals(2, session.player().lingeringEffects().size());
            assertTrue(session.player().lingeringEffects().stream().allMatch(effect -> effect.remainingCharges() == 1));
        }
    }
}

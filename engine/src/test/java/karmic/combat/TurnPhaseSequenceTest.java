package karmic.combat;

import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.TargetingRule;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static karmic.combat.CombatTestSupport.activeWithEffectIds;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.hero;
import static karmic.combat.CombatTestSupport.indexOf;
import static karmic.combat.CombatTestSupport.indexOfLingeringTrigger;
import static karmic.combat.CombatTestSupport.lingering;
import static karmic.combat.CombatTestSupport.passiveWithEffectIds;
import static karmic.combat.CombatTestSupport.registries;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TurnPhaseSequenceTest {

    @Nested
    class TurnStart {
        private final List<String> observedOrder = new ArrayList<>();
        private final AtomicInteger damageTakenCount = new AtomicInteger();
        private final AtomicInteger damageDealtCount = new AtomicInteger();
        private CombatSession session;
        private List<CombatPresentationEvent> turnStartEvents;

        /** Player ends turn 1 with 57 Block and 3 Poison at 50 HP; turn 2 starts on the player again (Speed 100 vs 10). */
        private void startSecondPlayerTurn() {
            EffectRegistries registries = registries(
                List.of(
                    BuiltInCombatEffects.defend("defend_57", 57),
                    BuiltInCombatEffects.applyStatus("apply_poison_3", "poison", 3)
                ),
                List.of(
                    lingering("track_damage_taken", CombatEvents.ON_DAMAGE_TAKEN, (context, payload) -> {
                        damageTakenCount.incrementAndGet();
                        observedOrder.add("ON_DAMAGE_TAKEN");
                    }),
                    lingering("track_damage_dealt", CombatEvents.ON_DAMAGE_DEALT, (context, payload) -> {
                        damageDealtCount.incrementAndGet();
                        observedOrder.add("ON_DAMAGE_DEALT");
                    }),
                    lingering("turn_start_ping", CombatEvents.ON_TURN_START,
                        (context, payload) -> observedOrder.add("ON_TURN_START_LINGERING"))
                ),
                List.of(BuiltInCombatEffects.poisonStatus())
            );
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Hero", 50, 50, 100.0, Map.of(Element.FIRE, 10), 2,
                List.of(
                    activeWithEffectIds("a_defend", TargetingRule.SELF, "defend_57"),
                    activeWithEffectIds("a_poison", TargetingRule.SELF, "apply_poison_3")
                ),
                List.of(passiveWithEffectIds("p_setup", "track_damage_taken", "track_damage_dealt", "turn_start_ping"))
            );
            session = startedSession(registries, 7L, player, encounter(1), Map.of(1, dummy(1, 50)));
            session.activatePlayerAbility("a_defend", null);
            session.activatePlayerAbility("a_poison", null);
            observedOrder.clear();
            damageTakenCount.set(0);
            damageDealtCount.set(0);
            session.drainPresentationEvents();

            session.endPlayerTurn();
            turnStartEvents = session.drainPresentationEvents();
        }

        @Test
        void poisonDamageBypassesBlock() {
            startSecondPlayerTurn();

            assertEquals(47, session.player().currentHp());
        }

        @Test
        void excessBlockAboveCurrentHpIsHalved() {
            startSecondPlayerTurn();

            // HP drops from 50 -> 47 via Poison; excess Block (57 - 47 = 10) halves to 5 -> 52 Block.
            assertEquals(52, session.player().block());
        }

        @Test
        void qiIsDrawn() {
            startSecondPlayerTurn();

            assertEquals(2, session.player().qiPool().amount(Element.FIRE));
        }

        @Test
        void poisonFiresDamageTakenButNotDamageDealt() {
            startSecondPlayerTurn();

            assertEquals(1, damageTakenCount.get());
            assertEquals(0, damageDealtCount.get());
        }

        @Test
        void poisonListenersRunBeforeTurnStartLingeringEffects() {
            startSecondPlayerTurn();

            assertEquals(List.of("ON_DAMAGE_TAKEN", "ON_TURN_START_LINGERING"), observedOrder);
        }

        @Test
        void presentationEventsFollowPoisonBlockQiThenLingeringOrder() {
            startSecondPlayerTurn();

            int statusTrigger = indexOf(turnStartEvents, CombatPresentationEvent.StatusTriggered.class);
            int damage = indexOf(turnStartEvents, CombatPresentationEvent.DamageApplied.class);
            int damageTakenLingering = indexOfLingeringTrigger(turnStartEvents, "track_damage_taken");
            int blockHalved = indexOf(turnStartEvents, CombatPresentationEvent.BlockHalved.class);
            int qiDrawn = indexOf(turnStartEvents, CombatPresentationEvent.QiDrawn.class);
            int turnStartLingering = indexOfLingeringTrigger(turnStartEvents, "turn_start_ping");

            assertTrue(statusTrigger >= 0 && statusTrigger < damage);
            assertTrue(damage < damageTakenLingering);
            assertTrue(damageTakenLingering < blockHalved);
            assertTrue(blockHalved < qiDrawn);
            assertTrue(qiDrawn < turnStartLingering);
        }
    }

    @Nested
    class TurnStartBlockDecay {

        private CombatSession runTurnStartWithBlock(int hp, int block, int poisonStacks, Double decayMultiplierOverride,
                                                    List<Integer> observedBlockLost,
                                                    List<CombatPresentationEvent> capturedEvents) {
            List<CombatEffects.CombatImmediateEffect> immediates = new ArrayList<>();
            immediates.add(BuiltInCombatEffects.defend("defend_amount", block));
            if (poisonStacks > 0) {
                immediates.add(BuiltInCombatEffects.applyStatus("apply_poison", "poison", poisonStacks));
            }
            List<CombatEffects.CombatLingeringEffect> lingerings = new ArrayList<>();
            lingerings.add(lingering("track_block_lost", CombatEvents.ON_BLOCK_LOST, (context, payload) -> {
                if (payload instanceof CombatEvents.BlockLostPayload lost) {
                    observedBlockLost.add(lost.amount());
                }
            }));
            List<String> passiveEffectIds = new ArrayList<>(List.of("track_block_lost"));
            if (decayMultiplierOverride != null) {
                lingerings.add(new CombatEffects.CombatLingeringEffect() {
                    @Override
                    public String id() {
                        return "decay_override";
                    }

                    @Override
                    public String triggerEvent() {
                        return CombatEvents.ON_TURN_START;
                    }

                    @Override
                    public Double blockDecayMultiplier(CombatParticipant owner, int stacks) {
                        return decayMultiplierOverride;
                    }

                    @Override
                    public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                    }
                });
                passiveEffectIds.add("decay_override");
            }
            EffectRegistries registries = registries(
                immediates,
                lingerings,
                List.of(BuiltInCombatEffects.poisonStatus())
            );
            List<karmic.engine.EngineContracts.Ability> actives = new ArrayList<>();
            actives.add(activeWithEffectIds("a_defend", TargetingRule.SELF, "defend_amount"));
            if (poisonStacks > 0) {
                actives.add(activeWithEffectIds("a_poison", TargetingRule.SELF, "apply_poison"));
            }
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Hero", hp, hp, 100.0, Map.of(Element.FIRE, 10), 2,
                actives,
                List.of(passiveWithEffectIds("p_setup", passiveEffectIds.toArray(String[]::new)))
            );
            CombatSession session = startedSession(registries, 11L, player, encounter(1), Map.of(1, dummy(1, 50)));
            session.activatePlayerAbility("a_defend", null);
            if (poisonStacks > 0) {
                session.activatePlayerAbility("a_poison", null);
            }
            observedBlockLost.clear();
            session.drainPresentationEvents();

            session.endPlayerTurn();
            capturedEvents.addAll(session.drainPresentationEvents());
            return session;
        }

        @Test
        void blockBelowOrEqualToCurrentHpDoesNotDecay() {
            List<Integer> lostBelow = new ArrayList<>();
            List<CombatPresentationEvent> eventsBelow = new ArrayList<>();
            CombatSession below = runTurnStartWithBlock(50, 30, 0, null, lostBelow, eventsBelow);
            assertEquals(30, below.player().block());
            assertEquals(List.of(), lostBelow);
            assertEquals(-1, indexOf(eventsBelow, CombatPresentationEvent.BlockHalved.class));

            List<Integer> lostEqual = new ArrayList<>();
            List<CombatPresentationEvent> eventsEqual = new ArrayList<>();
            CombatSession equal = runTurnStartWithBlock(50, 50, 0, null, lostEqual, eventsEqual);
            assertEquals(50, equal.player().block());
            assertEquals(List.of(), lostEqual);
            assertEquals(-1, indexOf(eventsEqual, CombatPresentationEvent.BlockHalved.class));
        }

        @Test
        void poisonDroppingHpBelowBlockDecaysOnlyNewExcess() {
            List<Integer> lost = new ArrayList<>();
            List<CombatPresentationEvent> events = new ArrayList<>();
            CombatSession session = runTurnStartWithBlock(50, 50, 3, null, lost, events);

            // Poison lowers HP 50 -> 47, creating 3 excess Block; floor(3 * 0.5) = 1 -> 48 Block (2 lost).
            assertEquals(47, session.player().currentHp());
            assertEquals(48, session.player().block());
            assertEquals(List.of(2), lost);
            assertTrue(indexOf(events, CombatPresentationEvent.BlockHalved.class) >= 0);
        }

        @Test
        void blockDecayMultiplierOverrideAppliesOnlyToExcessAboveCurrentHp() {
            List<Integer> lostZero = new ArrayList<>();
            List<CombatPresentationEvent> eventsZero = new ArrayList<>();
            CombatSession zero = runTurnStartWithBlock(50, 57, 0, 0.0, lostZero, eventsZero);
            assertEquals(50, zero.player().block());
            assertEquals(List.of(7), lostZero);
            assertTrue(indexOf(eventsZero, CombatPresentationEvent.BlockHalved.class) >= 0);

            List<Integer> lostOne = new ArrayList<>();
            List<CombatPresentationEvent> eventsOne = new ArrayList<>();
            CombatSession one = runTurnStartWithBlock(50, 57, 0, 1.0, lostOne, eventsOne);
            assertEquals(57, one.player().block());
            assertEquals(List.of(), lostOne);
            assertEquals(-1, indexOf(eventsOne, CombatPresentationEvent.BlockHalved.class));
        }
    }

    @Nested
    class TurnEnd {
        private final AtomicInteger turnEndTriggers = new AtomicInteger();

        /** Player gains 3 FIRE, 4 WATER and 2 Vulnerable with a 1-turn FIRE-preserving lingering effect, then ends turn. */
        private CombatSession endTurnAfterSetup() {
            CombatEffects.CombatLingeringEffect preserveFireOneTurn = new CombatEffects.CombatLingeringEffect() {
                @Override
                public String id() {
                    return "preserve_fire_1t";
                }

                @Override
                public String triggerEvent() {
                    return CombatEvents.ON_TURN_END;
                }

                @Override
                public Integer initialTurns() {
                    return 1;
                }

                @Override
                public Set<Element> preservedQiElements(CombatParticipant owner, int stacks) {
                    return Set.of(Element.FIRE);
                }

                @Override
                public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                    if (payload instanceof CombatEvents.TurnPayload turn && turn.actorEntityId() == context.ownerEntityId()) {
                        turnEndTriggers.incrementAndGet();
                    }
                }
            };
            EffectRegistries registries = registries(
                List.of(
                    BuiltInCombatEffects.gainQi("gain_fire", Element.FIRE, 3),
                    BuiltInCombatEffects.gainQi("gain_water", Element.WATER, 4),
                    BuiltInCombatEffects.applyStatus("apply_vuln_2", "vulnerable", 2)
                ),
                List.of(preserveFireOneTurn),
                List.of(BuiltInCombatEffects.vulnerableStatus())
            );
            CombatSession session = startedSession(registries, 3L,
                hero(100,
                    List.of(activeWithEffectIds("a_setup", TargetingRule.SELF, "gain_fire", "gain_water", "apply_vuln_2")),
                    List.of(passiveWithEffectIds("p_preserve", "preserve_fire_1t"))),
                encounter(1), Map.of(1, dummy(1, 100)));
            session.activatePlayerAbility("a_setup", null);
            session.endPlayerTurn();
            return session;
        }

        @Test
        void preservedQiElementIsKept() {
            assertEquals(3, endTurnAfterSetup().player().qiPool().amount(Element.FIRE));
        }

        @Test
        void unpreservedQiIsDiscarded() {
            assertEquals(0, endTurnAfterSetup().player().qiPool().amount(Element.WATER));
        }

        @Test
        void vulnerableDecaysByOneStack() {
            assertEquals(1, endTurnAfterSetup().player().status("vulnerable").stacks());
        }

        @Test
        void oneTurnLingeringEffectTriggersOnceThenExpires() {
            CombatSession session = endTurnAfterSetup();

            assertEquals(1, turnEndTriggers.get());
            assertTrue(session.player().lingeringEffects().isEmpty(), "1-turn lingering effect must expire after turn-end trigger");
        }
    }

    @Nested
    class DrawQiAndLethalTurnEnd {
        private final AtomicInteger qiDrawnCount = new AtomicInteger();
        private final AtomicInteger qiGainedCount = new AtomicInteger();

        private CombatSession session() {
            EffectRegistries registries = registries(
                List.of(BuiltInCombatEffects.drawQi("draw_2", 2)),
                List.of(
                    lingering("watch_drawn", CombatEvents.ON_QI_DRAWN, (context, payload) -> qiDrawnCount.incrementAndGet()),
                    lingering("watch_gained", CombatEvents.ON_QI_GAINED, (context, payload) -> qiGainedCount.incrementAndGet()),
                    lingering("turn_end_finisher", CombatEvents.ON_TURN_END,
                        (context, payload) -> context.dealEffectDamage(context.ownerEntityId(), 1, 999.0))
                ),
                List.of()
            );
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Hero", 100, 100, 100.0, Map.of(Element.FIRE, 10), 0,
                List.of(activeWithEffectIds("a_draw", TargetingRule.SELF, "draw_2")),
                List.of(passiveWithEffectIds("p_all", "watch_drawn", "watch_gained", "turn_end_finisher"))
            );
            return startedSession(registries, 12L, player, encounter(1), Map.of(1, dummy(1, 20)));
        }

        @Test
        void drawQiBelowCapFiresQiDrawnAndQiGained() {
            CombatSession session = session();

            session.activatePlayerAbility("a_draw", null);

            assertEquals(1, qiDrawnCount.get());
            assertEquals(1, qiGainedCount.get());
        }

        @Test
        void drawQiAtCapFiresQiDrawnButNotQiGained() {
            CombatSession session = session();
            session.player().qiPool().gain(Element.FIRE, 1024);

            session.activatePlayerAbility("a_draw", null);

            assertEquals(1, qiDrawnCount.get());
            assertEquals(0, qiGainedCount.get(), "Draw Qi at cap must not fire ON_QI_GAINED");
        }

        @Test
        void lethalTurnEndEffectEndsCombatWithCombatEndedAsFinalEvent() {
            CombatSession session = session();

            session.endPlayerTurn();

            assertEquals(CombatOutcome.VICTORY, session.outcome());
            List<CombatPresentationEvent> events = session.presentationEvents();
            assertInstanceOf(CombatPresentationEvent.CombatEnded.class, events.get(events.size() - 1));
        }
    }
}

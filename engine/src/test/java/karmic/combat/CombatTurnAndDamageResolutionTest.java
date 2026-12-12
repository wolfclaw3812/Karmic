package karmic.combat;

import karmic.combat.CombatEffects.CombatLingeringEffect;
import karmic.combat.CombatEvents.DamageKind;
import karmic.combat.CombatEvents.DamagePayload;
import karmic.combat.CombatEvents.ModifierCalcPayload;
import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class CombatTurnAndDamageResolutionTest {

    private static final CombatConfig DEFAULT_CONFIG = new CombatConfig(10, 10, 1024, 65535);

    @Test
    void turnStartSequenceExecutesPoisonBlockHalveQiDrawAndTurnStartLingeringInExactOrder() {
        List<String> observedOrder = new ArrayList<>();
        AtomicInteger onDamageTakenCount = new AtomicInteger();
        AtomicInteger onDamageDealtCount = new AtomicInteger();

        CombatLingeringEffect damageTakenListener = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "track_damage_taken";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_DAMAGE_TAKEN;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                onDamageTakenCount.incrementAndGet();
                observedOrder.add("ON_DAMAGE_TAKEN");
            }
        };

        CombatLingeringEffect damageDealtListener = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "track_damage_dealt";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_DAMAGE_DEALT;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                onDamageDealtCount.incrementAndGet();
                observedOrder.add("ON_DAMAGE_DEALT");
            }
        };

        CombatLingeringEffect turnStartBuff = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "turn_start_ping";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_TURN_START;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                observedOrder.add("ON_TURN_START_LINGERING");
            }
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(
                BuiltInCombatEffects.defend("defend_10", 10),
                BuiltInCombatEffects.applyStatus("apply_poison_3", "poison", 3)
            ),
            List.of(damageTakenListener, damageDealtListener, turnStartBuff),
            List.of(BuiltInCombatEffects.poisonStatus()),
            List.of(),
            List.of()
        ));

        Ability passives = new Ability(
            "p_setup", "Setup", AbilityType.PASSIVE, 0, Set.of(TargetingRule.SELF),
            List.of("track_damage_taken", "track_damage_dealt", "turn_start_ping")
        );
        Ability defend10 = new Ability(
            "a_defend", "Defend 10", AbilityType.ACTIVE, 0, Set.of(TargetingRule.SELF), List.of("defend_10")
        );
        Ability selfPoison = new Ability(
            "a_poison", "Self Poison", AbilityType.ACTIVE, 0, Set.of(TargetingRule.SELF), List.of("apply_poison_3")
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100.0, Map.of(Element.FIRE, 10), 2, List.of(defend10, selfPoison), List.of(passives)
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Target", 50, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Upkeep Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(7L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        // Turn 1: give player 10 Block and 3 Poison, then end turn so Turn 2 starts on player again.
        session.activatePlayerAbility("a_defend", null);
        session.activatePlayerAbility("a_poison", null);
        assertEquals(10, session.player().block());
        assertEquals(50, session.player().currentHp());

        observedOrder.clear();
        onDamageTakenCount.set(0);
        onDamageDealtCount.set(0);
        session.drainPresentationEvents();

        session.endPlayerTurn();

        // Turn 2 starts on player (Speed 100 vs 10):
        // 1) Poison deals 3 HP damage bypassing Block (50 -> 47), firing ON_DAMAGE_TAKEN only (not ON_DAMAGE_DEALT)
        // 2) Block halves 10 -> 5
        // 3) Qi drawn (2 FIRE)
        // 4) ON_TURN_START lingering effect runs
        assertEquals(47, session.player().currentHp());
        assertEquals(5, session.player().block());
        assertEquals(2, session.player().qiPool().amount(Element.FIRE));
        assertEquals(1, onDamageTakenCount.get());
        assertEquals(0, onDamageDealtCount.get());
        assertEquals(List.of("ON_DAMAGE_TAKEN", "ON_TURN_START_LINGERING"), observedOrder);

        // Verify exact presentation event ordering within Turn 2 start.
        List<CombatPresentationEvent> turn2Events = session.drainPresentationEvents();
        int idxStatusTrigger = indexOf(turn2Events, CombatPresentationEvent.StatusTriggered.class);
        int idxDamage = indexOf(turn2Events, CombatPresentationEvent.DamageApplied.class);
        int idxDamageTakenLingering = indexOfLingering(turn2Events, "track_damage_taken");
        int idxBlockHalved = indexOf(turn2Events, CombatPresentationEvent.BlockHalved.class);
        int idxQiDrawn = indexOf(turn2Events, CombatPresentationEvent.QiDrawn.class);
        int idxTurnStartLingering = indexOfLingering(turn2Events, "turn_start_ping");

        assertTrue(idxStatusTrigger >= 0 && idxStatusTrigger < idxDamage);
        assertTrue(idxDamage < idxDamageTakenLingering);
        assertTrue(idxDamageTakenLingering < idxBlockHalved);
        assertTrue(idxBlockHalved < idxQiDrawn);
        assertTrue(idxQiDrawn < idxTurnStartLingering);
    }

    @Test
    void threeZoneAttackMathWithVulnerablePreservesFloatPrecisionAndFloorsAtFinalStep() {
        // Spec acceptance criterion:
        // base=5, baseAdd=2, baseMult=1.5, bonusAdd=1, bonusMult=1.2, finalMult=1.4 (Vulnerable), finalAdd=0
        // 5+2=7 -> 7*1.5=10.5 -> 10.5+1=11.5 -> 11.5*1.2=13.8 -> 13.8*1.4=19.32 -> floor=19
        CombatLingeringEffect zoneModifier = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "zone_mod";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_BEFORE_ATTACK_CALC;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                if (payload instanceof ModifierCalcPayload calc && calc.sourceEntityId() == context.ownerEntityId()) {
                    calc.zones().addBase(2.0);
                    calc.zones().multiplyBase(1.5);
                    calc.zones().addBonus(1.0);
                    calc.zones().multiplyBonus(1.2);
                }
            }
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(
                BuiltInCombatEffects.attack("atk_5", 5.0),
                BuiltInCombatEffects.applyStatus("apply_vuln_2", "vulnerable", 2)
            ),
            List.of(zoneModifier),
            List.of(BuiltInCombatEffects.vulnerableStatus()),
            List.of(),
            List.of()
        ));

        Ability passiveMod = new Ability(
            "p_mod", "Mod", AbilityType.PASSIVE, 0, Set.of(TargetingRule.SELF), List.of("zone_mod")
        );
        Ability applyVuln = new Ability(
            "a_vuln", "Vuln", AbilityType.ACTIVE, 0, Set.of(TargetingRule.TARGET_ENEMY), List.of("apply_vuln_2")
        );
        Ability strike5 = new Ability(
            "a_strike", "Strike 5", AbilityType.ACTIVE, 0, Set.of(TargetingRule.TARGET_ENEMY), List.of("atk_5")
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0, List.of(applyVuln, strike5), List.of(passiveMod)
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Math Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(1L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("a_vuln", 1);
        session.activatePlayerAbility("a_strike", 1);

        assertEquals(81, session.participant(1).currentHp(), "Expected exactly 19 damage (100 - 19 = 81)");
    }

    @Test
    void effectDamageBypassesModifiersAndVulnerableAndFiresPreAndPostBlockEventsCorrectly() {
        AtomicInteger preBlockReported = new AtomicInteger();
        AtomicInteger postBlockCount = new AtomicInteger();

        CombatLingeringEffect preBlockListener = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "pre_block";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_DAMAGE_TAKEN_BLOCK;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                if (payload instanceof DamagePayload dmg) {
                    preBlockReported.set(dmg.amount());
                }
            }
        };

        CombatLingeringEffect postBlockListener = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "post_block";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_DAMAGE_TAKEN;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                postBlockCount.incrementAndGet();
            }
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(
                BuiltInCombatEffects.effectDamage("eff_dmg_10", 10.0),
                BuiltInCombatEffects.applyStatus("apply_vuln_2", "vulnerable", 2),
                BuiltInCombatEffects.directHpChange("direct_loss_7", -7)
            ),
            List.of(preBlockListener, postBlockListener),
            List.of(BuiltInCombatEffects.vulnerableStatus()),
            List.of(),
            List.of()
        ));

        Ability enemyPassives = new Ability(
            "p_enemy", "Listen", AbilityType.PASSIVE, 0, Set.of(TargetingRule.SELF),
            List.of("pre_block", "post_block")
        );
        Ability applyVuln = new Ability(
            "a_vuln", "Vuln", AbilityType.ACTIVE, 0, Set.of(TargetingRule.TARGET_ENEMY), List.of("apply_vuln_2")
        );
        Ability effectDmg = new Ability(
            "a_eff", "Effect 10", AbilityType.ACTIVE, 0, Set.of(TargetingRule.TARGET_ENEMY), List.of("eff_dmg_10")
        );
        Ability directLoss = new Ability(
            "a_direct", "Direct 7", AbilityType.ACTIVE, 0, Set.of(TargetingRule.TARGET_ENEMY), List.of("direct_loss_7")
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0, List.of(applyVuln, effectDmg, directLoss), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(
            1, "Guarded", 50, 10.0, Map.of(), 0, List.of(), List.of(enemyPassives)
        );
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Block Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(2L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.participant(1).setBlock(12);
        session.activatePlayerAbility("a_vuln", 1);

        // Effect damage of 10 ignores Vulnerable (+40%), is fully absorbed by 12 Block -> 2 Block left, 0 HP damage.
        session.activatePlayerAbility("a_eff", 1);
        assertEquals(50, session.participant(1).currentHp());
        assertEquals(2, session.participant(1).block());
        assertEquals(10, preBlockReported.get(), "ON_DAMAGE_TAKEN_BLOCK reports pre-Block incoming damage (10)");
        assertEquals(0, postBlockCount.get(), "ON_DAMAGE_TAKEN must not fire when 0 damage reaches HP");

        // Direct HP loss of 7 bypasses remaining 2 Block!
        session.activatePlayerAbility("a_direct", 1);
        assertEquals(43, session.participant(1).currentHp());
        assertEquals(2, session.participant(1).block());
    }

    @Test
    void turnEndSequenceDiscardsUnpreservedQiDecaysVulnerableAndExpiresTurnBasedLingering() {
        AtomicInteger turnEndTriggers = new AtomicInteger();

        CombatLingeringEffect preserveFire1Turn = new CombatLingeringEffect() {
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

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(
                BuiltInCombatEffects.gainQi("gain_fire", Element.FIRE, 3),
                BuiltInCombatEffects.gainQi("gain_water", Element.WATER, 4),
                BuiltInCombatEffects.applyStatus("apply_vuln_2", "vulnerable", 2)
            ),
            List.of(preserveFire1Turn),
            List.of(BuiltInCombatEffects.vulnerableStatus()),
            List.of(),
            List.of()
        ));

        Ability passivePreserve = new Ability(
            "p_preserve", "Preserve Fire", AbilityType.PASSIVE, 0, Set.of(TargetingRule.SELF), List.of("preserve_fire_1t")
        );
        Ability setup = new Ability(
            "a_setup", "Setup", AbilityType.ACTIVE, 0, Set.of(TargetingRule.SELF),
            List.of("gain_fire", "gain_water", "apply_vuln_2")
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0, List.of(setup), List.of(passivePreserve)
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Target", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "TurnEnd Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(3L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("a_setup", null);

        assertEquals(3, session.player().qiPool().amount(Element.FIRE));
        assertEquals(4, session.player().qiPool().amount(Element.WATER));
        assertEquals(2, session.player().status("vulnerable").stacks());

        session.endPlayerTurn();

        // FIRE preserved, WATER discarded, Vulnerable decayed 2 -> 1, ON_TURN_END fired once then expired!
        assertEquals(3, session.player().qiPool().amount(Element.FIRE));
        assertEquals(0, session.player().qiPool().amount(Element.WATER));
        assertEquals(1, session.player().status("vulnerable").stacks());
        assertEquals(1, turnEndTriggers.get());
        assertTrue(session.player().lingeringEffects().isEmpty(), "1-turn lingering effect must expire after turn-end trigger");
    }

    @Test
    void reviveLingeringEffectPreventsDefeatAndStatusStacksCapAt65535() {
        CombatLingeringEffect phoenixRevive = new CombatLingeringEffect() {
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
                // Passive carrier only.
            }
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(
                BuiltInCombatEffects.directHpChange("lethal_self", -200),
                BuiltInCombatEffects.applyStatus("huge_poison", "poison", 70000)
            ),
            List.of(phoenixRevive),
            List.of(BuiltInCombatEffects.poisonStatus()),
            List.of(),
            List.of()
        ));

        Ability passiveRevive = new Ability(
            "p_revive", "Phoenix", AbilityType.PASSIVE, 0, Set.of(TargetingRule.SELF), List.of("phoenix_revive")
        );
        Ability selfLethal = new Ability(
            "a_lethal", "Lethal", AbilityType.ACTIVE, 0, Set.of(TargetingRule.SELF), List.of("lethal_self")
        );
        Ability hugePoison = new Ability(
            "a_poison", "Huge Poison", AbilityType.ACTIVE, 0, Set.of(TargetingRule.TARGET_ENEMY), List.of("huge_poison")
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0, List.of(selfLethal, hugePoison), List.of(passiveRevive)
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Boss", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Revive Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(5L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        session.activatePlayerAbility("a_poison", 1);
        assertEquals(65535, session.participant(1).status("poison").stacks());

        // First lethal hit triggers revive -> HP becomes 25 and revive charge expires.
        session.activatePlayerAbility("a_lethal", null);
        assertEquals(CombatOutcome.ONGOING, session.outcome());
        assertTrue(session.player().isAlive());
        assertEquals(25, session.player().currentHp());

        // Second lethal hit has no revive left -> player defeated!
        session.activatePlayerAbility("a_lethal", null);
        assertEquals(CombatOutcome.DEFEAT, session.outcome());
        assertFalse(session.player().isAlive());
    }

    private static int indexOf(List<CombatPresentationEvent> events, Class<?> type) {
        for (int i = 0; i < events.size(); i++) {
            if (type.isInstance(events.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfLingering(List<CombatPresentationEvent> events, String effectId) {
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i) instanceof CombatPresentationEvent.LingeringEffectTriggered triggered
                && triggered.effectId().equals(effectId)) {
                return i;
            }
        }
        return -1;
    }

    @Test
    void aoeAttackAppliesCalculationModifiersToEveryTargetAndNormalizesNonFiniteValues(@TempDir Path tempDir) throws IOException {
        CombatLingeringEffect plusTwoAttack = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "plus_two_attack";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_BEFORE_ATTACK_CALC;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                if (payload instanceof ModifierCalcPayload calc && calc.sourceEntityId() == context.ownerEntityId()) {
                    calc.zones().addBase(2.0);
                }
            }
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(
                BuiltInCombatEffects.attack("sweep_5", 5.0),
                BuiltInCombatEffects.attack("nan_attack", Double.NaN)
            ),
            List.of(plusTwoAttack),
            List.of(),
            List.of(),
            List.of()
        ));

        Ability passiveBuff = new Ability("p_buff", "Might", AbilityType.PASSIVE, 0, Set.of(TargetingRule.SELF), List.of("plus_two_attack"));
        Ability sweep = new Ability("a_sweep", "Sweep", AbilityType.ACTIVE, 0, Set.of(TargetingRule.ALL_ENEMIES), List.of("sweep_5"));
        Ability nanStrike = new Ability("a_nan", "Glitch", AbilityType.ACTIVE, 0, Set.of(TargetingRule.TARGET_ENEMY), List.of("nan_attack"));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0, List.of(sweep, nanStrike), List.of(passiveBuff)
        );
        EnemyTemplate mob = new EnemyTemplate(1, "Mob", 30, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "AoE Calc", 10, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 1)), List.of(), List.of()
        );

        Path logPath = tempDir.resolve("warnings.log");
        WarningLog warningLog = new WarningLog(logPath);
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(11L), player, encounter, Map.of(1, mob),
            Map.of(), Map.of(), warningLog
        );
        session.startCombat();

        // Both enemies must receive 5 + 2 = 7 damage (30 -> 23 each).
        session.activatePlayerAbility("a_sweep", null);
        assertEquals(23, session.participant(1).currentHp());
        assertEquals(23, session.participant(2).currentHp());

        // Non-finite attack normalizes to Integer.MAX_VALUE and logs a warning instead of throwing.
        session.activatePlayerAbility("a_nan", 1);
        assertFalse(session.participant(1).isAlive());
        String logContent = Files.readString(logPath);
        assertTrue(logContent.contains("CombatSession"), "Non-finite combat normalization must log to warnings.log");
    }

    @Test
    void drawQiFiresOnQiGainedOnlyWhenBelowCapAndTurnEndLethalEndsWithCombatEndedLast() {
        AtomicInteger qiDrawnCount = new AtomicInteger();
        AtomicInteger qiGainedCount = new AtomicInteger();

        CombatLingeringEffect qiWatcher = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "watch_drawn";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_QI_DRAWN;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                qiDrawnCount.incrementAndGet();
            }
        };

        CombatLingeringEffect gainWatcher = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "watch_gained";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_QI_GAINED;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                qiGainedCount.incrementAndGet();
            }
        };

        CombatLingeringEffect turnEndFinisher = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "turn_end_finisher";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_TURN_END;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                context.dealEffectDamage(context.ownerEntityId(), 1, 999.0);
            }
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(BuiltInCombatEffects.drawQi("draw_2", 2)),
            List.of(qiWatcher, gainWatcher, turnEndFinisher),
            List.of(),
            List.of(),
            List.of()
        ));

        Ability passives = new Ability(
            "p_all", "Watch", AbilityType.PASSIVE, 0, Set.of(TargetingRule.SELF),
            List.of("watch_drawn", "watch_gained", "turn_end_finisher")
        );
        Ability draw2 = new Ability("a_draw", "Draw 2", AbilityType.ACTIVE, 0, Set.of(TargetingRule.SELF), List.of("draw_2"));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(Element.FIRE, 10), 0, List.of(draw2), List.of(passives)
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Foe", 20, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "DrawQi & EndOrder", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(12L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // Below cap: Draw Qi fires both ON_QI_DRAWN and ON_QI_GAINED.
        session.activatePlayerAbility("a_draw", null);
        assertEquals(1, qiDrawnCount.get());
        assertEquals(1, qiGainedCount.get());

        // At cap (1024 FIRE): Draw Qi fires ON_QI_DRAWN, NOT ON_QI_GAINED.
        session.player().qiPool().gain(Element.FIRE, 1024);
        session.activatePlayerAbility("a_draw", null);
        assertEquals(2, qiDrawnCount.get());
        assertEquals(1, qiGainedCount.get(), "Draw Qi at cap must not fire ON_QI_GAINED");

        // Turn end lethal: CombatEnded must be the final presentation event (no trailing TurnEnded).
        session.endPlayerTurn();
        assertEquals(CombatOutcome.VICTORY, session.outcome());
        List<CombatPresentationEvent> events = session.presentationEvents();
        assertInstanceOf(CombatPresentationEvent.CombatEnded.class, events.get(events.size() - 1));
    }
}

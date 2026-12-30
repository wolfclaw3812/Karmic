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
import karmic.engine.EngineContracts.BonusConditionGroup;
import karmic.engine.EngineContracts.ConditionCombinator;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.EffectTargeting;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.HybridChildEffect;
import karmic.engine.EngineContracts.HybridChildTargeting;
import karmic.engine.EngineContracts.HybridLingeringDefinition;
import karmic.engine.EngineContracts.HybridScalingMode;
import karmic.engine.EngineContracts.HybridStackLossRule;
import karmic.engine.EngineContracts.PreviousAbilityCondition;
import karmic.engine.EngineContracts.PreviousAbilityConditionType;
import karmic.engine.EngineContracts.UseCondition;
import karmic.engine.EngineContracts.QiCostTerm;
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
    void editorLingeringCatalogMatchesRegisteredEffects() throws IOException {
        assertEquals(LingeringEffectCatalog.javascript(),
            Files.readString(Path.of("tools", "lingering-effects.js")).replace("\r\n", "\n"),
            "Run gradle :engine:generateLingeringEffectCatalog to refresh the lingering effect catalog");
    }

    @Test
    void groupOverrideUsesLivingTargetsWhenTheEffectResolves() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        Ability ability = new Ability("spread", "Spread", AbilityType.ACTIVE, List.of(),
            Set.of(TargetingRule.TARGET_ENEMY), List.of(
                EffectInvocation.of("attack", Map.of("amount", 20)),
                new EffectInvocation("next_attack_damage", Map.of("stacks", 1), EffectTargeting.ALL_ENEMIES)
            ));
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100, Map.of(), 0, List.of(ability), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 20, 10, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Living Targets", 1, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(7), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("spread", 1);
        assertFalse(session.participant(1).isAlive());
        assertTrue(session.participant(1).lingeringEffects().isEmpty());
        assertEquals(1, session.participant(2).lingeringEffects().get(0).stacks());
    }

    @Test
    void attackBuffConsumesOnlyStacksPresentForLastAttack() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        EffectInvocation attack = EffectInvocation.of("attack", Map.of("amount", 3));
        EffectInvocation grantOne = new EffectInvocation("next_attack_damage", Map.of("stacks", 1), EffectTargeting.SELF);
        EffectInvocation grantTwo = new EffectInvocation("next_attack_damage", Map.of("stacks", 2), EffectTargeting.SELF);
        Ability seed = new Ability("seed", "Seed", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(grantOne));
        Ability combo = new Ability("combo", "Combo", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(grantTwo, attack, grantOne, attack, grantTwo));
        Ability afterAttack = new Ability("after", "After", AbilityType.ACTIVE, List.of(),
            Set.of(TargetingRule.TARGET_ENEMY), List.of(attack, grantOne));
        Ability strike = new Ability("strike", "Strike", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(attack));
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100, Map.of(), 0, List.of(seed, combo, afterAttack, strike), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Timing", 1, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(7), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("seed", null);
        session.activatePlayerAbility("combo", 1);
        assertEquals(87, session.participant(1).currentHp(), "three stacks boost the first hit and four the second");
        assertEquals(2, session.player().lingeringEffects().get(0).stacks(),
            "only the two stacks added after the last hit persist");
        assertTrue(session.presentationEvents().stream()
            .filter(CombatPresentationEvent.LingeringEffectStacksChanged.class::isInstance)
            .map(CombatPresentationEvent.LingeringEffectStacksChanged.class::cast)
            .anyMatch(event -> event.effectId().equals("next_attack_damage") && event.stacks() == 2));

        session.activatePlayerAbility("strike", 1);
        assertEquals(82, session.participant(1).currentHp());
        assertTrue(session.player().lingeringEffects().isEmpty());

        session.activatePlayerAbility("after", 1);
        assertEquals(79, session.participant(1).currentHp());
        assertEquals(1, session.player().lingeringEffects().get(0).stacks(),
            "an effect first granted after an attack must survive that ability");
        session.activatePlayerAbility("strike", 1);
        assertEquals(75, session.participant(1).currentHp());
        assertTrue(session.player().lingeringEffects().isEmpty());
    }

    @Test
    void nextAttackDamageStacksAcrossTurnsAndExpiresAfterAllHitsAndTargets() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        Ability buff = new Ability("buff", "Buff", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("apply_lingering", Map.of("lingeringId", "next_attack_damage"))));
        Ability poke = new Ability("poke", "Poke", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("effect_damage", Map.of("amount", 1))));
        Ability sweep = new Ability("sweep", "Sweep", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.ALL_ENEMIES),
            List.of(EffectInvocation.of("attack", Map.of("amount", 3)),
                EffectInvocation.of("attack", Map.of("amount", 1)),
                new EffectInvocation("attack", Map.of("amount", 2), null,
                    new BonusConditionGroup(ConditionCombinator.OR, List.of(
                        new PreviousAbilityCondition(PreviousAbilityConditionType.ID_EQUALS, "poke")
                    )))));
        Ability enemyAttack = new Ability("enemy_attack", "Attack", AbilityType.ACTIVE, List.of(QiCostTerm.any(1)),
            Set.of(TargetingRule.TARGET_ENEMY), List.of(EffectInvocation.of("attack", Map.of("amount", 1))));
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100, Map.of(), 0, List.of(buff, poke, sweep), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(
            1, "Enemy", 60, 100, Map.of(Element.FIRE, 1), 1, List.of(enemyAttack), List.of()
        );
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Next Attack", 1, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(7), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("buff", null);
        session.activatePlayerAbility("buff", null);
        session.activatePlayerAbility("poke", 1);
        assertEquals(59, session.participant(1).currentHp());
        assertEquals(2, session.player().lingeringEffects().get(0).stacks());

        session.endPlayerTurn();
        session.executeCurrentEnemyTurn();
        session.executeCurrentEnemyTurn();
        assertEquals(48, session.player().currentHp());
        assertEquals(2, session.player().lingeringEffects().get(0).stacks());

        session.activatePlayerAbility("sweep", null);
        assertEquals(47, session.participant(1).currentHp());
        assertEquals(48, session.participant(2).currentHp());
        assertTrue(session.player().lingeringEffects().isEmpty());
        assertEquals(1, session.presentationEvents().stream()
            .filter(CombatPresentationEvent.LingeringEffectExpired.class::isInstance)
            .map(CombatPresentationEvent.LingeringEffectExpired.class::cast)
            .filter(event -> event.effectId().equals("next_attack_damage")).count());

        session.activatePlayerAbility("sweep", null);
        assertEquals(43, session.participant(1).currentHp());
        assertEquals(44, session.participant(2).currentHp());
    }

    @Test
    void nextAttackDamageAddsToBaseBeforeAttackMultipliers() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        Ability weaken = new Ability("weaken", "Weaken", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("apply_status", Map.of("statusId", "vulnerable", "stacks", 1))));
        Ability buff = new Ability("buff", "Buff", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("apply_lingering", Map.of("lingeringId", "next_attack_damage"))));
        Ability attack = new Ability("attack", "Attack", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("attack", Map.of("amount", 2))));
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100, Map.of(), 0, List.of(weaken, buff, attack), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Enemy", 50, 10, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Attack Modifier", 1, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(7), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("weaken", 1);
        session.activatePlayerAbility("buff", null);
        session.activatePlayerAbility("attack", 1);
        // base=2 + next_attack_damage=1 (baseAdd) = 3; * 1.4 (Vulnerable) = 4.2 -> floor 4 -> 50 - 4 = 46
        assertEquals(46, session.participant(1).currentHp());
    }

    @Test
    void attacksFromLingeringTriggersDoNotConsumeTheNextAttackCardBonus() {
        CombatLingeringEffect retaliation = new CombatLingeringEffect() {
            @Override public String id() { return "retaliation"; }
            @Override public String triggerEvent() { return CombatEvents.ON_BLOCK_GAINED; }
            @Override public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                if (payload instanceof CombatEvents.BlockGainedPayload block
                    && block.targetEntityId() == context.ownerEntityId()) {
                    context.dealAttackDamage(context.ownerEntityId(), 1, 1);
                }
            }
        };
        var defaults = BuiltInCombatEffects.defaultDefinitions();
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            defaults.immediate(), List.of(BuiltInCombatEffects.nextAttackDamage(), retaliation),
            defaults.status(), defaults.runStart(), defaults.upgradeAndModifier()
        ));
        Ability setup = new Ability("setup", "Setup", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("apply_lingering", Map.of("lingeringId", "next_attack_damage")),
                EffectInvocation.of("retaliation")));
        Ability defend = new Ability("defend", "Defend", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("defend", Map.of("amount", 1))));
        Ability attack = new Ability("attack", "Attack", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("attack", Map.of("amount", 1))));
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100, Map.of(), 0, List.of(setup, defend, attack), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Enemy", 50, 10, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Retaliation", 1, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(7), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("setup", null);
        session.activatePlayerAbility("defend", null);
        assertEquals(48, session.participant(1).currentHp());
        assertTrue(session.player().lingeringEffects().stream()
            .anyMatch(effect -> effect.effectId().equals("next_attack_damage")));
        session.activatePlayerAbility("attack", 1);
        assertEquals(46, session.participant(1).currentHp());
        assertFalse(session.player().lingeringEffects().stream()
            .anyMatch(effect -> effect.effectId().equals("next_attack_damage")));
    }

    @Test
    void previousAbilityBonusesPersistAcrossTurnsAndAreIndependentForEachCombatant() {
        List<String> effects = new ArrayList<>();
        CombatEffects.CombatImmediateEffect record = new CombatEffects.CombatImmediateEffect() {
            @Override public String id() { return "record"; }
            @Override public void execute(CombatEffects.CombatEffectContext context) {
                effects.add(context.sourceEntityId() + ":" + context.params().get("label"));
            }
        };
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(List.of(record), List.of(), List.of(), List.of(), List.of()));
        Ability starter = new Ability("starter", "Starter", AbilityType.ACTIVE, List.of(),
            Set.of(TargetingRule.SELF), List.of(EffectInvocation.of("record", Map.of("label", "starter"))));
        Ability combo = new Ability("combo", "Combo", AbilityType.ACTIVE, List.of(),
            Set.of(TargetingRule.SELF), List.of(
                EffectInvocation.of("record", Map.of("label", "normal")),
                new EffectInvocation("record", Map.of("label", "bonus"), null,
                    new BonusConditionGroup(ConditionCombinator.OR, List.of(
                        new PreviousAbilityCondition(PreviousAbilityConditionType.ID_EQUALS, "starter")
                    )))));
        Ability enemyAbility = new Ability("enemy", "Enemy", AbilityType.ACTIVE, List.of(QiCostTerm.any(1)),
            Set.of(TargetingRule.SELF), List.of(
                EffectInvocation.of("record", Map.of("label", "enemy")),
                new EffectInvocation("record", Map.of("label", "enemy bonus"), null,
                    new BonusConditionGroup(ConditionCombinator.OR, List.of(
                        new PreviousAbilityCondition(PreviousAbilityConditionType.ID_EQUALS, "enemy")
                    )))));
        Ability passive = new Ability("passive", "Passive", AbilityType.PASSIVE, List.of(),
            Set.of(TargetingRule.SELF), List.of(EffectInvocation.of("record", Map.of("label", "passive"))));
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100, Map.of(), 0, List.of(starter, combo), List.of(passive)
        );
        EnemyTemplate enemy = new EnemyTemplate(
            1, "Enemy", 50, 100, Map.of(Element.FIRE, 1), 1, List.of(enemyAbility), List.of()
        );
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Combo Test", 1, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(7), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        effects.clear();
        session.activatePlayerAbility("combo", null);
        assertEquals(List.of("0:normal"), effects);
        session.activatePlayerAbility("starter", null);
        assertThrows(IllegalArgumentException.class, () -> session.activatePlayerAbility("combo", 1));
        session.endPlayerTurn();
        session.executeCurrentEnemyTurn();
        session.activatePlayerAbility("combo", null);
        session.activatePlayerAbility("combo", null);
        assertEquals(List.of("0:normal", "0:starter", "1:enemy", "0:normal", "0:bonus", "0:normal"), effects);
        session.endPlayerTurn();
        session.executeCurrentEnemyTurn();
        assertEquals(List.of("1:enemy", "1:enemy bonus"), effects.subList(effects.size() - 2, effects.size()));

        CombatSession nextCombat = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(7), player, encounter, Map.of(1, enemy)
        );
        nextCombat.startCombat();
        effects.clear();
        nextCombat.activatePlayerAbility("combo", null);
        assertEquals(List.of("0:normal"), effects);
    }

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

        Ability passives = Ability.withEffectIds(
            "p_setup", "Setup", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of("track_damage_taken", "track_damage_dealt", "turn_start_ping")
        );
        Ability defend10 = Ability.withEffectIds(
            "a_defend", "Defend 10", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of("defend_10")
        );
        Ability selfPoison = Ability.withEffectIds(
            "a_poison", "Self Poison", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of("apply_poison_3")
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

        Ability passiveMod = Ability.withEffectIds(
            "p_mod", "Mod", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of("zone_mod")
        );
        Ability applyVuln = Ability.withEffectIds(
            "a_vuln", "Vuln", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of("apply_vuln_2")
        );
        Ability strike5 = Ability.withEffectIds(
            "a_strike", "Strike 5", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of("atk_5")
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

        Ability enemyPassives = Ability.withEffectIds(
            "p_enemy", "Listen", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of("pre_block", "post_block")
        );
        Ability applyVuln = Ability.withEffectIds(
            "a_vuln", "Vuln", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of("apply_vuln_2")
        );
        Ability effectDmg = Ability.withEffectIds(
            "a_eff", "Effect 10", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of("eff_dmg_10")
        );
        Ability directLoss = Ability.withEffectIds(
            "a_direct", "Direct 7", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of("direct_loss_7")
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

        Ability passivePreserve = Ability.withEffectIds(
            "p_preserve", "Preserve Fire", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of("preserve_fire_1t")
        );
        Ability setup = Ability.withEffectIds(
            "a_setup", "Setup", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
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

        Ability passiveRevive = Ability.withEffectIds(
            "p_revive", "Phoenix", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of("phoenix_revive")
        );
        Ability selfLethal = Ability.withEffectIds(
            "a_lethal", "Lethal", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of("lethal_self")
        );
        Ability hugePoison = Ability.withEffectIds(
            "a_poison", "Huge Poison", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of("huge_poison")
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

    @Test
    void strengthNextAttackDamageWeakAndVulnerableCombineInBaseAddAndFinalMult() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability buff = new Ability("buff", "Buff", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(
            EffectInvocation.of("apply_status", Map.of("statusId", "strength", "stacks", 2)),
            EffectInvocation.of("apply_lingering", Map.of("lingeringId", "next_attack_damage", "stacks", 3)),
            EffectInvocation.of("apply_status", Map.of("statusId", "weak", "stacks", 1))
        ));
        Ability vuln = new Ability("vuln", "Vuln", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            EffectInvocation.of("apply_status", Map.of("statusId", "vulnerable", "stacks", 1))
        ));
        Ability strike = new Ability("strike", "Strike", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            EffectInvocation.of("attack", Map.of("amount", 5))
        ));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0, List.of(buff, vuln, strike), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Status Math", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        // base=5, strength=+2 (baseAdd), next_attack_damage=+3 (baseAdd) => baseSum=10
        // weak=0.75 (finalMult), vulnerable=1.4 (finalMult) => 10 * 0.75 * 1.4 = 10.5 => floor 10
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(11L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("buff", null);
        session.activatePlayerAbility("vuln", 1);
        session.activatePlayerAbility("strike", 1);
        assertEquals(90, session.participant(1).currentHp());

        // Turn end decays weak (1->0) on player while strength persists (2).
        session.endPlayerTurn();
        assertNull(session.player().status("weak"));
        assertEquals(2, session.player().status("strength").stacks());
    }

    @Test
    void ferocityScalesAdditivelyInBonusMultIgnoresNonAttackDamageAndConsumesOneStackPerAttack() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability gainFerocity = new Ability("gain_ferocity", "Gain Ferocity", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(
            EffectInvocation.of("apply_lingering", Map.of("lingeringId", "ferocity", "stacks", 2))
        ));
        Ability strike = new Ability("strike", "Strike", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            EffectInvocation.of("attack", Map.of("amount", 10))
        ));
        Ability effectHit = new Ability("effect_hit", "Effect Hit", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            EffectInvocation.of("effect_damage", Map.of("amount", 10))
        ));
        Ability hpDrain = new Ability("hp_drain", "HP Drain", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            EffectInvocation.of("direct_hp", Map.of("amount", -10))
        ));
        Ability applyVuln = new Ability("apply_vuln", "Apply Vuln", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            EffectInvocation.of("apply_status", Map.of("statusId", "vulnerable", "stacks", 2))
        ));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0,
            List.of(gainFerocity, strike, effectHit, hpDrain, applyVuln), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Ferocity Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(14L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("gain_ferocity", null);
        assertEquals(2, session.player().lingeringEffects().get(0).stacks());

        // Effect damage and direct HP drain are unaffected by Ferocity and do not consume stacks.
        session.activatePlayerAbility("effect_hit", 1);
        session.activatePlayerAbility("hp_drain", 1);
        assertEquals(80, session.participant(1).currentHp());
        assertEquals(2, session.player().lingeringEffects().get(0).stacks());

        // 2 stacks of Ferocity = bonusMult 1.2; Vulnerable = finalMult 1.4 => floor(10 * 1.2 * 1.4) = floor(16.8) = 16.
        // Consumes 1 stack (2 -> 1).
        session.activatePlayerAbility("apply_vuln", 1);
        session.activatePlayerAbility("strike", 1);
        assertEquals(64, session.participant(1).currentHp());
        assertEquals(1, session.player().lingeringEffects().get(0).stacks());

        // 1 stack of Ferocity = bonusMult 1.1; Vulnerable = finalMult 1.4 => floor(10 * 1.1 * 1.4) = floor(15.4) = 15.
        // Consumes final stack (1 -> 0, expired).
        session.activatePlayerAbility("strike", 1);
        assertEquals(49, session.participant(1).currentHp());
        assertTrue(session.player().lingeringEffects().isEmpty());
    }

    @Test
    void sharpnessAddsBonusAddOnlyToFirstSingularAttackAndPersistsAcrossTurns() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability sharpen = new Ability("sharpen", "Sharpen", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(
            EffectInvocation.of("apply_lingering", Map.of("lingeringId", "sharpness", "stacks", 3))
        ));
        Ability doubleStrike = new Ability("double_strike", "Double Strike", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            EffectInvocation.of("attack", Map.of("amount", 4)),
            EffectInvocation.of("attack", Map.of("amount", 4))
        ));
        Ability applyVuln = new Ability("apply_vuln", "Apply Vuln", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            EffectInvocation.of("apply_status", Map.of("statusId", "vulnerable", "stacks", 2))
        ));
        Ability effectHit = new Ability("effect_hit", "Effect Hit", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            EffectInvocation.of("effect_damage", Map.of("amount", 5))
        ));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0,
            List.of(sharpen, doubleStrike, applyVuln, effectHit), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Sharpness Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(15L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        // Stack twice -> 6 stacks, persists across turn end and non-attack effect damage.
        session.activatePlayerAbility("sharpen", null);
        session.activatePlayerAbility("sharpen", null);
        session.activatePlayerAbility("effect_hit", 1);
        assertEquals(95, session.participant(1).currentHp());
        assertEquals(6, session.player().lingeringEffects().get(0).stacks());

        session.endPlayerTurn();
        assertEquals(6, session.player().lingeringEffects().get(0).stacks());

        // Apply Vulnerable (1.4 finalMult), then Double Strike (two 4-damage attacks):
        // Hit 1: (4 + 6 bonusAdd) * 1.4 = 14 damage -> sharpness expires immediately!
        // Hit 2: 4 * 1.4 = 5.6 -> floor 5 damage (no sharpness!)
        // Total HP: 95 - 14 - 5 = 76.
        session.activatePlayerAbility("apply_vuln", 1);
        session.activatePlayerAbility("double_strike", 1);
        assertEquals(76, session.participant(1).currentHp());
        assertTrue(session.player().lingeringEffects().isEmpty());
    }

    @Test
    void abilityUseConditionsEnforceOncePerTurnOncePerCombatAndFirstActionOnly() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability onceTurn = new Ability("once_turn", "Once Turn", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("defend", Map.of("amount", 2))),
            null, null, Set.of(UseCondition.ONCE_PER_TURN));
        Ability onceCombat = new Ability("once_combat", "Once Combat", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("defend", Map.of("amount", 3))),
            null, null, Set.of(UseCondition.ONCE_PER_COMBAT));
        Ability opener = new Ability("opener", "Opener", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("defend", Map.of("amount", 4))),
            null, null, Set.of(UseCondition.FIRST_ACTION_ONLY));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0,
            List.of(onceTurn, onceCombat, opener), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Use Conditions Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(16L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // Opener works as first action, then fails on second action.
        session.activatePlayerAbility("opener", null);
        assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("opener", null));

        // once_per_turn works once this turn, fails second time same turn.
        session.activatePlayerAbility("once_turn", null);
        assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("once_turn", null));

        // once_per_combat works once, fails second time.
        session.activatePlayerAbility("once_combat", null);
        assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("once_combat", null));

        // Next player turn: once_per_turn resets, once_per_combat remains blocked.
        session.endPlayerTurn();
        session.activatePlayerAbility("once_turn", null);
        assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("once_combat", null));
        assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("opener", null));
    }

    @Test
    void playerFrontendQueriesReportUseLimitsTargetsAndBonusConditionsWithoutSideEffects() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability poke = new Ability("poke", "Poke", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("effect_damage", Map.of("amount", 1))));
        Ability followUp = new Ability("follow_up", "Follow Up", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.ALL_ENEMIES),
            List.of(new EffectInvocation("attack", Map.of("amount", 2), null,
                new BonusConditionGroup(ConditionCombinator.OR, List.of(
                    new PreviousAbilityCondition(PreviousAbilityConditionType.ID_EQUALS, "poke")
                )))));
        Ability onceTurn = new Ability("once_turn", "Once Turn", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("defend", Map.of("amount", 2))),
            null, null, Set.of(UseCondition.ONCE_PER_TURN));
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0, List.of(poke, followUp, onceTurn), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Frontend Queries", 10, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(5L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        assertEquals(List.of(List.of(1), List.of(2)), session.playerTargetOptions("poke"));
        assertFalse(session.playerBonusConditionsSatisfied("follow_up", null));
        assertTrue(session.isPlayerAbilityWithinUseLimits("once_turn"));
        int hpBefore = session.participant(1).currentHp();

        session.activatePlayerAbility("poke", 1);
        assertTrue(session.playerBonusConditionsSatisfied("follow_up", null));
        assertEquals(hpBefore - 1, session.participant(1).currentHp());

        session.activatePlayerAbility("once_turn", null);
        assertFalse(session.isPlayerAbilityWithinUseLimits("once_turn"));
        assertEquals(List.of(), session.playerTargetOptions("not_equipped"));
    }

    @Test
    void transferRandomDebuffMovesOnlyNegativeStatusesAndPrefersCardEnemyTarget() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability setup = new Ability("setup", "Setup", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(
            EffectInvocation.of("apply_status", Map.of("statusId", "poison", "stacks", 2)),
            EffectInvocation.of("apply_status", Map.of("statusId", "strength", "stacks", 3)),
            EffectInvocation.of("apply_lingering", Map.of("lingeringId", "next_attack_damage", "stacks", 2))
        ));
        Ability cleanse = new Ability("cleanse", "Cleanse", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            new EffectInvocation("transfer_random_debuff", Map.of("stacks", 2), EffectTargeting.SELF)
        ));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0, List.of(setup, cleanse), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Enemy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Transfer Test", 10, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(12L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("setup", null);
        session.activatePlayerAbility("cleanse", 2);

        assertNull(session.player().status("poison"));
        assertEquals(3, session.player().status("strength").stacks());
        assertEquals(2, session.player().lingeringEffects().get(0).stacks());
        assertEquals(2, session.participant(2).status("poison").stacks());
        assertNull(session.participant(1).status("poison"));
    }

    @Test
    void inlineHybridLingeringMergesStacksScalesPerStackBeforeLossAndSupportsAnyParticipantDefeated() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        HybridLingeringDefinition turnEndBurn = new HybridLingeringDefinition(
            CombatEvents.ON_TURN_END,
            2,
            HybridScalingMode.PER_STACK,
            HybridStackLossRule.onTrigger(1),
            List.of(new HybridChildEffect("effect_damage", Map.of("amount", 3), HybridChildTargeting.ALL_ENEMIES))
        );
        HybridLingeringDefinition onAnyDefeat = new HybridLingeringDefinition(
            CombatEvents.ON_ANY_PARTICIPANT_DEFEATED,
            1,
            HybridScalingMode.FIXED,
            HybridStackLossRule.none(),
            List.of(new HybridChildEffect(
                "defend",
                Map.of("amount", 5),
                HybridChildTargeting.SELF,
                new BonusConditionGroup(ConditionCombinator.AND, List.of(
                    new PreviousAbilityCondition(PreviousAbilityConditionType.ID_CONTAINS, "fire"),
                    new PreviousAbilityCondition(PreviousAbilityConditionType.ID_NOT_CONTAINS, "basic")
                ))
            ))
        );

        Ability applyBurn = new Ability("apply_burn", "Apply Burn", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(
            EffectInvocation.hybrid(turnEndBurn, null, null)
        ));
        Ability fireFinisher = new Ability("fire_finisher", "Fire Finisher", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(
            EffectInvocation.of("attack", Map.of("amount", 10))
        ));
        Ability passiveDefeat = new Ability("p_defeat", "Passive Defeat", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of(
            EffectInvocation.hybrid(onAnyDefeat, null, null)
        ));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0, List.of(applyBurn, fireFinisher), List.of(passiveDefeat)
        );
        EnemyTemplate weakEnemy = new EnemyTemplate(1, "Minion", 10, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyTemplate boss = new EnemyTemplate(2, "Boss", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Hybrid Test", 10, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 2)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(13L), player, encounter, Map.of(1, weakEnemy, 2, boss)
        );
        session.startCombat();

        // Apply twice -> merges to 4 stacks.
        session.activatePlayerAbility("apply_burn", null);
        session.activatePlayerAbility("apply_burn", null);
        // End turn: triggers at 4 stacks * 3 = 12 damage to both enemies (kills Minion!), then loses 1 stack -> 3 stacks.
        // Note: previousActiveAbilityId is "apply_burn" (not fire), so passiveDefeat's child condition does NOT trigger block.
        session.endPlayerTurn();
        assertFalse(session.participant(1).isAlive());
        assertEquals(88, session.participant(2).currentHp());
        assertEquals(0, session.player().block());
        int burnStacks = session.player().lingeringEffects().stream()
            .filter(e -> e.triggerEvent().equals(CombatEvents.ON_TURN_END))
            .findFirst().orElseThrow().stacks();
        assertEquals(3, burnStacks);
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

        Ability passiveBuff = Ability.withEffectIds("p_buff", "Might", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of("plus_two_attack"));
        Ability sweep = Ability.withEffectIds("a_sweep", "Sweep", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.ALL_ENEMIES), List.of("sweep_5"));
        Ability nanStrike = Ability.withEffectIds("a_nan", "Glitch", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of("nan_attack"));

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
            Map.of(), warningLog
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

        Ability passives = Ability.withEffectIds(
            "p_all", "Watch", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of("watch_drawn", "watch_gained", "turn_end_finisher")
        );
        Ability draw2 = Ability.withEffectIds("a_draw", "Draw 2", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of("draw_2"));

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

    @Test
    void participantCountersTrackHealthHealedDamageDealtAndAttacksMadeForTurnAndCombat() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability doubleStrike = new Ability(
            "double_strike", "Double Strike", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(
                EffectInvocation.of("attack", Map.of("amount", 4)),
                EffectInvocation.of("attack", Map.of("amount", 4))
            )
        );
        Ability cleave = new Ability(
            "cleave", "Cleave", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.ALL_ENEMIES),
            List.of(EffectInvocation.of("attack", Map.of("amount", 5)))
        );
        Ability effectHit = new Ability(
            "effect_hit", "Effect Hit", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("effect_damage", Map.of("amount", 6)))
        );
        Ability directLoss = new Ability(
            "direct_loss", "Direct Loss", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("direct_hp", Map.of("amount", -5)))
        );
        Ability poison = new Ability(
            "poison_hit", "Poison", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("apply_status", Map.of("statusId", "poison", "stacks", 3)))
        );
        Ability healSelf = new Ability(
            "heal_self", "Heal Self", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("direct_hp", Map.of("amount", 10)))
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 95, 100, 100.0, Map.of(), 0,
            List.of(doubleStrike, cleave, effectHit, directLoss, poison, healSelf), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Counters Test", 10, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(21L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // Enemy 1 has 5 Block: doubleStrike (4 + 4) -> 4 blocked, then 1 blocked + 3 HP damage. Counts as 1 attack cast.
        session.participant(1).setBlock(5);
        session.activatePlayerAbility("double_strike", 1);
        assertEquals(1, session.player().attacksMadeThisTurn());
        assertEquals(1, session.player().attacksMadeThisCombat());
        assertEquals(3, session.player().damageDealtThisTurn());
        assertEquals(3, session.player().damageDealtThisCombat());

        // AoE cleave (5 to both enemies) -> +10 HP damage, counts as 1 attack cast (total 2).
        session.activatePlayerAbility("cleave", null);
        assertEquals(2, session.player().attacksMadeThisTurn());
        assertEquals(13, session.player().damageDealtThisTurn());

        // Effect damage of 6 into 4 Block -> +2 HP damage, does NOT count as an attack.
        session.participant(2).setBlock(4);
        session.activatePlayerAbility("effect_hit", 2);
        assertEquals(2, session.player().attacksMadeThisTurn());
        assertEquals(15, session.player().damageDealtThisTurn());

        // Completely blocked Effect damage -> +0 damage dealt.
        session.participant(2).setBlock(10);
        session.activatePlayerAbility("effect_hit", 2);
        assertEquals(15, session.player().damageDealtThisTurn());

        // Direct HP loss and Poison do NOT increment damageDealt or attacksMade.
        session.activatePlayerAbility("direct_loss", 1);
        session.activatePlayerAbility("poison_hit", 1);
        assertEquals(2, session.player().attacksMadeThisTurn());
        assertEquals(15, session.player().damageDealtThisTurn());

        // Heal 10 at 95/100 HP (partial overheal) + Heal 10 at 100/100 HP (full overheal) -> 20 attempted health healed.
        session.activatePlayerAbility("heal_self", null);
        session.activatePlayerAbility("heal_self", null);
        assertEquals(20, session.player().healthHealedThisTurn());
        assertEquals(20, session.player().healthHealedThisCombat());

        // Advance to player's next turn: ThisTurn counters reset to 0, ThisCombat counters persist.
        session.endPlayerTurn();
        while (session.phase() == CombatSnapshot.CombatPhase.ENEMY_TURN) {
            session.executeCurrentEnemyTurn();
        }
        assertEquals(CombatSnapshot.CombatPhase.AWAITING_PLAYER_ACTION, session.phase());
        assertEquals(0, session.player().healthHealedThisTurn());
        assertEquals(0, session.player().damageDealtThisTurn());
        assertEquals(0, session.player().attacksMadeThisTurn());
        assertEquals(20, session.player().healthHealedThisCombat());
        assertEquals(15, session.player().damageDealtThisCombat());
        assertEquals(2, session.player().attacksMadeThisCombat());
    }

    @Test
    void scaledEffectSupportsSelfTargetAllEnemiesMetricsPercentMultiplierBaseAndCap() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        // 1. Attack scaled from SELF BLOCK at 150% (e.g., 10 block -> 15 damage)
        Ability blockBash = new Ability(
            "block_bash", "Block Bash", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(
                new EffectInvocation("defend", Map.of("amount", 10), EffectTargeting.SELF),
                EffectInvocation.of("scaled_effect", Map.of(
                    "effect", "attack",
                    "source", "SELF",
                    "metric", "BLOCK",
                    "percent", 150
                ))
            )
        );
        // 2. Effect damage scaled from TARGET NEGATIVE_STATUS_TYPES with base + multiplier + cap
        Ability agonyBurst = new Ability(
            "agony_burst", "Agony Burst", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.ALL_ENEMIES),
            List.of(
                EffectInvocation.of("scaled_effect", Map.of(
                    "effect", "effect_damage",
                    "source", "TARGET",
                    "metric", "NEGATIVE_STATUS_TYPES",
                    "multiplier", 4,
                    "base", 2,
                    "cap", 8
                ))
            )
        );
        // 3. Defend scaled from SELF TOTAL_QI at 2x multiplier
        Ability qiGuard = new Ability(
            "qi_guard", "Qi Guard", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(
                EffectInvocation.of("scaled_effect", Map.of(
                    "effect", "defend",
                    "source", "SELF",
                    "metric", "TOTAL_QI",
                    "multiplier", 2
                ))
            )
        );
        // 4. Direct HP loss scaled from SELF MAX_HP at -15% (100 * -0.15 = -15 HP)
        Ability bloodCost = new Ability(
            "blood_cost", "Blood Cost", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(
                EffectInvocation.of("scaled_effect", Map.of(
                    "effect", "direct_hp",
                    "source", "SELF",
                    "metric", "MAX_HP",
                    "percent", -15
                ))
            )
        );
        // 5. Apply status scaled from ALL_ENEMIES STATUS_STACKS using metricStatusId
        Ability spreadPoison = new Ability(
            "spread_poison", "Spread Poison", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(
                EffectInvocation.of("scaled_effect", Map.of(
                    "effect", "apply_status",
                    "statusId", "weak",
                    "source", "ALL_ENEMIES",
                    "metric", "STATUS_STACKS",
                    "metricStatusId", "poison",
                    "percent", 50
                ))
            )
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0,
            List.of(blockBash, agonyBurst, qiGuard, bloodCost, spreadPoison), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Scaled Effect Test", 10, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(31L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // 1. Gain 10 block, then attack for 150% = 15 damage.
        session.activatePlayerAbility("block_bash", 1);
        assertEquals(10, session.player().block());
        assertEquals(85, session.participant(1).currentHp());

        // 2. Enemy 1 has 1 negative status (poison), Enemy 2 has 2 (poison + vulnerable):
        //    Enemy 1 takes 2 + 1*4 = 6; Enemy 2 takes min(8, 2 + 2*4) = 8 (capped).
        session.participant(1).statusesInternal().put("poison", new CombatParticipant.ActiveStatus("poison", karmic.engine.EngineContracts.StatusPolarity.NEGATIVE, 3));
        session.participant(2).statusesInternal().put("poison", new CombatParticipant.ActiveStatus("poison", karmic.engine.EngineContracts.StatusPolarity.NEGATIVE, 3));
        session.participant(2).statusesInternal().put("vulnerable", new CombatParticipant.ActiveStatus("vulnerable", karmic.engine.EngineContracts.StatusPolarity.NEGATIVE, 1));
        session.activatePlayerAbility("agony_burst", null);
        assertEquals(79, session.participant(1).currentHp());
        assertEquals(92, session.participant(2).currentHp());

        // 3. Give player 3 total Qi -> qiGuard adds 6 block (10 -> 16).
        session.player().qiPool().gain(Element.FIRE, 2);
        session.player().qiPool().gain(Element.WATER, 1);
        session.activatePlayerAbility("qi_guard", null);
        assertEquals(16, session.player().block());

        // 4. bloodCost deals -15% of 100 max HP = -15 direct HP (100 -> 85).
        session.activatePlayerAbility("blood_cost", null);
        assertEquals(85, session.player().currentHp());

        // 5. Total enemy poison = 3 + 3 = 6; 50% = 3 weak applied to target enemy 1.
        session.activatePlayerAbility("spread_poison", 1);
        assertEquals(3, session.participant(1).status("weak").stacks());
    }

    @Test
    void pierceIgnoresBlockAndGuardbreakDoublesBlockDamageEachConsumingOneStack() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability applyPierce = new Ability(
            "apply_pierce", "Apply Pierce", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("apply_lingering", Map.of("lingeringId", "pierce", "stacks", 2)))
        );
        Ability applyGuardbreak = new Ability(
            "apply_guardbreak", "Apply Guardbreak", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("apply_lingering", Map.of("lingeringId", "guardbreak", "stacks", 2)))
        );
        Ability strike10 = new Ability(
            "strike_10", "Strike 10", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("attack", Map.of("amount", 10)))
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0,
            List.of(applyPierce, applyGuardbreak, strike10), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Pierce & Guardbreak", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(41L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // Pierce (2 stacks): enemy has 25 Block, 10 Attack ignores Block -> 10 HP damage, Block stays 25, Pierce drops 2 -> 1.
        session.participant(1).setBlock(25);
        session.activatePlayerAbility("apply_pierce", null);
        session.activatePlayerAbility("strike_10", 1);
        assertEquals(25, session.participant(1).block());
        assertEquals(90, session.participant(1).currentHp());
        int pierceStacks = session.player().lingeringEffects().stream()
            .filter(e -> e.effectId().equals("pierce"))
            .findFirst().orElseThrow().stacks();
        assertEquals(1, pierceStacks);

        // Consume last Pierce stack -> Pierce expires.
        session.activatePlayerAbility("strike_10", 1);
        assertEquals(25, session.participant(1).block());
        assertEquals(80, session.participant(1).currentHp());
        assertTrue(session.player().lingeringEffects().stream().noneMatch(e -> e.effectId().equals("pierce")));

        // Guardbreak (2 stacks): enemy has 14 Block, 10 Attack deals 20 damage to Block (14 -> 0),
        // leaving 3 HP damage (80 -> 77), and Guardbreak drops 2 -> 1.
        session.participant(1).setBlock(14);
        session.activatePlayerAbility("apply_guardbreak", null);
        session.activatePlayerAbility("strike_10", 1);
        assertEquals(0, session.participant(1).block());
        assertEquals(77, session.participant(1).currentHp());
        int guardbreakStacks = session.player().lingeringEffects().stream()
            .filter(e -> e.effectId().equals("guardbreak"))
            .findFirst().orElseThrow().stacks();
        assertEquals(1, guardbreakStacks);

        // Guardbreak with 0 Block does NOT double HP damage (10 Attack -> 10 HP damage: 77 -> 67), and Guardbreak expires.
        session.activatePlayerAbility("strike_10", 1);
        assertEquals(67, session.participant(1).currentHp());
        assertTrue(session.player().lingeringEffects().stream().noneMatch(e -> e.effectId().equals("guardbreak")));
    }

    @Test
    void scaledEffectExtensionsCoverConsumeRepeatHpDiffMaxEnemyLossAndEventAmount() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        // Block-loss aura: on ON_BLOCK_LOST, deal 50% of EVENT_AMOUNT as effect_damage to enemy.
        HybridLingeringDefinition blockLostAura = new HybridLingeringDefinition(
            CombatEvents.ON_BLOCK_LOST,
            2,
            HybridScalingMode.FIXED,
            HybridStackLossRule.onTrigger(1),
            List.of(new HybridChildEffect(
                "scaled_effect",
                Map.of("effect", "effect_damage", "source", "SELF", "metric", "EVENT_AMOUNT", "percent", 50),
                HybridChildTargeting.ALL_ENEMIES
            ))
        );
        Ability setupBlock = new Ability(
            "setup_block", "Setup Block", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(
                EffectInvocation.of("defend", Map.of("amount", 10)),
                EffectInvocation.hybrid(blockLostAura, EffectTargeting.SELF, null),
                new EffectInvocation(
                    "scaled_effect",
                    Map.of(
                        "effect", "apply_lingering",
                        "lingeringId", "sharpness",
                        "source", "SELF",
                        "metric", "BLOCK",
                        "multiplier", 1.5,
                        "consumeMetric", true
                    ),
                    EffectTargeting.SELF
                )
            )
        );
        Ability hpDiffBlock = new Ability(
            "hp_diff_block", "HP Diff Block", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(new EffectInvocation(
                "scaled_effect",
                Map.of("effect", "defend", "source", "TARGET", "metric", "CURRENT_HP_DIFF", "percent", 100),
                EffectTargeting.SELF
            ))
        );
        Ability echoMaxLoss = new Ability(
            "echo_loss", "Echo Loss", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(new EffectInvocation(
                "scaled_effect",
                Map.of("effect", "modify_max_hp", "source", "SELF", "metric", "MAX_ENEMY_HP_LOSS", "percent", 100),
                EffectTargeting.SELF
            ))
        );
        Ability spiritBarrage = new Ability(
            "spirit_barrage", "Spirit Barrage", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of(
                "scaled_effect",
                Map.of(
                    "effect", "attack",
                    "base", 4,
                    "source", "SELF",
                    "metric", "ADAMANCE",
                    "multiplier", 1.0,
                    "repeatMetric", "TRANSCENDANCE",
                    "repeatMultiplier", 0.5
                )
            ))
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 40, 50, 100.0, Map.of(), 0,
            List.of(setupBlock, hpDiffBlock, echoMaxLoss, spiritBarrage), List.of(),
            Map.of(
                karmic.engine.EngineContracts.SpiritCategory.ADAMANCE, 6,
                karmic.engine.EngineContracts.SpiritCategory.TRANSCENDANCE, 4
            ),
            Map.of("spirit_barrage", 50.0) // 1.5x card potency!
        );
        EnemyTemplate weakEnemy = new EnemyTemplate(1, "Minion", 20, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyTemplate bossEnemy = new EnemyTemplate(2, "Boss", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Scaling Suite", 10, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 2)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(99L), player, encounter,
            Map.of(1, weakEnemy, 2, bossEnemy)
        );
        session.startCombat();

        // 1. Gain 10 Block -> consumeMetric converts 10 Block into 15 sharpness, sets Block to 0,
        // and fires ON_BLOCK_LOST(10) -> deals 5 effect_damage to both enemies!
        session.activatePlayerAbility("setup_block", null);
        assertEquals(0, session.player().block());
        assertEquals(15, session.player().lingeringStacks("sharpness"));
        assertEquals(15, session.participant(1).currentHp());
        assertEquals(95, session.participant(2).currentHp());

        // 2. CURRENT_HP_DIFF with source=TARGET and targeting=SELF reads chosen target (entity 2: |40 - 95| = 55 Block).
        session.activatePlayerAbility("hp_diff_block", 2);
        assertEquals(55, session.player().block());

        // 3. Spirit barrage on entity 1 (15 HP): base (4 + 6 Adamance) = 10, * 1.5 potency = 15 (+15 sharpness on hit 1 = 30),
        // defeats entity 1 (which lost 15 remaining HP -> maxSingleEnemyHpLoss = 15), and records spirit_barrage kill!
        session.activatePlayerAbility("spirit_barrage", 1);
        assertFalse(session.participant(1).isAlive());
        assertEquals(15, session.maxSingleEnemyHpLoss());
        assertTrue(session.abilitiesThatDefeatedEnemy().contains("spirit_barrage"));

        // 4. Echo Loss reads MAX_ENEMY_HP_LOSS (15) even after entity 1 is dead -> player maxHp 50 -> 65.
        session.activatePlayerAbility("echo_loss", null);
        assertEquals(65, session.player().maxHp());

        // 5. Spirit barrage on entity 2 (95 HP): Transcendance=4 * 0.5 = 2 total hits of (4+6)*1.5 = 15 = 30 damage -> 65 HP!
        session.activatePlayerAbility("spirit_barrage", 2);
        assertEquals(65, session.participant(2).currentHp());
    }

    @Test
    void attackToDrainTriggerTurnEffectsAndLiveBonusConditionsWorkTogether() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        HybridLingeringDefinition drainMaxHpAura = new HybridLingeringDefinition(
            CombatEvents.ON_HP_DRAINED,
            1,
            HybridScalingMode.FIXED,
            HybridStackLossRule.none(),
            List.of(new HybridChildEffect(
                "scaled_effect",
                Map.of("effect", "modify_max_hp", "source", "SELF", "metric", "EVENT_AMOUNT", "percent", -100),
                HybridChildTargeting.EVENT_TARGET
            ))
        );
        Ability fireCreation = new Ability(
            "fire_creation", "Fire Creation", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(
                EffectInvocation.hybrid(drainMaxHpAura, EffectTargeting.SELF, null),
                new EffectInvocation("apply_status", Map.of("statusId", "strength", "stacks", 3), EffectTargeting.SELF),
                new EffectInvocation("apply_lingering", Map.of("lingeringId", "attack_to_drain", "stacks", 1), EffectTargeting.SELF),
                EffectInvocation.of("attack", Map.of("amount", 7))
            )
        );
        BonusConditionGroup needTwoFerocity = new BonusConditionGroup(
            ConditionCombinator.OR,
            List.of(new karmic.engine.EngineContracts.SelfHasLingeringCondition("ferocity", 2))
        );
        Ability bodySpell = new Ability(
            "body_spell", "Body Spell", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(
                new EffectInvocation("apply_status", Map.of("statusId", "poison", "stacks", 5), null, needTwoFerocity),
                new EffectInvocation("trigger_turn_effects", Map.of("phase", "TURN_START", "statusId", "poison"), null, needTwoFerocity),
                new EffectInvocation("remove_lingering", Map.of("lingeringId", "ferocity", "stacks", 2), EffectTargeting.SELF, needTwoFerocity)
            )
        );
        Ability gainFerocity = new Ability(
            "gain_ferocity", "Gain Ferocity", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("apply_lingering", Map.of("lingeringId", "ferocity", "stacks", 2)))
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100.0, Map.of(), 0,
            List.of(fireCreation, bodySpell, gainFerocity), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 60, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Drain & Conditions", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(12L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // Enemy has 20 Block; attack_to_drain converts (7 + 3 strength = 10) into Direct HP drain:
        // Block stays 20, currentHp 60 -> 50, and ON_HP_DRAINED reduces maxHp 60 -> 50!
        session.participant(1).setBlock(20);
        session.activatePlayerAbility("fire_creation", 1);
        assertEquals(20, session.participant(1).block());
        assertEquals(50, session.participant(1).currentHp());
        assertEquals(50, session.participant(1).maxHp());
        assertEquals(0, session.player().lingeringStacks("attack_to_drain"));

        // Without ferocity, body_spell skips all gated effects.
        session.activatePlayerAbility("body_spell", 1);
        assertEquals(0, session.participant(1).statusStacks("poison"));
        assertEquals(50, session.participant(1).currentHp());

        // With 2 ferocity, body_spell applies 5 poison, spends 2 ferocity, and immediately ticks poison (50 -> 45 HP, bypassing Block!).
        session.activatePlayerAbility("gain_ferocity", null);
        session.activatePlayerAbility("body_spell", 1);
        assertEquals(0, session.player().lingeringStacks("ferocity"));
        assertEquals(5, session.participant(1).statusStacks("poison"));
        assertEquals(45, session.participant(1).currentHp());
    }

    @Test
    void permanentMaxHpGrantsFlatMaxAndCurrentHpAndPersistsInCombatResolution() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        Ability permGain = new Ability(
            "perm_gain", "Perm Gain", AbilityType.ACTIVE, List.of(),
            Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("permanent_max_hp", Map.of("amount", 5)))
        );
        Ability tempGain = new Ability(
            "temp_gain", "Temp Gain", AbilityType.ACTIVE, List.of(),
            Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("modify_max_hp", Map.of("amount", 5)))
        );
        Ability enemyBuff = new Ability(
            "enemy_buff", "Enemy Buff", AbilityType.ACTIVE, List.of(),
            Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("permanent_max_hp", Map.of("amount", 4)))
        );
        Ability finisher = new Ability(
            "finisher", "Finisher", AbilityType.ACTIVE, List.of(),
            Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("attack", Map.of("amount", 50)))
        );
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 30, 50, 100, Map.of(), 0,
            List.of(permGain, tempGain, enemyBuff, finisher), List.of(),
            Map.of(), Map.of("perm_gain", 100.0, "temp_gain", 100.0)
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 20, 10, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Perm Max HP", 1, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(9L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // permanent_max_hp is flat (ignores +100% potency) and raises both maxHp and currentHp.
        session.activatePlayerAbility("perm_gain", null);
        assertEquals(55, session.player().maxHp());
        assertEquals(35, session.player().currentHp());
        assertEquals(5, session.permanentPlayerMaxHpGain());

        // Temporary modify_max_hp scales with potency (+10), does not heal, and does not add to permanentPlayerMaxHpGain.
        session.activatePlayerAbility("temp_gain", null);
        assertEquals(65, session.player().maxHp());
        assertEquals(35, session.player().currentHp());
        assertEquals(5, session.permanentPlayerMaxHpGain());

        // permanent_max_hp on an enemy raises enemy max+current HP without affecting player's permanent gain.
        session.activatePlayerAbility("enemy_buff", 1);
        assertEquals(24, session.participant(1).maxHp());
        assertEquals(24, session.participant(1).currentHp());
        assertEquals(5, session.permanentPlayerMaxHpGain());

        session.activatePlayerAbility("finisher", 1);
        karmic.run.CombatResolution resolution = session.toCombatResolution();
        assertTrue(resolution.victory());
        assertEquals(35, resolution.resultingHp());
        assertEquals(5, resolution.permanentMaxHpDelta());
        assertTrue(resolution.abilitiesThatDefeatedEnemy().contains("finisher"));
    }

    @Test
    void tempAbilitiesJsonLoadsCleanlyWithZeroInvalidEntries(@TempDir Path tempDir) throws IOException {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        karmic.data.ContentLoader loader = new karmic.data.ContentLoader(warningLog);
        karmic.data.ContentLoadResult<Ability> loaded = loader.loadAbilities(
            Path.of("..", "temp_abilities.json").normalize().toFile().exists()
                ? Path.of("..", "temp_abilities.json").normalize()
                : Path.of("temp_abilities.json"),
            registries.ability()
        );
        assertEquals(List.of(), loaded.invalidEntries(), () -> "Invalid abilities: " + loaded.invalidEntries());
        assertEquals(91, loaded.validEntries().size());
    }

    @Test
    void scaledEffectRepeatMetricOneRepeatsAttackByRepeatMultiplier() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability repeatTwice = new Ability(
            "repeat_twice", "Repeat Twice", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("scaled_effect", Map.of(
                "effect", "attack",
                "source", "SELF",
                "metric", "ONE",
                "multiplier", 4,
                "repeatMetric", "ONE",
                "repeatMultiplier", 1
            )))
        );
        Ability repeatThrice = new Ability(
            "repeat_thrice", "Repeat Thrice", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(EffectInvocation.of("scaled_effect", Map.of(
                "effect", "attack",
                "source", "SELF",
                "metric", "ONE",
                "multiplier", 3,
                "repeatMetric", "ONE",
                "repeatMultiplier", 2
            )))
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0,
            List.of(repeatTwice, repeatThrice), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "ONE Repeat Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(51L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // repeatMultiplier=1 -> floor(1 * 1) = 1 hit of 4 = 4 damage (100 -> 96).
        session.activatePlayerAbility("repeat_twice", 1);
        assertEquals(96, session.participant(1).currentHp());

        // repeatMultiplier=2 -> floor(1 * 2) = 2 hits of 3 = 6 damage (96 -> 90).
        session.activatePlayerAbility("repeat_thrice", 1);
        assertEquals(90, session.participant(1).currentHp());
    }

    @Test
    void loseQiSupportsSpecificElementAndRandomModeWithCappingAndScaledEffect() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability loseFire = new Ability(
            "lose_fire", "Lose Fire", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("lose_qi", Map.of("element", "fire", "amount", 3)))
        );
        Ability loseRandom = new Ability(
            "lose_random", "Lose Random", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("lose_qi", Map.of("amount", 2)))
        );
        Ability loseHalfTotal = new Ability(
            "lose_half", "Lose Half", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("scaled_effect", Map.of(
                "effect", "lose_qi",
                "source", "SELF",
                "metric", "TOTAL_QI",
                "percent", 50
            )))
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 100.0, Map.of(), 0,
            List.of(loseFire, loseRandom, loseHalfTotal), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Lose Qi Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(71L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // Give 2 FIRE, 2 WATER, 2 WOOD -> total 6.
        session.player().qiPool().gain(Element.FIRE, 2);
        session.player().qiPool().gain(Element.WATER, 2);
        session.player().qiPool().gain(Element.WOOD, 2);

        // 1. Specific element (fire, amount 3) caps at 2 FIRE -> 0 FIRE, total 4.
        session.activatePlayerAbility("lose_fire", null);
        assertEquals(0, session.player().qiPool().amount(Element.FIRE));
        assertEquals(4, session.player().qiPool().total());

        // 2. Random mode (amount 2) removes 2 Qi across remaining pools -> total 2.
        session.activatePlayerAbility("lose_random", null);
        assertEquals(2, session.player().qiPool().total());

        // 3. Scaled lose_qi (50% of total 2 = 1) removes 1 random Qi -> total 1.
        session.activatePlayerAbility("lose_half", null);
        assertEquals(1, session.player().qiPool().total());
    }
}

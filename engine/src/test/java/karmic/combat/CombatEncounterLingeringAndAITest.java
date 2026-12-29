package karmic.combat;

import karmic.combat.CombatEffects.ActivationRestriction;
import karmic.combat.CombatEffects.CombatLingeringEffect;
import karmic.combat.CombatEvents.DamagePayload;
import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.combat.CombatSnapshot.CombatPhase;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.data.VariablesConfig;
import karmic.data.VariablesLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.EffectTargeting;
import karmic.engine.EngineContracts.LingeringEffectDefinition;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class CombatEncounterLingeringAndAITest {

    private static final CombatConfig DEFAULT_CONFIG = new CombatConfig(10, 10, 1024, 65535);

    @Test
    void loadedEffectsUseIndependentTargetsForPassivesAndBonuses(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("abilities.json");
        java.nio.file.Files.writeString(file, """
            {"abilities":[
              {"id":"passive","name":"Passive","type":"PASSIVE","cost":[],"targetingRules":["SELF"],
               "effects":[{"id":"effect_damage","amount":1,"targeting":"ALL_ENEMIES"}]},
              {"id":"starter","name":"Starter","type":"ACTIVE","cost":[],"targetingRules":["SELF"],
               "effects":[{"id":"defend","amount":1}]},
              {"id":"combo","name":"Combo","type":"ACTIVE","cost":[],"targetingRules":["TARGET_ENEMY"],
               "effects":[{"id":"attack","amount":4},
                 {"id":"next_attack_damage","stacks":1,"targeting":"SELF"},
                 {"id":"effect_damage","amount":2,"targeting":"ALL_ENEMIES"},
                 {"id":"defend","amount":3,"targeting":"ALL_ALLIES"},
                 {"id":"defend","amount":2,"targeting":"SELF",
                  "bonusConditions":{"combinator":"OR","conditions":[{"type":"ID_EQUALS","value":"starter"}]}}]}
            ]}
            """);
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        var result = new ContentLoader(new WarningLog(tempDir.resolve("warnings.log")))
            .loadAbilities(file, registries.ability());
        assertTrue(result.invalidEntries().isEmpty());
        List<Ability> abilities = result.validEntries();
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100, Map.of(), 0, List.of(abilities.get(1), abilities.get(2)), List.of(abilities.get(0))
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Enemy", 20, 10, Map.of(), 0, List.of(), List.of());
        EnemyTemplate allyTemplate = new EnemyTemplate(2, "Ally", 20, 1, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Targets", 1, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(4), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        CombatParticipant ally = session.summonParticipant(CombatSide.PLAYER_SIDE, 1, allyTemplate);
        session.activatePlayerAbility("starter", null);
        session.activatePlayerAbility("combo", 1);

        assertEquals(13, session.participant(1).currentHp());
        assertEquals(17, session.participant(2).currentHp());
        assertEquals(6, session.player().block());
        assertEquals(3, ally.block());
        assertEquals(1, session.player().lingeringEffects().get(0).stacks());
        assertTrue(session.participant(1).lingeringEffects().isEmpty());
        var activation = session.presentationEvents().stream()
            .filter(CombatPresentationEvent.AbilityActivated.class::isInstance)
            .map(CombatPresentationEvent.AbilityActivated.class::cast)
            .filter(event -> event.abilityId().equals("combo")).findFirst().orElseThrow();
        assertEquals(List.of(1), activation.targetEntityIds(), "activation events keep ability-level targets");
    }

    @Test
    void enemyEffectsResolveOverridesRelativeToTheEnemyActor() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        Ability ability = new Ability("enemy_effects", "Enemy Effects", AbilityType.ACTIVE,
            List.of(QiCostTerm.any(1)), Set.of(TargetingRule.SELF), List.of(
                new EffectInvocation("effect_damage", Map.of("amount", 1), EffectTargeting.ALL_ENEMIES),
                new EffectInvocation("defend", Map.of("amount", 2), EffectTargeting.ALL_ALLIES),
                new EffectInvocation("next_attack_damage", Map.of("stacks", 1), EffectTargeting.SELF)
            ));
        EnemyTemplate actor = new EnemyTemplate(1, "Actor", 20, 100, Map.of(Element.FIRE, 1), 1,
            List.of(ability), List.of());
        EnemyTemplate other = new EnemyTemplate(2, "Other", 20, 1, Map.of(), 0, List.of(), List.of());
        PlayerCombatSetup player = new PlayerCombatSetup("Hero", 50, 50, 100, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Enemy Targets", 1, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 2)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(5), player, encounter, Map.of(1, actor, 2, other)
        );
        session.startCombat();
        CombatParticipant ally = session.summonParticipant(CombatSide.PLAYER_SIDE, 1, other);
        session.endPlayerTurn();
        session.executeCurrentEnemyTurn();
        assertEquals(49, session.player().currentHp());
        assertEquals(19, ally.currentHp());
        assertEquals(2, session.participant(1).block());
        assertEquals(2, session.participant(2).block());
        assertEquals(1, session.participant(1).lingeringEffects().get(0).stacks());
        assertTrue(session.player().lingeringEffects().isEmpty());
    }

    @Test
    void encounterPoolLoaderParsesFloor1PoolAndExcludesZeroWeightFromSelection(@TempDir Path tempDir) throws IOException {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        EnemyEncounterPoolLoader loader = new EnemyEncounterPoolLoader(warningLog);

        ContentLoadResult<EnemyEncounterDefinition> result = loader.loadPool(
            Path.of("data", "pools", "enemy_encounters_floor1.json")
        );

        assertTrue(result.invalidEntries().isEmpty());
        assertFalse(result.validEntries().isEmpty());
        assertTrue(EnemyEncounterPoolLoader.selectWeighted(result.validEntries(), new GameRandom(1L)).isPresent());

        // An all-zero-weight pool parses dialogue hooks cleanly and returns empty from weighted selection.
        Path zeroWeightPool = tempDir.resolve("zero_weight_pool.json");
        java.nio.file.Files.writeString(zeroWeightPool, """
            {
              "entries": [
                {
                  "id": 1,
                  "name": "Zero Weight Dialogue",
                  "weight": 0,
                  "spawns": [{ "slot": 1, "enemyID": 1 }],
                  "preDialogue": [
                    { "speakerID": 0, "speakerName": "Player", "text": "Line 1" },
                    { "speakerID": 1, "speakerName": "Foe", "text": "Line 2" }
                  ],
                  "postDialogue": [
                    { "speakerID": 0, "speakerName": "Player", "text": "Done" }
                  ]
                }
              ]
            }
            """);
        ContentLoadResult<EnemyEncounterDefinition> zeroResult = loader.loadPool(zeroWeightPool);
        assertTrue(zeroResult.invalidEntries().isEmpty());
        assertEquals(1, zeroResult.validEntries().size());
        assertEquals(0, zeroResult.validEntries().get(0).weight());
        assertEquals(2, zeroResult.validEntries().get(0).preDialogue().size());
        assertEquals(1, zeroResult.validEntries().get(0).postDialogue().size());
        assertTrue(EnemyEncounterPoolLoader.selectWeighted(zeroResult.validEntries(), new GameRandom(1L)).isEmpty());

        // With positive weights, selection is deterministic for a given seed and skips weight=0.
        EnemyEncounterDefinition w0 = new EnemyEncounterDefinition(1, "Zero", 0, List.of(new EnemySpawn(1, 1)), List.of(), List.of());
        EnemyEncounterDefinition w5 = new EnemyEncounterDefinition(2, "Five", 5, List.of(new EnemySpawn(1, 1)), List.of(), List.of());
        EnemyEncounterDefinition w10 = new EnemyEncounterDefinition(3, "Ten", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of());
        List<EnemyEncounterDefinition> pool = List.of(w0, w5, w10);

        GameRandom rngA = new GameRandom(77L);
        GameRandom rngB = new GameRandom(77L);
        for (int i = 0; i < 20; i++) {
            EnemyEncounterDefinition pickA = EnemyEncounterPoolLoader.selectWeighted(pool, rngA).orElseThrow();
            EnemyEncounterDefinition pickB = EnemyEncounterPoolLoader.selectWeighted(pool, rngB).orElseThrow();
            assertEquals(pickA.id(), pickB.id());
            assertNotEquals(1, pickA.id(), "Weight-0 encounter must never be rolled");
        }
    }

    @Test
    void entityIdsAssignAscendingBySlotAndMonotonicallyIncreaseForSummonsAndAllies() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(EffectRegistries.Definitions.empty());

        // Spawns intentionally listed out of slot order (slot 5 before slot 2).
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Slot Order", 10,
            List.of(new EnemySpawn(5, 2), new EnemySpawn(2, 1)),
            List.of(), List.of()
        );
        EnemyTemplate e1 = new EnemyTemplate(1, "Goblin", 20, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyTemplate e2 = new EnemyTemplate(2, "Orc", 30, 10.0, Map.of(), 0, List.of(), List.of());

        PlayerCombatSetup player = new PlayerCombatSetup("Hero", 50, 50, 20.0, Map.of(), 0, List.of(), List.of());
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(1L), player, encounter, Map.of(1, e1, 2, e2)
        );

        assertEquals(0, session.player().entityId());
        assertEquals(0, session.player().slot());

        // Ascending slot order: slot 2 gets entityId 1, slot 5 gets entityId 2.
        assertEquals(2, session.participant(1).slot());
        assertEquals("Goblin", session.participant(1).name());
        assertEquals(5, session.participant(2).slot());
        assertEquals("Orc", session.participant(2).name());

        // Mid-combat summon on PLAYER_SIDE slot 2 gets monotonically increasing entityId 3.
        CombatParticipant ally = session.summonParticipant(CombatSide.PLAYER_SIDE, 2, e1);
        assertEquals(3, ally.entityId());
        assertEquals(2, ally.slot());
        assertEquals(CombatSide.PLAYER_SIDE, ally.side());

        // Occupied living slot on ENEMY_SIDE (slot 2) is rejected until vacated.
        assertThrows(IllegalStateException.class, () -> session.summonParticipant(CombatSide.ENEMY_SIDE, 2, e2));

        // Once enemy 1 vacates slot 2, summoning into ENEMY_SIDE slot 2 succeeds with monotonically increasing entityId 4.
        session.participant(1).setAlive(false);
        CombatParticipant reinforcement = session.summonParticipant(CombatSide.ENEMY_SIDE, 2, e2);
        assertEquals(4, reinforcement.entityId());
        assertEquals(2, reinforcement.slot());
    }

    @Test
    void selfTriggerGuardCancelsWithoutConsumingChargeAndCrossEffectChainStopsAtDepth10() {
        // 1) Self-trigger test: lingering effect triggers on ON_DAMAGE_DEALT and deals effect damage.
        AtomicInteger selfEffectHits = new AtomicInteger();
        CombatLingeringEffect selfEcho = new CombatLingeringEffect() {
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
        };

        // 2) Cross-effect chain of 12 distinct lingering effects; must stop strictly at depth 10.
        List<LingeringEffectDefinition> chainDefs = new ArrayList<>();
        List<String> chainIds = new ArrayList<>();
        List<Integer> triggeredDepths = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            final int step = i;
            String id = "chain_" + i;
            chainIds.add(id);
            chainDefs.add(new CombatLingeringEffect() {
                @Override
                public String id() {
                    return id;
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
                    // Only trigger for exact step depth so chain_1 -> chain_2 -> ... -> chain_12 fires in order.
                    return payload instanceof DamagePayload dmg && dmg.amount() == step;
                }

                @Override
                public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                    triggeredDepths.add(context.depth());
                    context.dealEffectDamage(context.ownerEntityId(), 1, step + 1);
                }
            });
        }

        List<LingeringEffectDefinition> allLingering = new ArrayList<>();
        allLingering.add(selfEcho);
        allLingering.addAll(chainDefs);

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(BuiltInCombatEffects.attack("atk_1", 1.0)),
            allLingering,
            List.of(),
            List.of(),
            List.of()
        ));

        // Test A: Self-trigger guard
        Ability selfPassive = Ability.withEffectIds("p_self", "Self Echo", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of("self_echo"));
        Ability strike1 = Ability.withEffectIds("a_atk1", "Strike 1", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of("atk_1"));
        EnemyTemplate dummy = new EnemyTemplate(1, "Dummy", 200, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(1, "Guard Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of());

        CombatSession selfSession = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(1L),
            new PlayerCombatSetup("Hero", 100, 100, 100.0, Map.of(), 0, List.of(strike1), List.of(selfPassive)),
            encounter, Map.of(1, dummy)
        );
        selfSession.startCombat();
        selfSession.activatePlayerAbility("a_atk1", 1);

        assertEquals(1, selfEffectHits.get(), "Self-trigger guard must prevent recursive self-activation");
        assertEquals(2, selfSession.player().lingeringEffects().get(0).remainingCharges(),
            "Cancelled self-trigger must not consume an extra charge (3 -> 2)");

        // Test B: Depth-10 chain limit
        Ability chainPassive = Ability.withEffectIds("p_chain", "Chain", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), chainIds);
        CombatSession chainSession = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(1L),
            new PlayerCombatSetup("Hero", 100, 100, 100.0, Map.of(), 0, List.of(strike1), List.of(chainPassive)),
            encounter, Map.of(1, dummy)
        );
        chainSession.startCombat();
        chainSession.activatePlayerAbility("a_atk1", 1);

        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), triggeredDepths,
            "Cross-effect chain must terminate strictly at depth 10");
        // chain_11 and chain_12 were cancelled by depth limit so they must still have their 1 charge intact!
        assertEquals(2, chainSession.player().lingeringEffects().size());
        assertTrue(chainSession.player().lingeringEffects().stream().allMatch(e -> e.remainingCharges() == 1));
    }

    @Test
    void allFiveTargetingRulesAndRestrictionsAndMidCombatReorderingWorkCorrectly() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(
                BuiltInCombatEffects.defend("def_5", 5),
                BuiltInCombatEffects.attack("atk_4", 4),
                BuiltInCombatEffects.directHpChange("heal_6", 6)
            ),
            List.of(),
            List.of(),
            List.of(),
            List.of()
        ));

        Ability selfDefend = Ability.withEffectIds("a_self", "Self Defend", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of("def_5"));
        Ability singleEnemy = Ability.withEffectIds("a_enemy", "Single", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of("atk_4"));
        Ability allEnemies = Ability.withEffectIds("a_all_enemies", "Sweep", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.ALL_ENEMIES), List.of("atk_4"));
        Ability singleAlly = Ability.withEffectIds("a_ally", "Heal Ally", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ALLY), List.of("heal_6"));
        Ability allAllies = Ability.withEffectIds("a_all_allies", "Shield All", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.ALL_ALLIES), List.of("def_5"));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100.0, Map.of(), 0,
            List.of(selfDefend, singleEnemy, allEnemies, singleAlly, allAllies), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Mob", 30, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Targeting", 10, List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(1L), player, encounter, Map.of(1, enemy),
            Map.of("a_self", ActivationRestriction.FIRST_ACTION_ONLY, "a_all_enemies", ActivationRestriction.ONCE_PER_TURN)
        );
        session.startCombat();
        CombatParticipant ally = session.summonParticipant(CombatSide.PLAYER_SIDE, 2, enemy);
        ally.setCurrentHp(10);

        // FIRST_ACTION_ONLY succeeds as first action, fails if attempted later.
        session.activatePlayerAbility("a_self", null);
        assertEquals(5, session.player().block());
        assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("a_self", null));

        // TARGET_ENEMY rejects self/ally, accepts enemy 1.
        assertThrows(IllegalArgumentException.class, () -> session.activatePlayerAbility("a_enemy", 0));
        assertThrows(IllegalArgumentException.class, () -> session.activatePlayerAbility("a_enemy", ally.entityId()));
        session.activatePlayerAbility("a_enemy", 1);
        assertEquals(26, session.participant(1).currentHp());

        // ALL_ENEMIES hits both enemies (and ONCE_PER_TURN blocks second use).
        session.activatePlayerAbility("a_all_enemies", null);
        assertEquals(22, session.participant(1).currentHp());
        assertEquals(26, session.participant(2).currentHp());
        assertThrows(IllegalStateException.class, () -> session.activatePlayerAbility("a_all_enemies", null));

        // TARGET_ALLY rejects self and enemies, heals summoned ally.
        assertThrows(IllegalArgumentException.class, () -> session.activatePlayerAbility("a_ally", 0));
        session.activatePlayerAbility("a_ally", ally.entityId());
        assertEquals(16, ally.currentHp());

        // ALL_ALLIES grants block to both player and ally.
        session.activatePlayerAbility("a_all_allies", null);
        assertEquals(10, session.player().block());
        assertEquals(5, ally.block());

        // Mid-combat ability reordering.
        session.reorderPlayerAbilities(AbilityType.ACTIVE, 0, 2);
        assertEquals("a_self", session.player().activeAbilities().get(2).id());
    }

    @Test
    void baselineEnemyAiExecutesAffordableAbilitiesDeterministicallyAndSupportsExplicitWinAndCleanup() {
        CombatLingeringEffect explicitWinEffect = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "instant_win_on_turn_start";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_TURN_START;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                if (payload instanceof CombatEvents.TurnPayload turn && turn.actorEntityId() == context.ownerEntityId()) {
                    context.triggerExplicitWinCondition("ascension");
                }
            }
        };

        CombatLingeringEffect persistentBuff = new CombatLingeringEffect() {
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
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {}
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(BuiltInCombatEffects.attack("enemy_hit_3", 3.0)),
            List.of(explicitWinEffect, persistentBuff),
            List.of(),
            List.of(),
            List.of()
        ));

        Ability enemyHit = Ability.withEffectIds("e_hit", "Claw", AbilityType.ACTIVE, List.of(QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), List.of("enemy_hit_3"));
        EnemyTemplate enemy = new EnemyTemplate(
            1, "Wolf", 40, 100.0, Map.of(Element.WOOD, 10), 2, List.of(enemyHit), List.of()
        );
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Wolf Fight", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        Ability playerPassives = Ability.withEffectIds(
            "p_win", "Ascend", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of("instant_win_on_turn_start", "persistent_aura")
        );
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 50.0, Map.of(), 0, List.of(), List.of(playerPassives)
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(42L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // Enemy has Speed 100 vs Player Speed 50 -> Enemy goes first, draws 2 Qi, casts Claw (cost 1) twice -> 6 damage!
        assertEquals(CombatSnapshot.CombatPhase.ENEMY_TURN, session.phase());
        session.runEnemyTurnsUntilPlayerTurnOrEnd();

        // Enemy dealt 6 damage (50 -> 44), then on tick 2 enemy went again (44 -> 38), then player's turn started
        // and explicitWinEffect immediately triggered VICTORY!
        assertEquals(CombatOutcome.VICTORY, session.outcome());
        assertEquals(38, session.player().currentHp());
        assertTrue(session.toCombatResolution().victory());
        assertEquals(38, session.toCombatResolution().resultingHp());

        // Non-persistent lingering effect purged at combat end; persistent_aura retained.
        assertEquals(1, session.player().lingeringEffects().size());
        assertEquals("persistent_aura", session.player().lingeringEffects().get(0).effectId());

        // Snapshot is immutable and reflects final combat state.
        CombatSnapshot snap = session.snapshot();
        assertEquals(CombatOutcome.VICTORY, snap.outcome());
        assertEquals(CombatSnapshot.CombatPhase.ENDED, snap.phase());
        assertFalse(session.presentationEvents().isEmpty());
    }

    @Test
    void summonedPlayerSideAllyTakesTurnViaBaselineAiAndTargetsEnemies() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(BuiltInCombatEffects.attack("ally_strike_10", 10.0)),
            List.of(),
            List.of(),
            List.of(),
            List.of()
        ));

        Ability allyStrike = Ability.withEffectIds(
            "ally_hit", "Spirit Strike", AbilityType.ACTIVE, List.of(QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), List.of("ally_strike_10")
        );
        EnemyTemplate allyTemplate = new EnemyTemplate(
            10, "Spirit Fox", 30, 100.0, Map.of(Element.FIRE, 10), 1, List.of(allyStrike), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Bandit", 25, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Ally Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );
        PlayerCombatSetup player = new PlayerCombatSetup("Hero", 50, 50, 50.0, Map.of(), 0, List.of(), List.of());

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(21L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        CombatParticipant ally = session.summonParticipant(CombatSide.PLAYER_SIDE, 1, allyTemplate);
        assertEquals(CombatSide.PLAYER_SIDE, ally.side());

        // End player's turn -> faster ally (Speed 100) acts via baseline AI, draws 1 Qi, and deals 10 damage to enemy!
        session.endPlayerTurn();
        assertEquals(CombatSnapshot.CombatPhase.ENEMY_TURN, session.phase());
        assertEquals(ally.entityId(), session.activeActorEntityId());
        session.executeCurrentEnemyTurn();

        assertEquals(15, session.participant(1).currentHp());
        assertEquals(50, session.player().currentHp());
    }

    @Test
    void playerChoosesQiPaymentForFlexibleCostTermsDuringCombat() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(BuiltInCombatEffects.attack("dual_strike", 8.0)),
            List.of(),
            List.of(),
            List.of(),
            List.of()
        ));

        Ability dualAttack = Ability.withEffectIds(
            "a_dual",
            "Dual Attack",
            AbilityType.ACTIVE,
            List.of(QiCostTerm.singleElement(2), QiCostTerm.singleElement(1)),
            Set.of(TargetingRule.TARGET_ENEMY),
            List.of("dual_strike")
        );
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100.0, Map.of(), 0, List.of(dualAttack), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 30, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Qi Choice", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(5L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.player().qiPool().gain(Element.FIRE, 3);
        session.player().qiPool().gain(Element.EARTH, 2);

        // Invalid payment (all from FIRE violates distinctness of two SINGLE_ELEMENT terms).
        assertThrows(IllegalArgumentException.class, () ->
            session.activatePlayerAbility("a_dual", 1, Map.of(Element.FIRE, 3))
        );

        // Valid player-chosen payment: 1 FIRE + 2 EARTH.
        session.activatePlayerAbility("a_dual", 1, Map.of(Element.FIRE, 1, Element.EARTH, 2));
        assertEquals(22, session.participant(1).currentHp());
        assertEquals(2, session.player().qiPool().amount(Element.FIRE));
        assertEquals(0, session.player().qiPool().amount(Element.EARTH));
    }

    @Test
    void contentLoaderParsesAllQiCostTermsAndRejectsPricedPassives(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("abilities.json");
        java.nio.file.Files.writeString(file, """
            {
              "abilities": [
                {
                  "id": "combo",
                  "name": "Combo",
                  "type": "ACTIVE",
                  "cost": [
                    {"kind": "ELEMENT", "element": "fire", "amount": 1},
                    {"kind": "SINGLE_ELEMENT", "amount": 2, "excludeElements": ["water"]},
                    {"kind": "ANY", "amount": 1}
                  ],
                  "targetingRules": ["TARGET_ENEMY"],
                  "effects": ["atk"]
                },
                {
                  "id": "free-passive",
                  "name": "Free Passive",
                  "type": "PASSIVE",
                  "cost": [],
                  "targetingRules": ["SELF"],
                  "effects": ["atk"]
                },
                {
                  "id": "bad-passive",
                  "name": "Bad Passive",
                  "type": "PASSIVE",
                  "cost": [{"kind": "ANY", "amount": 1}],
                  "targetingRules": ["SELF"],
                  "effects": ["atk"]
                }
              ]
            }
            """);

        WarningLog log = new WarningLog(tempDir.resolve("warnings.log"));
        karmic.data.ContentLoader loader = new karmic.data.ContentLoader(log);
        karmic.engine.EffectRegistry<karmic.engine.EngineContracts.AbilityEffectDefinition> reg = new karmic.engine.EffectRegistry<>();
        reg.initialize(List.of(BuiltInCombatEffects.attack("atk", 5.0)));

        ContentLoadResult<Ability> result = loader.loadAbilities(file, reg);
        assertEquals(2, result.validEntries().size());
        assertEquals(1, result.invalidEntries().size());
        Ability combo = result.validEntries().get(0);
        assertEquals(List.of(
            QiCostTerm.element(Element.FIRE, 1),
            QiCostTerm.singleElement(2, Set.of(Element.WATER)),
            QiCostTerm.any(1)
        ), combo.cost());
        assertTrue(result.validEntries().get(1).cost().isEmpty());
    }

    @Test
    void loadedBonusMatchesAnyPreviousIdConditionOnce(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("abilities.json");
        java.nio.file.Files.writeString(file, """
            {"abilities":[
              {"id":"fire_sword","name":"Fire Sword","type":"ACTIVE","cost":[],
               "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":1}]},
              {"id":"sword_stab","name":"Stab","type":"ACTIVE","cost":[],
               "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":1}]},
              {"id":"stone","name":"Stone","type":"ACTIVE","cost":[],
               "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":1}]},
              {"id":"axe","name":"Axe","type":"ACTIVE","cost":[],
               "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":1}]},
              {"id":"SWORD_upper","name":"Upper","type":"ACTIVE","cost":[],
               "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":1}]},
              {"id":"combo","name":"Combo","type":"ACTIVE","cost":[],
               "targetingRules":["TARGET_ENEMY"],"effects":[
                 {"id":"attack","amount":2},
                 {"id":"attack","amount":4,"bonusConditions":{"combinator":"OR","conditions":[
                   {"type":"ID_EQUALS","value":"stone"},
                   {"type":"ID_EQUALS","value":"fire_sword"},
                   {"type":"ID_CONTAINS","value":"sword"},
                   {"type":"ID_EQUALS","value":"axe"}
                 ]}}
               ]}
            ]}
            """);
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        ContentLoadResult<Ability> loaded = new karmic.data.ContentLoader(
            new WarningLog(tempDir.resolve("warnings.log"))
        ).loadAbilities(file, registries.ability());
        assertTrue(loaded.invalidEntries().isEmpty());
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100, Map.of(), 0, loaded.validEntries(), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Conditions", 1, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(1), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("combo", 1);
        assertEquals(98, session.participant(1).currentHp());
        session.activatePlayerAbility("fire_sword", 1);
        session.activatePlayerAbility("combo", 1);
        assertEquals(91, session.participant(1).currentHp());
        session.activatePlayerAbility("sword_stab", 1);
        session.activatePlayerAbility("combo", 1);
        assertEquals(84, session.participant(1).currentHp());
        session.activatePlayerAbility("stone", 1);
        session.activatePlayerAbility("combo", 1);
        assertEquals(77, session.participant(1).currentHp());
        session.activatePlayerAbility("axe", 1);
        session.activatePlayerAbility("combo", 1);
        assertEquals(70, session.participant(1).currentHp());
        session.activatePlayerAbility("SWORD_upper", 1);
        session.activatePlayerAbility("combo", 1);
        assertEquals(67, session.participant(1).currentHp());
    }

    @Test
    void loadedPreviousAbilityBonusExecutesAfterNormalEffects(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("abilities.json");
        java.nio.file.Files.writeString(file, """
            {"abilities":[
              {"id":"starter","name":"Starter","type":"ACTIVE","cost":[],
               "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":2}]},
              {"id":"combo","name":"Combo","type":"ACTIVE","cost":[],
               "targetingRules":["TARGET_ENEMY"],"effects":[
                 {"id":"attack","amount":3},
                 {"id":"attack","amount":4,"bonusConditions":{"combinator":"OR","conditions":[
                   {"type":"ID_EQUALS","value":"starter"}
                 ]}}
               ]}
            ]}
            """);
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        ContentLoadResult<Ability> loaded = new karmic.data.ContentLoader(
            new WarningLog(tempDir.resolve("warnings.log"))
        ).loadAbilities(file, registries.ability());
        assertEquals(2, loaded.validEntries().size());
        assertTrue(loaded.invalidEntries().isEmpty());
        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100, Map.of(), 0, loaded.validEntries(), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 30, 10, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Bonus Test", 1, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(1), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("starter", 1);
        session.activatePlayerAbility("combo", 1);
        assertEquals(21, session.participant(1).currentHp());
    }

    @Test
    void basicAttackFromAbilitiesJsonDealsThreeAttackDamage(@TempDir Path tempDir) throws IOException {
        WarningLog log = new WarningLog(tempDir.resolve("warnings.log"));
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        karmic.data.ContentLoader loader = new karmic.data.ContentLoader(log);
        ContentLoadResult<Ability> loaded = loader.loadAbilities(
            Path.of("data", "abilities.json"), registries.ability()
        );

        Ability basicAttack = loaded.validEntries().stream()
            .filter(a -> a.id().equals("basic_1_attack"))
            .findFirst()
            .orElseThrow(() -> new AssertionError("basic_1_attack should load validly from data/abilities.json"));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100.0, Map.of(Element.FIRE, 10), 1, List.of(basicAttack), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 20, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Basic Attack Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(1L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        session.activatePlayerAbility("basic_1_attack", 1);

        assertEquals(17, session.participant(1).currentHp(), "basic_1_attack must deal 3 Attack damage (20 -> 17)");
        assertEquals(0, session.player().qiPool().total(), "basic_1_attack must spend 1 ANY Qi");
    }

    @Test
    void realmOnePlayerWith100HpDefeatsRealmOneEnemyWith5HpUsingBasicAttack(@TempDir Path tempDir) throws IOException {
        WarningLog log = new WarningLog(tempDir.resolve("warnings.log"));
        VariablesConfig variables = new VariablesLoader(log).load(Path.of("data", "variables.json"));
        CombatConfig combatConfig = CombatConfig.fromVariables(variables);
        int realm1BaseQiDraw = combatConfig.baseQiDrawnForRealm(1);
        double startingSpeed = variables.requireInt("player_starting_speed");

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        ContentLoader loader = new ContentLoader(log);
        ContentLoadResult<Ability> loaded = loader.loadAbilities(
            Path.of("data", "abilities.json"), registries.ability()
        );
        Ability basicAttack = loaded.validEntries().stream()
            .filter(a -> a.id().equals("basic_1_attack"))
            .findFirst()
            .orElseThrow(() -> new AssertionError("basic_1_attack should load validly from data/abilities.json"));

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Player", 100, 100, startingSpeed, Map.of(), realm1BaseQiDraw, List.of(basicAttack), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(
            1, "Opponent", 5, startingSpeed, Map.of(), realm1BaseQiDraw, List.of(basicAttack), List.of()
        );
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Realm 1 Duel", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            combatConfig, registries, new GameRandom(1L), player, encounter, Map.of(1, enemy)
        );
        assertEquals(2, session.participants().size());
        assertEquals(1, session.player().activeAbilities().size());
        assertEquals("basic_1_attack", session.player().activeAbilities().get(0).id());
        assertTrue(session.player().passiveAbilities().isEmpty());
        assertEquals(1, session.participant(1).activeAbilities().size());
        assertEquals("basic_1_attack", session.participant(1).activeAbilities().get(0).id());
        assertTrue(session.participant(1).passiveAbilities().isEmpty());

        session.startCombat();
        int guard = 0;
        while (session.outcome() == CombatOutcome.ONGOING && guard++ < 100) {
            if (session.phase() == CombatPhase.ENEMY_TURN) {
                session.executeCurrentEnemyTurn();
            } else {
                while (session.outcome() == CombatOutcome.ONGOING
                    && session.phase() == CombatPhase.AWAITING_PLAYER_ACTION
                    && session.player().qiPool().total() > 0) {
                    session.activatePlayerAbility("basic_1_attack", 1);
                }
                if (session.outcome() == CombatOutcome.ONGOING && session.phase() == CombatPhase.AWAITING_PLAYER_ACTION) {
                    session.endPlayerTurn();
                }
            }
        }

        assertEquals(CombatOutcome.VICTORY, session.outcome());
        assertEquals(CombatOutcome.VICTORY, session.snapshot().outcome());
        assertTrue(session.toCombatResolution().victory());
        assertTrue(session.player().isAlive());
        assertFalse(session.participant(1).isAlive());
        assertEquals(0, session.participant(1).currentHp());
    }

    @Test
    void nextHealDamageConsumesOneStackPerHealIncludingOverhealAndDealsEffectDamage() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability stack1 = new Ability(
            "stack1", "Stack 1", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(new EffectInvocation("next_heal_damage", Map.of("stacks", 1)))
        );
        Ability stack2 = new Ability(
            "stack2", "Stack 2", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(new EffectInvocation("apply_lingering", Map.of("lingeringId", "next_heal_damage", "stacks", 2)))
        );
        Ability healSelf7 = new Ability(
            "heal7", "Heal 7", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(new EffectInvocation("direct_hp", Map.of("amount", 7)))
        );
        Ability healSelf6 = new Ability(
            "heal6", "Heal 6", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(new EffectInvocation("direct_hp", Map.of("amount", 6)))
        );
        Ability healSelf4 = new Ability(
            "heal4", "Heal 4", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(new EffectInvocation("direct_hp", Map.of("amount", 4)))
        );
        Ability healEnemy = new Ability(
            "heal_enemy", "Heal Enemy", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(new EffectInvocation("direct_hp", Map.of("amount", 5)))
        );
        Ability prepEnemy = new Ability(
            "prep_enemy", "Prep Enemy", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(
                new EffectInvocation("defend", Map.of("amount", 3)),
                new EffectInvocation("apply_status", Map.of("statusId", "vulnerable", "stacks", 2))
            )
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 45, 50, 100.0, Map.of(), 0,
            List.of(stack1, stack2, healSelf7, healSelf6, healSelf4, healEnemy, prepEnemy), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 30, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Next Heal Damage", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(1L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();

        // Give enemy 3 Block and 2 Vulnerable to confirm Effect damage is blocked by Block and ignores Vulnerable.
        session.activatePlayerAbility("prep_enemy", 1);
        assertEquals(3, session.participant(1).block());
        assertEquals(2, session.participant(1).status("vulnerable").stacks());

        // Stack next_heal_damage: 1 + 2 = 3 stacks.
        session.activatePlayerAbility("stack1", null);
        session.activatePlayerAbility("stack2", null);
        assertEquals(3, session.player().lingeringEffects().get(0).stacks());

        // Partial overheal (45 -> 50, attempted 7): consumes 1 stack (3 -> 2), deals 7 Effect damage (3 blocked, 4 HP).
        session.activatePlayerAbility("heal7", null);
        assertEquals(50, session.player().currentHp());
        assertEquals(2, session.player().lingeringEffects().get(0).stacks());
        assertEquals(0, session.participant(1).block());
        assertEquals(26, session.participant(1).currentHp());

        // Full-HP heal (50 -> 50, attempted 6): still triggers, consumes 1 stack (2 -> 1), deals 6 Effect damage.
        session.activatePlayerAbility("heal6", null);
        assertEquals(1, session.player().lingeringEffects().get(0).stacks());
        assertEquals(20, session.participant(1).currentHp());

        // Healing an enemy does not trigger the player's next_heal_damage.
        session.activatePlayerAbility("heal_enemy", 1);
        assertEquals(1, session.player().lingeringEffects().get(0).stacks());
        assertEquals(25, session.participant(1).currentHp());

        // Final stack consumed (1 -> 0): expires effect and deals 4 Effect damage (25 -> 21).
        session.activatePlayerAbility("heal4", null);
        assertTrue(session.player().lingeringEffects().isEmpty());
        assertEquals(21, session.participant(1).currentHp());

        // Subsequent heal with no stacks remaining deals no damage.
        session.activatePlayerAbility("heal4", null);
        assertEquals(21, session.participant(1).currentHp());
    }

    @Test
    void nextHealDamageTargetsRandomLivingEnemyDeterministically() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        Ability stack3 = new Ability(
            "stack3", "Stack 3", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(new EffectInvocation("next_heal_damage", Map.of("stacks", 3)))
        );
        Ability heal5 = new Ability(
            "heal5", "Heal 5", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(new EffectInvocation("direct_hp", Map.of("amount", 5)))
        );
        Ability killEnemy = new Ability(
            "kill", "Kill", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(new EffectInvocation("effect_damage", Map.of("amount", 50)))
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 50, 50, 100.0, Map.of(), 0, List.of(stack3, heal5, killEnemy), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 30, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Random Enemy", 10,
            List.of(new EnemySpawn(1, 1), new EnemySpawn(2, 1), new EnemySpawn(3, 1)),
            List.of(), List.of()
        );

        CombatSession run1 = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(42L), player, encounter, Map.of(1, enemy)
        );
        CombatSession run2 = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(42L), player, encounter, Map.of(1, enemy)
        );

        for (CombatSession session : List.of(run1, run2)) {
            session.startCombat();
            session.activatePlayerAbility("kill", 1);
            assertFalse(session.participant(1).isAlive());
            session.activatePlayerAbility("stack3", null);
            session.activatePlayerAbility("heal5", null);
            session.activatePlayerAbility("heal5", null);
            session.activatePlayerAbility("heal5", null);
        }

        // Defeated enemy (id 1) stays at 0 HP; total damage dealt to living enemies (ids 2 & 3) is 15.
        assertEquals(0, run1.participant(1).currentHp());
        int totalDamage = (30 - run1.participant(2).currentHp()) + (30 - run1.participant(3).currentHp());
        assertEquals(15, totalDamage);
        // Same seed produces identical random target selection.
        assertEquals(run1.participant(2).currentHp(), run2.participant(2).currentHp());
        assertEquals(run1.participant(3).currentHp(), run2.participant(3).currentHp());
    }
}

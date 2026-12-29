package karmic.desktop;

import karmic.combat.BuiltInCombatDifficultyEffects;
import karmic.combat.CombatSession;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.data.EngineDataBootstrap;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.GameRandom;
import karmic.localization.Localization;
import karmic.map.FloorMapGenerator;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.PermanentUpgradeNode;
import karmic.meta.PreRunUpgradeEffects;
import karmic.meta.RunHistory;
import karmic.meta.SaveDataSnapshot;
import karmic.meta.SaveDataStore;
import karmic.run.CombatResolution;
import karmic.run.EncounterResolution;
import karmic.run.NodeContent;
import karmic.run.NodeContentGenerator;
import karmic.run.NonCombatEncounterModels.EncounterEffect;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.RecoveryHealModifier;
import karmic.run.RewardQuality;
import karmic.run.RunConfig;
import karmic.run.RunPhase;
import karmic.run.RunSaveCoordinator;
import karmic.run.RunSaveCoordinator.ContinueRunResult;
import karmic.run.RunSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class DesktopBootstrapTest {
    @Test
    void resolvesProjectRootFromRootAndSubmoduleDirectories() {
        Path root = Path.of("").toAbsolutePath().normalize();
        assertEquals(root, DesktopLauncher.resolveProjectRoot(new String[0], root));
        assertEquals(root, DesktopLauncher.resolveProjectRoot(new String[0], root.resolve("desktop")));
    }

    @Test
    void parsesSmokeTestExitFrameFlags() {
        assertEquals(0, DesktopLauncher.resolveAutoExitFrames(new String[0]));
        assertEquals(3, DesktopLauncher.resolveAutoExitFrames(new String[] {"--smoke-test"}));
        assertEquals(5, DesktopLauncher.resolveAutoExitFrames(new String[] {"--auto-exit-frames", "5"}));
    }

    @Test
    void desktopModuleBootstrapsHeadlessEngineWithExternalData(@TempDir Path tempRoot) throws IOException {
        copyLiveProjectData(tempRoot);

        EngineDataBootstrap bootstrap = EngineDataBootstrap.start(
            tempRoot,
            KarmicDesktopApp.bootstrapDefinitions()
        );

        assertTrue(bootstrap.effectRegistries().isInitialized());
        assertEquals(7, bootstrap.variables().requireInt("total_floors"));
        assertTrue(bootstrap.talents().invalidEntries().isEmpty());
        assertTrue(bootstrap.talents().validEntries().size() >= 4);
        assertEquals(
            "Sturdy Constitution",
            bootstrap.localization().text(Localization.talentNameKey("sturdy_constitution"))
        );
        assertFalse(Files.readString(tempRoot.resolve("logs").resolve("warnings.log")).contains("talents.json"));
        assertTrue(bootstrap.enemies().invalidEntries().isEmpty());
        assertEquals(20, bootstrap.enemies().validEntries().size());
        assertEquals(7, bootstrap.enemyEncounterPools().size());
        assertEquals(7, bootstrap.validEnemyEncounterPools().get(1).size());
        assertTrue(bootstrap.isFloorCombatAvailable(1));
        for (int floor = 2; floor <= 7; floor++) {
            assertTrue(bootstrap.enemyEncounterPools().get(floor).invalidEntries().isEmpty());
            assertTrue(bootstrap.validEnemyEncounterPools().get(floor).isEmpty());
            assertFalse(bootstrap.isFloorCombatAvailable(floor));
        }

        assertEquals(
            "Wandering Swordsman",
            bootstrap.localization().text(Localization.enemyNameKey(2))
        );
        assertFalse(bootstrap.localization().text(Localization.abilityNameKey("basic_1_attack")).isBlank());
        Localization frenchFallback = bootstrap.loadLocalization(Locale.FRENCH);
        assertEquals("Wandering Swordsman", frenchFallback.text(Localization.enemyNameKey(2)));

        assertTrue(bootstrap.upgrades().invalidEntries().isEmpty());
        assertTrue(bootstrap.difficultyModifiers().invalidEntries().isEmpty());
        assertEquals(12, bootstrap.upgradeTree().size());
        assertEquals(3, bootstrap.upgradeTree().difficultyModifiers().size());
        assertTrue(bootstrap.effectRegistries().upgradeAndModifier()
            .find(PreRunUpgradeEffects.ADD_MAX_HP).isPresent());
        assertTrue(bootstrap.effectRegistries().upgradeAndModifier()
            .find(PreRunUpgradeEffects.REDUCE_ROOT_REROLL_BASE_COST).isPresent());
        assertTrue(bootstrap.effectRegistries().upgradeAndModifier()
            .find(BuiltInCombatDifficultyEffects.ENEMY_MAX_HP_PERCENT).isPresent());
        assertTrue(bootstrap.effectRegistries().upgradeAndModifier()
            .find(BuiltInCombatDifficultyEffects.ENEMY_SPEED_PERCENT).isPresent());
        assertTrue(Files.isRegularFile(tempRoot.resolve("logs").resolve("warnings.log")));
    }

    @Test
    void enemyEncounterPoolCrossValidatesUnknownEnemyIdsAndMaxSpawnLimit(@TempDir Path tempRoot)
        throws IOException {
        copyLiveProjectData(tempRoot);
        Files.writeString(
            tempRoot.resolve("data").resolve("pools").resolve("enemy_encounters_floor1.json"),
            """
            {
              "entries": [
                {
                  "id": 1,
                  "name": "Valid Duel",
                  "weight": 5,
                  "spawns": [{ "slot": 1, "enemyID": 2 }]
                },
                {
                  "id": 2,
                  "name": "Event-Only Boss",
                  "weight": 0,
                  "spawns": [{ "slot": 1, "enemyID": 16 }]
                },
                {
                  "id": 3,
                  "name": "Missing Enemy Template",
                  "weight": 10,
                  "spawns": [{ "slot": 1, "enemyID": 999 }]
                },
                {
                  "id": 4,
                  "name": "Too Many Enemies",
                  "weight": 10,
                  "spawns": [
                    { "slot": 1, "enemyID": 15 },
                    { "slot": 2, "enemyID": 15 },
                    { "slot": 3, "enemyID": 15 },
                    { "slot": 4, "enemyID": 15 },
                    { "slot": 5, "enemyID": 15 },
                    { "slot": 6, "enemyID": 15 },
                    { "slot": 7, "enemyID": 15 },
                    { "slot": 8, "enemyID": 15 },
                    { "slot": 9, "enemyID": 15 },
                    { "slot": 10, "enemyID": 15 },
                    { "slot": 11, "enemyID": 15 }
                  ]
                }
              ]
            }
            """
        );

        EngineDataBootstrap bootstrap = EngineDataBootstrap.start(tempRoot);
        var floor1Result = bootstrap.enemyEncounterPools().get(1);
        assertEquals(2, floor1Result.validEntries().size());
        assertEquals(2, floor1Result.invalidEntries().size());

        String warnings = Files.readString(bootstrap.warningLog().path());
        assertTrue(warnings.contains("unknown enemyID: 999"));
        assertTrue(warnings.contains("exceeds max_enemies_per_combat (10)"));

        NodeContentGenerator generator = bootstrap.nodeContentGenerator();
        FloorMapGenerator.Node combatNode = new FloorMapGenerator.Node("f1-c1", 1, 0, NodeCategory.COMBAT);
        GameRandom random = new GameRandom(123L);
        for (int i = 0; i < 20; i++) {
            NodeContent generated = generator.generate(1, combatNode, random);
            EnemyEncounterDefinition selected = generated.enemyEncounter().orElseThrow();
            assertEquals(1, selected.id(), "Only positive-weight valid encounter should be rolled");
            assertNotEquals(2, selected.id(), "weight = 0 encounter must never be rolled on COMBAT nodes");
        }
    }

    @Test
    void combatNodeHandoffAppliesDifficultyModifiersSupportsCheckpointRestoreAndResolvesRewards(
        @TempDir Path tempRoot
    ) throws IOException {
        copyLiveProjectData(tempRoot);
        Files.writeString(
            tempRoot.resolve("data").resolve("pools").resolve("enemy_encounters_floor1.json"),
            """
            {
              "entries": [
                {
                  "id": 10,
                  "name": "Farmer Skirmish",
                  "weight": 10,
                  "spawns": [{ "slot": 1, "enemyID": 3 }],
                  "preDialogue": [{ "speakerID": 3, "text": "Stay off my field!" }],
                  "postDialogue": []
                }
              ]
            }
            """
        );

        EngineDataBootstrap bootstrap = EngineDataBootstrap.start(tempRoot);
        MetaProgressionState meta = new MetaProgressionState(bootstrap.upgradeTree());
        int totalTreeCost = bootstrap.upgradeTree().nodesInTopologicalOrder().stream()
            .mapToInt(PermanentUpgradeNode::cost)
            .sum();
        meta.earnKarma(totalTreeCost);
        for (PermanentUpgradeNode node : bootstrap.upgradeTree().nodesInTopologicalOrder()) {
            meta.purchaseUpgrade(node.id());
        }
        meta.activateDifficultyModifier("difficulty_1");
        meta.activateDifficultyModifier("difficulty_2");

        RunConfig combatOnlyConfig = singleCategoryConfig(bootstrap.runConfig(), NodeCategory.COMBAT);
        InitializedRunState initialState = new InitializedRunState(
            77L,
            new Realm(1, 2, 0),
            55,
            55,
            20.0,
            Map.of(
                Element.METAL, 5,
                Element.WOOD, 5,
                Element.WATER, 5,
                Element.FIRE, 5,
                Element.EARTH, 5
            ),
            0,
            List.of(),
            meta.activeOwnedUpgradesInOrder(),
            meta.activeDifficultyModifierIds(),
            List.of("basic_1_attack"),
            List.of(),
            List.of()
        );

        RunSession run = bootstrap.createRunSession(
            "combat-handoff-save-restore",
            initialState,
            meta,
            new GameRandom(77L),
            combatOnlyConfig,
            Set.of(),
            RecoveryHealModifier.identity(),
            List.of()
        );

        String combatNodeId = run.availableNextNodeIds().getFirst();
        NodeContent entered = run.enterNode(combatNodeId);
        assertEquals(10, entered.enemyEncounterId().orElseThrow());

        // Save mid-combat checkpoint and restore via RunSaveCoordinator + bootstrap.runDependencies().
        Path saveFile = tempRoot.resolve("saves").resolve("profile.json");
        RunSaveCoordinator coordinator = new RunSaveCoordinator(new SaveDataStore(), bootstrap.warningLog());
        RunHistory history = new RunHistory();
        coordinator.saveCheckpoint(saveFile, run, meta, history);

        SaveDataSnapshot loaded = coordinator.store().load(saveFile).orElseThrow();
        MetaProgressionState restoredMeta = loaded.toMetaProgressionState(bootstrap.upgradeTree());
        RunSaveCoordinator.RunDependencies combatDeps = new RunSaveCoordinator.RunDependencies(
            combatOnlyConfig,
            bootstrap.rewardPoolCatalog(),
            bootstrap.abilitiesById(),
            bootstrap.validNonCombatEncounterPools(),
            bootstrap.nodeContentGenerator(),
            RecoveryHealModifier.identity(),
            bootstrap.rewardClaimHandler(),
            List.of()
        );
        RunSession restoredRun = assertInstanceOf(
            ContinueRunResult.Restored.class,
            coordinator.tryContinueRun(saveFile, loaded, restoredMeta, combatDeps)
        ).session();

        CombatSession unstarted = bootstrap.createCombatSession(restoredRun, "Cultivator");
        assertEquals(1, unstarted.snapshot().preDialogue().size());
        // Before startCombat(), Farmer (enemyId 3) has base 40 HP and 10.0 Speed.
        assertEquals(40, unstarted.participant(1).maxHp());
        assertEquals(10.0, unstarted.participant(1).speed(), 1e-9);

        unstarted.startCombat();
        // After startCombat(), difficulty_1 (+10% HP) and difficulty_2 (+10% Speed) apply once: 44 HP, 11.0 Speed.
        assertEquals(44, unstarted.participant(1).maxHp());
        assertEquals(44, unstarted.participant(1).currentHp());
        assertEquals(11.0, unstarted.participant(1).speed(), 1e-9);
        assertEquals("Cultivator", unstarted.player().name());

        restoredRun.resolveCombat(CombatResolution.victory(50));
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, restoredRun.phase());
        assertEquals(RewardQuality.MEDIUM, restoredRun.pendingRewardOffering().orElseThrow().quality());
    }

    @Test
    void eventTriggeredWeightZeroEnemyEncounterHandsOffToCombatSession(@TempDir Path tempRoot)
        throws IOException {
        copyLiveProjectData(tempRoot);
        Files.writeString(
            tempRoot.resolve("data").resolve("pools").resolve("enemy_encounters_floor1.json"),
            """
            {
              "entries": [
                {
                  "id": 1,
                  "name": "Regular Fight",
                  "weight": 1,
                  "spawns": [{ "slot": 1, "enemyID": 2 }]
                },
                {
                  "id": 99,
                  "name": "Event-Only Guardian",
                  "weight": 0,
                  "spawns": [{ "slot": 1, "enemyID": 16 }]
                }
              ]
            }
            """
        );

        EngineDataBootstrap bootstrap = EngineDataBootstrap.start(tempRoot);
        RunConfig encounterOnlyConfig = new RunConfig(
            7,
            new FloorMapGenerator.MapConfig(2, 2, 1, 1, 1, 1),
            Map.of(
                NodeCategory.COMBAT, 0,
                NodeCategory.BOUNTY, 0,
                NodeCategory.ENCOUNTER, 100,
                NodeCategory.RECOVERY, 1
            ),
            bootstrap.runConfig().baseCultivationPointsPerNode(),
            bootstrap.runConfig().baseKarmaPointsPerNode(),
            bootstrap.runConfig().karmaPointsOnVictory(),
            bootstrap.runConfig().karmaPointsOnDefeat(),
            bootstrap.runConfig().realmBreakthroughThresholds()
        );
        InitializedRunState initialState = new InitializedRunState(
            19L,
            new Realm(1, 2, 0),
            55,
            55,
            20.0,
            Map.of(),
            0,
            List.of(),
            List.of(),
            Set.of(),
            List.of("basic_1_attack"),
            List.of(),
            List.of()
        );
        RunSession run = bootstrap.createRunSession(
            "event-combat-handoff",
            initialState,
            new MetaProgressionState(bootstrap.upgradeTree()),
            new GameRandom(19L),
            encounterOnlyConfig,
            Set.of(),
            RecoveryHealModifier.identity(),
            List.of()
        );

        String encounterNodeId = run.availableNextNodeIds().getFirst();
        run.enterNode(encounterNodeId);

        EncounterOption fightOption = new EncounterOption(
            1,
            "Challenge Guardian",
            List.of(EncounterEffect.startEnemyEncounter(99)),
            List.of()
        );
        EncounterResolution resolution = bootstrap.encounterOptionResolver()
            .resolveOption(fightOption, run.currentFloor(), run.random());
        run.resolveEncounter(resolution);

        CombatSession combat = bootstrap.startCombatForCurrentNode(run);
        assertEquals(99, combat.snapshot().encounterId());
        assertEquals("Event-Only Guardian", combat.snapshot().encounterName());
        assertEquals(250, combat.participant(1).maxHp());
    }

    @Test
    void unauthoredHigherFloorCombatFailsExplicitlyOnEntryWithoutCorruptingRunState(@TempDir Path tempRoot)
        throws IOException {
        copyLiveProjectData(tempRoot);
        EngineDataBootstrap bootstrap = EngineDataBootstrap.start(tempRoot);

        RunConfig shortFloorsCombatConfig = new RunConfig(
            7,
            new FloorMapGenerator.MapConfig(1, 1, 1, 1, 1, 1),
            Map.of(
                NodeCategory.COMBAT, 100,
                NodeCategory.BOUNTY, 0,
                NodeCategory.ENCOUNTER, 0,
                NodeCategory.RECOVERY, 0
            ),
            bootstrap.runConfig().baseCultivationPointsPerNode(),
            bootstrap.runConfig().baseKarmaPointsPerNode(),
            bootstrap.runConfig().karmaPointsOnVictory(),
            bootstrap.runConfig().karmaPointsOnDefeat(),
            bootstrap.runConfig().realmBreakthroughThresholds()
        );
        InitializedRunState initialState = new InitializedRunState(
            303L,
            new Realm(1, 2, 0),
            55,
            55,
            20.0,
            Map.of(),
            0,
            List.of(),
            List.of(),
            Set.of(),
            List.of("basic_1_attack"),
            List.of(),
            List.of()
        );
        RunSession run = bootstrap.createRunSession(
            "floor1-to-floor2-gate",
            initialState,
            new MetaProgressionState(bootstrap.upgradeTree()),
            new GameRandom(303L),
            shortFloorsCombatConfig,
            Set.of(),
            RecoveryHealModifier.identity(),
            List.of()
        );

        // Complete all Floor 1 combat nodes (column 1 + floor-1-end) cleanly.
        Set<Integer> seenFloor1Encounters = new HashSet<>();
        while (run.currentFloor() == 1) {
            String nextId = run.availableNextNodeIds().getFirst();
            assertTrue(run.isCombatNodeAvailable(nextId));
            assertTrue(run.revealedEnemyEncounter(nextId).isEmpty());
            NodeContent content = run.enterNode(nextId);
            assertEquals(content.enemyEncounterId().orElseThrow(), run.revealedEnemyEncounter(nextId).orElseThrow().id());
            seenFloor1Encounters.add(content.enemyEncounterId().orElseThrow());
            CombatSession combat = bootstrap.startCombatForCurrentNode(run, "Hero");
            assertEquals(content.enemyEncounterId().orElseThrow(), combat.snapshot().encounterId());
            run.resolveCombat(CombatResolution.victory(run.currentHp()));
            if (run.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
                run.declineRewards();
            }
        }
        assertFalse(seenFloor1Encounters.isEmpty());
        assertEquals(2, run.currentFloor());
        assertEquals(RunPhase.BETWEEN_NODES, run.phase());

        // Floor 2 is unauthored (entries: []); isCombatNodeAvailable gates it and entering fails explicitly
        // with floor & node context while preserving clean BETWEEN_NODES state.
        String floor2CombatNodeId = run.availableNextNodeIds().getFirst();
        assertFalse(run.isCombatNodeAvailable(floor2CombatNodeId));
        String startNodeBeforeAttempt = run.currentNodeId();
        List<String> enteredBeforeAttempt = run.nodesEntered();
        IllegalStateException error = assertThrows(
            IllegalStateException.class,
            () -> run.enterNode(floor2CombatNodeId)
        );
        assertTrue(error.getMessage().contains("floor 2"));
        assertTrue(error.getMessage().contains(floor2CombatNodeId));
        assertEquals(RunPhase.BETWEEN_NODES, run.phase());
        assertEquals(startNodeBeforeAttempt, run.currentNodeId());
        assertEquals(enteredBeforeAttempt, run.nodesEntered());

        // If a saved run entered a combat node whose floor pool is later emptied, RunSaveCoordinator
        // classifies it as a StaleRun rather than restoring into an unavailable combat node.
        Path staleSave = tempRoot.resolve("saves").resolve("stale-check.json");
        RunSaveCoordinator coordinator = new RunSaveCoordinator(new SaveDataStore(), bootstrap.warningLog());
        RunHistory history = new RunHistory();
        MetaProgressionState staleMeta = new MetaProgressionState(bootstrap.upgradeTree());
        coordinator.saveCheckpoint(staleSave, run, staleMeta, history);
        SaveDataSnapshot savedSnapshot = coordinator.store().load(staleSave).orElseThrow();
        RunSaveCoordinator.RunDependencies emptyPoolDeps = new RunSaveCoordinator.RunDependencies(
            shortFloorsCombatConfig,
            bootstrap.rewardPoolCatalog(),
            bootstrap.abilitiesById(),
            bootstrap.validNonCombatEncounterPools(),
            NodeContentGenerator.weightedCombatEncounters(Map.of()),
            RecoveryHealModifier.identity(),
            bootstrap.rewardClaimHandler(),
            List.of()
        );
        ContinueRunResult staleResult = coordinator.tryContinueRun(
            staleSave,
            savedSnapshot,
            savedSnapshot.toMetaProgressionState(bootstrap.upgradeTree()),
            emptyPoolDeps
        );
        assertInstanceOf(ContinueRunResult.StaleRun.class, staleResult);
    }

    @Test
    void floorMapEndNodeIsAlwaysBossAndRegularColumnsNeverRollBoss() {
        FloorMapGenerator generator = new FloorMapGenerator();
        FloorMapGenerator.MapConfig mapConfig = new FloorMapGenerator.MapConfig(4, 4, 2, 3, 1, 2);
        List<FloorMapGenerator.FloorMap> maps = generator.generateRunMaps(
            FloorMapGenerator.STANDARD_TOTAL_FLOORS,
            new GameRandom(42L),
            mapConfig,
            FloorMapGenerator.defaultCategoryWeights()
        );

        assertEquals(FloorMapGenerator.STANDARD_TOTAL_FLOORS, maps.size());
        for (FloorMapGenerator.FloorMap map : maps) {
            assertEquals(NodeCategory.BOSS, map.end().category(), "End node must always be BOSS");
            for (List<FloorMapGenerator.Node> column : map.columns()) {
                for (FloorMapGenerator.Node node : column) {
                    assertNotEquals(
                        NodeCategory.BOSS,
                        node.category(),
                        "Regular column node must never roll BOSS"
                    );
                }
            }
        }

        Map<NodeCategory, Integer> illegalBossWeight = new EnumMap<>(FloorMapGenerator.defaultCategoryWeights());
        illegalBossWeight.put(NodeCategory.BOSS, 10);
        assertThrows(
            IllegalArgumentException.class,
            () -> generator.generate(1, new GameRandom(1L), mapConfig, illegalBossWeight)
        );
    }

    @Test
    void bossNodeUsesBossPoolWhenPopulatedAndFallsBackWhenEmpty(@TempDir Path tempRoot) throws IOException {
        copyLiveProjectData(tempRoot);
        Path regularPoolFile = tempRoot.resolve("data").resolve("pools").resolve("enemy_encounters_floor1.json");
        Path bossPoolFile = tempRoot.resolve("data").resolve("pools").resolve("boss_encounters_floor1.json");

        Files.writeString(
            regularPoolFile,
            """
            {
              "entries": [
                {
                  "id": 10,
                  "name": "Regular Guard",
                  "weight": 5,
                  "spawns": [{ "slot": 1, "enemyID": 3 }],
                  "preDialogue": [],
                  "postDialogue": []
                }
              ]
            }
            """
        );
        Files.writeString(
            bossPoolFile,
            """
            {
              "entries": [
                {
                  "id": 99,
                  "name": "Floor 1 Boss",
                  "weight": 5,
                  "spawns": [{ "slot": 1, "enemyID": 2 }],
                  "preDialogue": [],
                  "postDialogue": []
                }
              ]
            }
            """
        );

        FloorMapGenerator.Node regularNode = new FloorMapGenerator.Node("f1-c1", 1, 0, NodeCategory.COMBAT);
        FloorMapGenerator.Node bossNode = new FloorMapGenerator.Node("floor-1-end", 2, 0, NodeCategory.BOSS);

        EngineDataBootstrap withBoss = EngineDataBootstrap.start(tempRoot);
        assertEquals(1, withBoss.validBossEncounterPools().get(1).size());
        NodeContentGenerator genWithBoss = withBoss.nodeContentGenerator();
        NodeContent regularContent = genWithBoss.generate(1, regularNode, new GameRandom(7L));
        NodeContent bossContent = genWithBoss.generate(1, bossNode, new GameRandom(7L));
        assertEquals(NodeCategory.COMBAT, regularContent.category());
        assertEquals(10, regularContent.enemyEncounter().orElseThrow().id());
        assertEquals(NodeCategory.BOSS, bossContent.category());
        assertEquals(99, bossContent.enemyEncounter().orElseThrow().id());

        // Empty boss pool falls back to regular floor enemy pool while preserving BOSS category.
        Files.writeString(bossPoolFile, "{ \"entries\": [] }");
        EngineDataBootstrap fallbackBoss = EngineDataBootstrap.start(tempRoot);
        assertTrue(fallbackBoss.isFloorBossCombatAvailable(1));
        NodeContent fallbackContent = fallbackBoss.nodeContentGenerator().generate(1, bossNode, new GameRandom(7L));
        assertEquals(NodeCategory.BOSS, fallbackContent.category());
        assertEquals(10, fallbackContent.enemyEncounter().orElseThrow().id());

        // Empty boss pool and empty regular pool marks BOSS node unavailable.
        Files.writeString(regularPoolFile, "{ \"entries\": [] }");
        EngineDataBootstrap noPools = EngineDataBootstrap.start(tempRoot);
        assertFalse(noPools.isFloorBossCombatAvailable(1));
        NodeContent unavailableBoss = noPools.nodeContentGenerator().generate(1, bossNode, new GameRandom(7L));
        assertEquals(NodeCategory.BOSS, unavailableBoss.category());
        assertTrue(unavailableBoss.isCombatUnavailable());
    }

    @Test
    void bossNodeVictoryGrantsExceptionalRewardAndSupportsCheckpointRestore(@TempDir Path tempRoot) throws IOException {
        copyLiveProjectData(tempRoot);
        Files.writeString(
            tempRoot.resolve("data").resolve("pools").resolve("enemy_encounters_floor1.json"),
            """
            {
              "entries": [
                {
                  "id": 10,
                  "name": "Regular Guard",
                  "weight": 5,
                  "spawns": [{ "slot": 1, "enemyID": 3 }],
                  "preDialogue": [],
                  "postDialogue": []
                }
              ]
            }
            """
        );
        Files.writeString(
            tempRoot.resolve("data").resolve("pools").resolve("boss_encounters_floor1.json"),
            """
            {
              "entries": [
                {
                  "id": 99,
                  "name": "Floor 1 Boss",
                  "weight": 5,
                  "spawns": [{ "slot": 1, "enemyID": 2 }],
                  "preDialogue": [],
                  "postDialogue": []
                }
              ]
            }
            """
        );

        EngineDataBootstrap bootstrap = EngineDataBootstrap.start(tempRoot);
        RunConfig baseConfig = singleCategoryConfig(bootstrap.runConfig(), NodeCategory.COMBAT);
        RunConfig shortConfig = new RunConfig(
            baseConfig.totalFloors(),
            new FloorMapGenerator.MapConfig(1, 1, 1, 1, 1, 1),
            baseConfig.nodeCategoryWeights(),
            baseConfig.baseCultivationPointsPerNode(),
            baseConfig.baseKarmaPointsPerNode(),
            baseConfig.karmaPointsOnVictory(),
            baseConfig.karmaPointsOnDefeat(),
            baseConfig.realmBreakthroughThresholds()
        );

        InitializedRunState initialState = new InitializedRunState(
            1234L,
            new Realm(1, 2, 0),
            55,
            55,
            20.0,
            Map.of(),
            0,
            List.of(),
            List.of(),
            Set.of(),
            List.of("basic_1_attack"),
            List.of(),
            List.of()
        );
        MetaProgressionState meta = new MetaProgressionState(bootstrap.upgradeTree());
        RunSession run = bootstrap.createRunSession(
            "boss-node-test",
            initialState,
            meta,
            new GameRandom(1234L),
            shortConfig,
            Set.of(),
            RecoveryHealModifier.identity(),
            List.of()
        );

        // Clear the single regular combat node first and verify MEDIUM reward.
        String regularNodeId = run.availableNextNodeIds().getFirst();
        run.enterNode(regularNodeId);
        assertEquals(10, run.revealedEnemyEncounter(regularNodeId).orElseThrow().id());
        run.resolveCombat(CombatResolution.victory(run.currentHp()));
        assertEquals(RewardQuality.MEDIUM, run.pendingRewardOffering().orElseThrow().quality());
        run.declineRewards();

        // Enter the floor end node (BOSS), checkpoint and restore, then verify EXCEPTIONAL reward.
        String bossNodeId = run.availableNextNodeIds().getFirst();
        assertEquals("floor-1-end", bossNodeId);
        assertEquals(NodeCategory.BOSS, run.currentFloorMap().findNode(bossNodeId).orElseThrow().category());
        run.enterNode(bossNodeId);
        assertEquals(99, run.revealedEnemyEncounter(bossNodeId).orElseThrow().id());

        Path saveFile = tempRoot.resolve("saves").resolve("boss-checkpoint.json");
        RunSaveCoordinator coordinator = new RunSaveCoordinator(new SaveDataStore(), bootstrap.warningLog());
        coordinator.saveCheckpoint(saveFile, run, meta, new RunHistory());
        SaveDataSnapshot loaded = coordinator.store().load(saveFile).orElseThrow();
        RunSaveCoordinator.RunDependencies deps = new RunSaveCoordinator.RunDependencies(
            shortConfig,
            bootstrap.rewardPoolCatalog(),
            bootstrap.abilitiesById(),
            bootstrap.validNonCombatEncounterPools(),
            bootstrap.nodeContentGenerator(),
            RecoveryHealModifier.identity(),
            bootstrap.rewardClaimHandler(),
            List.of()
        );
        RunSession restored = assertInstanceOf(
            ContinueRunResult.Restored.class,
            coordinator.tryContinueRun(saveFile, loaded, loaded.toMetaProgressionState(bootstrap.upgradeTree()), deps)
        ).session();

        CombatSession bossCombat = bootstrap.startCombatForCurrentNode(restored, "Hero");
        assertEquals(99, bossCombat.snapshot().encounterId());
        restored.resolveCombat(CombatResolution.victory(restored.currentHp()));
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, restored.phase());
        assertEquals(RewardQuality.EXCEPTIONAL, restored.pendingRewardOffering().orElseThrow().quality());
        restored.declineRewards();
        assertEquals(2, restored.currentFloor());
        assertEquals(RunPhase.BETWEEN_NODES, restored.phase());
    }

    private static RunConfig singleCategoryConfig(RunConfig base, NodeCategory onlyCategory) {
        Map<NodeCategory, Integer> weights = new EnumMap<>(NodeCategory.class);
        for (NodeCategory category : NodeCategory.values()) {
            weights.put(category, category == onlyCategory ? 100 : 0);
        }
        return new RunConfig(
            base.totalFloors(),
            base.mapConfig(),
            weights,
            base.baseCultivationPointsPerNode(),
            base.baseKarmaPointsPerNode(),
            base.karmaPointsOnVictory(),
            base.karmaPointsOnDefeat(),
            base.realmBreakthroughThresholds()
        );
    }

    private static void copyLiveProjectData(Path tempRoot) throws IOException {
        Path dataDir = Files.createDirectories(tempRoot.resolve("data"));
        Path poolsDir = Files.createDirectories(dataDir.resolve("pools"));
        Path localizationDir = Files.createDirectories(dataDir.resolve("localization"));

        for (String topLevel : List.of(
            "variables.json",
            "talents.json",
            "abilities.json",
            "enemies.json",
            "rewards.json",
            "upgrades.json"
        )) {
            Files.copy(Path.of("data", topLevel), dataDir.resolve(topLevel));
        }
        Files.copy(
            Path.of("data", "localization", "en.json"),
            localizationDir.resolve("en.json")
        );
        try (var poolFiles = Files.list(Path.of("data", "pools"))) {
            for (Path poolFile : poolFiles.filter(Files::isRegularFile).toList()) {
                Files.copy(poolFile, poolsDir.resolve(poolFile.getFileName().toString()));
            }
        }
    }
}

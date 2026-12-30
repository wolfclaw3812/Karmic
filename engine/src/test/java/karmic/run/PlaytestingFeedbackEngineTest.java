package karmic.run;

import karmic.combat.CombatConfig;
import karmic.combat.CombatSession;
import karmic.combat.EnemyAiModels;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.map.FloorMapGenerator;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunHistory;
import karmic.meta.SaveDataSnapshot;
import karmic.meta.SaveDataStore;
import karmic.meta.UpgradeTree;
import karmic.run.NonCombatEncounterModels.EncounterDecision;
import karmic.run.NonCombatEncounterModels.EncounterEffect;
import karmic.run.NonCombatEncounterModels.EncounterKey;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import karmic.run.RunSaveCoordinator.ContinueRunResult;
import karmic.run.RunSaveCoordinator.RunDependencies;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaytestingFeedbackEngineTest {

    private static final String FLOOR_1_START = "floor-1-start";

    @Nested
    class Floor1OpeningEncounter {

        @TempDir
        Path tempDir;

        private RunConfig config;
        private RunDependencies deps;
        private MetaProgressionState meta;
        private RunSession run;
        private RunSaveCoordinator coordinator;
        private Path saveFile;
        private final RunHistory history = new RunHistory();

        @BeforeEach
        void setUp() throws IOException {
            NonCombatEncounterDefinition opening = new NonCombatEncounterDefinition(
                RunSession.OPENING_ENCOUNTER_ID,
                "The Beginning",
                0,
                List.of(),
                new EncounterDecision(
                    "Choose your start.",
                    List.of(new EncounterOption(
                        1,
                        "Begin",
                        List.of(EncounterEffect.grantRewardPoolFile("pool_backup.csv", 2)),
                        List.of()
                    ))
                ),
                List.of()
            );
            NonCombatEncounterDefinition other = new NonCombatEncounterDefinition(
                2,
                "Shrine",
                10,
                List.of(),
                new EncounterDecision("Pray?", List.of(new EncounterOption(1, "Leave", List.of(), List.of()))),
                List.of()
            );
            Map<Integer, List<NonCombatEncounterDefinition>> pools = Map.of(1, List.of(opening, other));
            config = new RunConfig(
                1,
                new FloorMapGenerator.MapConfig(2, 2, 1, 2, 1, 2),
                Map.of(
                    NodeCategory.COMBAT, 10,
                    NodeCategory.ENCOUNTER, 100,
                    NodeCategory.BOUNTY, 0,
                    NodeCategory.RECOVERY, 0
                ),
                10,
                2,
                50,
                10,
                List.of(20, 60, 120, 200),
                RunSession.OPENING_ENCOUNTER_ID
            );

            Ability slash = Ability.withEffectIds(
                "basic_1_slash", "Slash", AbilityType.ACTIVE, List.of(QiCostTerm.any(1)),
                Set.of(TargetingRule.TARGET_ENEMY), List.of()
            );
            Ability guard = Ability.withEffectIds(
                "basic_1_guard", "Guard", AbilityType.ACTIVE, List.of(QiCostTerm.any(1)),
                Set.of(TargetingRule.SELF), List.of()
            );
            Map<String, Ability> abilityCatalog = Map.of(slash.id(), slash, guard.id(), guard);
            RewardPoolCatalog rewardPools = RewardPoolCatalog.builder()
                .backupPool(List.of(
                    new Reward(slash.id(), 1.0, Map.of()),
                    new Reward(guard.id(), 1.0, Map.of())
                ))
                .build();

            meta = new MetaProgressionState(UpgradeTree.empty());
            run = new RunSession(
                "opening-run",
                basicInitialState(42L),
                meta,
                new GameRandom(42L),
                config,
                rewardPools,
                abilityCatalog,
                pools
            );
            deps = RunDependencies.withEncounterPools(config, rewardPools, abilityCatalog, pools);
            coordinator = new RunSaveCoordinator(new SaveDataStore(), new WarningLog(tempDir.resolve("warnings.log")));
            saveFile = tempDir.resolve("profile.json");
        }

        private RunSession saveAndRestore(RunSession session, MetaProgressionState sessionMeta) throws IOException {
            coordinator.saveCheckpoint(saveFile, session, sessionMeta, history);
            SaveDataSnapshot snapshot = coordinator.store().load(saveFile).orElseThrow();
            return assertInstanceOf(
                ContinueRunResult.Restored.class,
                coordinator.tryContinueRun(saveFile, snapshot, snapshot.toMetaProgressionState(UpgradeTree.empty()), deps)
            ).session();
        }

        private RunSession restoredAwaitingOpeningReward() throws IOException {
            RunSession restoredResolving = saveAndRestore(run, meta);
            restoredResolving.resolveEncounterOption(1, EncounterOptionResolver.builder().build());
            return saveAndRestore(restoredResolving, new MetaProgressionState(UpgradeTree.empty()));
        }

        @Test
        void runStartsResolvingOpeningEncounterOnFloor1StartNode() {
            assertEquals(FLOOR_1_START, run.currentNodeId());
            assertEquals(RunPhase.RESOLVING_NODE, run.phase());
            assertEquals(RunSession.OPENING_ENCOUNTER_ID, run.revealedEncounter(FLOOR_1_START).orElseThrow().id());
        }

        @Test
        void openingEncounterIsRecordedAsOccurredAndExcludedFromPossibleFloorEvents() {
            assertTrue(run.occurredEncounters().contains(new EncounterKey(1, RunSession.OPENING_ENCOUNTER_ID)));
            assertEquals(1, run.possibleEncounterCount(1));
        }

        @Test
        void restoreWhileResolvingOpeningKeepsStartNodeAndRevealedEncounter() throws IOException {
            RunSession restored = saveAndRestore(run, meta);

            assertEquals(RunPhase.RESOLVING_NODE, restored.phase());
            assertEquals(FLOOR_1_START, restored.currentNodeId());
            assertEquals(RunSession.OPENING_ENCOUNTER_ID, restored.revealedEncounter(FLOOR_1_START).orElseThrow().id());
        }

        @Test
        void resolvingOpeningOptionAwaitsRewardClaim() throws IOException {
            RunSession restored = saveAndRestore(run, meta);

            restored.resolveEncounterOption(1, EncounterOptionResolver.builder().build());

            assertEquals(RunPhase.AWAITING_REWARD_CLAIM, restored.phase());
        }

        @Test
        void restoreWhileAwaitingOpeningRewardKeepsStartNode() throws IOException {
            RunSession restoredAwaiting = restoredAwaitingOpeningReward();

            assertEquals(RunPhase.AWAITING_REWARD_CLAIM, restoredAwaiting.phase());
            assertEquals(FLOOR_1_START, restoredAwaiting.currentNodeId());
        }

        @Test
        void claimingOpeningRewardCompletesStartNodeAndUnlocksFirstColumn() throws IOException {
            RunSession restoredAwaiting = restoredAwaitingOpeningReward();
            String offeredId = restoredAwaiting.pendingRewardOffering().orElseThrow().choices().getFirst().id();

            restoredAwaiting.claimReward(offeredId);

            assertEquals(RunPhase.BETWEEN_NODES, restoredAwaiting.phase());
            assertEquals(FLOOR_1_START, restoredAwaiting.currentNodeId());
            assertFalse(restoredAwaiting.availableNextNodeIds().isEmpty());
        }
    }

    @Nested
    class DevModeMetaHelpers {

        private final MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());

        @Test
        void setKarmaAndDestinyPointsDirectly() {
            meta.devSetKarmaPoints(250);
            meta.devSetDestinyPoints(100);

            assertEquals(250, meta.karmaPoints());
            assertEquals(100, meta.destinyPoints());
        }

        @Test
        void addingPointsClampsAtZero() {
            meta.devSetKarmaPoints(250);
            meta.devSetDestinyPoints(100);

            meta.devAddKarmaPoints(-500);
            meta.devAddDestinyPoints(50);

            assertEquals(0, meta.karmaPoints());
            assertEquals(150, meta.destinyPoints());
        }

        @Test
        void rejectsNegativePointTotals() {
            assertThrows(IllegalArgumentException.class, () -> meta.devSetKarmaPoints(-1));
            assertThrows(IllegalArgumentException.class, () -> meta.devSetDestinyPoints(-1));
        }
    }

    @Nested
    class DevModeRunHelpers {

        private RunSession run;

        @BeforeEach
        void setUp() {
            RunConfig config = new RunConfig(
                1,
                new FloorMapGenerator.MapConfig(2, 2, 1, 2, 1, 2),
                Map.of(NodeCategory.COMBAT, 100, NodeCategory.ENCOUNTER, 0, NodeCategory.BOUNTY, 0, NodeCategory.RECOVERY, 0),
                10,
                2,
                50,
                10,
                List.of(20, 60, 120, 200)
            );
            run = new RunSession(
                "dev-run",
                basicInitialState(7L),
                new MetaProgressionState(UpgradeTree.empty()),
                new GameRandom(7L),
                config,
                RewardPoolCatalog.builder().build(),
                Map.of()
            );
        }

        @Test
        void currentHpIsClampedToMaxHp() {
            run.devSetMaxHp(200);
            run.devSetCurrentHp(250);

            assertEquals(200, run.maxHp());
            assertEquals(200, run.currentHp());
        }

        @Test
        void loweringMaxHpLowersCurrentHp() {
            run.devSetMaxHp(200);
            run.devSetCurrentHp(200);

            run.devSetMaxHp(80);

            assertEquals(80, run.maxHp());
            assertEquals(80, run.currentHp());
        }

        @Test
        void setsSpeedAndCultivationPoints() {
            run.devSetSpeed(25.5);
            run.devSetCultivationPoints(123);

            assertEquals(25.5, run.speed(), 1e-9);
            assertEquals(123, run.cultivationPoints());
        }

        @Test
        void spiritRootIsClampedToValidRange() {
            run.devSetSpiritRoot(Element.FIRE, 999);

            assertEquals(RealmProgression.clampSpiritRoot(999), run.spiritRoots().get(Element.FIRE));
        }

        @Test
        void setsAndClearsSpiritStacks() {
            run.devSetSpiritStacks(SpiritCategory.SUBLIMITY, 5);
            run.devSetSpiritStacks(SpiritCategory.ADAMANCE, 3);
            assertEquals(5, run.spiritStacks(SpiritCategory.SUBLIMITY));
            assertEquals(3, run.spiritStacks(SpiritCategory.ADAMANCE));

            run.devSetSpiritStacks(SpiritCategory.ADAMANCE, 0);
            assertEquals(0, run.spiritStacks(SpiritCategory.ADAMANCE));
        }

        @Test
        void rejectsInvalidStatValues() {
            assertThrows(IllegalArgumentException.class, () -> run.devSetMaxHp(0));
            assertThrows(IllegalArgumentException.class, () -> run.devSetCurrentHp(0));
            assertThrows(IllegalArgumentException.class, () -> run.devSetSpeed(-1.0));
            assertThrows(IllegalArgumentException.class, () -> run.devSetCultivationPoints(-5));
        }

        @Test
        void devSyncPushesUpdatedRunStatsIntoActiveCombat() {
            CombatSession combat = startCombat(run);
            run.devSetMaxHp(300);
            run.devSetCurrentHp(275);
            run.devSetSpeed(40.0);
            run.devSetSpiritRoot(Element.WOOD, 50);
            run.devSetSpiritStacks(SpiritCategory.SUBLIMITY, 9);

            combat.devSyncPlayerStats(run.maxHp(), run.currentHp(), run.speed(), run.spiritRoots(), run.spiritStacks());

            assertEquals(300, combat.player().maxHp());
            assertEquals(275, combat.player().currentHp());
            assertEquals(40.0, combat.player().speed(), 1e-9);
            assertEquals(50, combat.player().spiritRoots().get(Element.WOOD));
            assertEquals(9, combat.player().spiritStacks(SpiritCategory.SUBLIMITY));
        }

        private CombatSession startCombat(RunSession session) {
            EffectRegistries registries = new EffectRegistries();
            registries.initialize(EffectRegistries.Definitions.empty());
            EnemyTemplate dummy = new EnemyTemplate(
                1,
                "Dummy",
                50,
                10.0,
                Map.of(),
                3,
                List.of(),
                List.of(),
                EnemyAiModels.EnemyAiProfile.EMPTY,
                null,
                null,
                1
            );
            CombatConfig combatConfig = new CombatConfig(
                10,
                10,
                5,
                99,
                List.of(3, 4, 5, 6, 7),
                CombatConfig.DEFAULT_VULNERABLE_ATTACK_MULTIPLIER,
                CombatConfig.DEFAULT_WEAK_ATTACK_MULTIPLIER,
                CombatConfig.DEFAULT_FEROCITY_ATTACK_MULTIPLIER
            );
            return new CombatSession(
                combatConfig,
                registries,
                new GameRandom(9L),
                session.toPlayerCombatSetup("Hero", 3),
                new EnemyEncounterDefinition(1, "Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()),
                Map.of(1, dummy)
            );
        }
    }

    private static InitializedRunState basicInitialState(long seed) {
        return new InitializedRunState(
            seed,
            RealmProgression.realmForLevel(1),
            100,
            100,
            10.0,
            Map.of(
                Element.WOOD, 10,
                Element.FIRE, 10,
                Element.EARTH, 10,
                Element.METAL, 10,
                Element.WATER, 10
            ),
            0,
            List.of(),
            List.of(),
            Set.of(),
            List.of(),
            List.of(),
            List.of()
        );
    }
}

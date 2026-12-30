package karmic.desktop;

import karmic.data.EngineDataBootstrap;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunHistory;
import karmic.meta.SaveDataSnapshot;
import karmic.meta.SaveDataStore;
import karmic.run.NodeContentGenerator;
import karmic.run.RecoveryHealModifier;
import karmic.run.RunConfig;
import karmic.run.RunSaveCoordinator;
import karmic.run.RunSaveCoordinator.ContinueRunResult;
import karmic.run.RunSession;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** Shared setup for desktop tests that boot the engine against a temp copy of the live {@code data/} tree. */
final class LiveDataFixture {
    static final Map<Element, Integer> NO_SPIRIT_ROOTS = Map.of();

    private LiveDataFixture() {}

    static void copyLiveProjectData(Path tempRoot) throws IOException {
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
        Files.copy(Path.of("data", "localization", "en.json"), localizationDir.resolve("en.json"));
        try (var poolFiles = Files.list(Path.of("data", "pools"))) {
            for (Path poolFile : poolFiles.filter(Files::isRegularFile).toList()) {
                Files.copy(poolFile, poolsDir.resolve(poolFile.getFileName().toString()));
            }
        }
    }

    static Path enemyPoolFile(Path tempRoot, int floor) {
        return tempRoot.resolve("data").resolve("pools").resolve("enemy_encounters_floor" + floor + ".json");
    }

    static Path bossPoolFile(Path tempRoot, int floor) {
        return tempRoot.resolve("data").resolve("pools").resolve("boss_encounters_floor" + floor + ".json");
    }

    static void writeEnemyPool(Path tempRoot, int floor, String... encounters) throws IOException {
        Files.writeString(enemyPoolFile(tempRoot, floor), pool(encounters));
    }

    static void writeBossPool(Path tempRoot, int floor, String... encounters) throws IOException {
        Files.writeString(bossPoolFile(tempRoot, floor), pool(encounters));
    }

    static String pool(String... encounters) {
        return "{ \"entries\": [" + String.join(",", encounters) + "] }";
    }

    /** A pool entry whose slots 1..N each spawn the given enemy IDs. */
    static String encounter(int id, String name, int weight, int... enemyIds) {
        StringBuilder spawns = new StringBuilder();
        for (int i = 0; i < enemyIds.length; i++) {
            if (i > 0) {
                spawns.append(',');
            }
            spawns.append("{ \"slot\": ").append(i + 1).append(", \"enemyID\": ").append(enemyIds[i]).append(" }");
        }
        return "{ \"id\": " + id + ", \"name\": \"" + name + "\", \"weight\": " + weight
            + ", \"spawns\": [" + spawns + "], \"preDialogue\": [], \"postDialogue\": [] }";
    }

    static RunConfig singleCategoryConfig(RunConfig base, NodeCategory onlyCategory) {
        Map<NodeCategory, Integer> weights = new EnumMap<>(NodeCategory.class);
        for (NodeCategory category : NodeCategory.values()) {
            weights.put(category, category == onlyCategory ? 100 : 0);
        }
        return withWeights(base, weights);
    }

    static RunConfig withWeights(RunConfig base, Map<NodeCategory, Integer> weights) {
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

    static RunConfig withMapConfig(RunConfig base, FloorMapGenerator.MapConfig mapConfig) {
        return new RunConfig(
            base.totalFloors(),
            mapConfig,
            base.nodeCategoryWeights(),
            base.baseCultivationPointsPerNode(),
            base.baseKarmaPointsPerNode(),
            base.karmaPointsOnVictory(),
            base.karmaPointsOnDefeat(),
            base.realmBreakthroughThresholds()
        );
    }

    /** One regular node per column and one column per floor: every floor is "regular node, then floor end". */
    static FloorMapGenerator.MapConfig minimalMap() {
        return new FloorMapGenerator.MapConfig(1, 1, 1, 1, 1, 1);
    }

    static Map<Element, Integer> uniformSpiritRoots(int value) {
        return Arrays.stream(Element.values())
            .collect(Collectors.toMap(element -> element, element -> value));
    }

    static RunSession createRun(
        EngineDataBootstrap bootstrap,
        String runId,
        long seed,
        MetaProgressionState meta,
        RunConfig config,
        Map<Element, Integer> spiritRoots
    ) {
        InitializedRunState initialState = new InitializedRunState(
            seed,
            new Realm(1, 2, 0),
            55,
            55,
            20.0,
            spiritRoots,
            0,
            List.of(),
            meta.activeOwnedUpgradesInOrder(),
            meta.activeDifficultyModifierIds(),
            List.of("basic_1_attack"),
            List.of(),
            List.of()
        );
        return bootstrap.createRunSession(
            runId,
            initialState,
            meta,
            new GameRandom(seed),
            config,
            Set.of(),
            RecoveryHealModifier.identity(),
            List.of()
        );
    }

    static RunSession createRun(EngineDataBootstrap bootstrap, String runId, long seed, RunConfig config) {
        return createRun(
            bootstrap, runId, seed, new MetaProgressionState(bootstrap.upgradeTree()), config, NO_SPIRIT_ROOTS
        );
    }

    static RunSaveCoordinator.RunDependencies runDependencies(
        EngineDataBootstrap bootstrap,
        RunConfig config,
        NodeContentGenerator generator
    ) {
        return new RunSaveCoordinator.RunDependencies(
            config,
            bootstrap.rewardPoolCatalog(),
            bootstrap.abilitiesById(),
            bootstrap.validNonCombatEncounterPools(),
            generator,
            RecoveryHealModifier.identity(),
            bootstrap.rewardClaimHandler(),
            List.of()
        );
    }

    static ContinueRunResult saveAndContinue(
        Path saveFile,
        EngineDataBootstrap bootstrap,
        RunSession run,
        MetaProgressionState meta,
        RunSaveCoordinator.RunDependencies dependencies
    ) throws IOException {
        RunSaveCoordinator coordinator = new RunSaveCoordinator(new SaveDataStore(), bootstrap.warningLog());
        coordinator.saveCheckpoint(saveFile, run, meta, new RunHistory());
        SaveDataSnapshot loaded = coordinator.store().load(saveFile).orElseThrow();
        return coordinator.tryContinueRun(
            saveFile,
            loaded,
            loaded.toMetaProgressionState(bootstrap.upgradeTree()),
            dependencies
        );
    }

    static RunSession saveAndRestore(
        Path saveFile,
        EngineDataBootstrap bootstrap,
        RunSession run,
        MetaProgressionState meta,
        RunConfig config
    ) throws IOException {
        ContinueRunResult result = saveAndContinue(
            saveFile, bootstrap, run, meta, runDependencies(bootstrap, config, bootstrap.nodeContentGenerator())
        );
        return assertInstanceOf(ContinueRunResult.Restored.class, result).session();
    }
}

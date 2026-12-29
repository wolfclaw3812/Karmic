package karmic.run;

import karmic.data.VariablesConfig;
import karmic.data.VariablesLoader;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.map.FloorMapGenerator;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class FloorMapAndCategoryTest {

    @Test
    void generatesSevenSeededFloorsDeterministicallyWithVisibleCategories() {
        FloorMapGenerator generator = new FloorMapGenerator();
        FloorMapGenerator.MapConfig config = FloorMapGenerator.MapConfig.standard();

        List<FloorMapGenerator.FloorMap> firstRun = generator.generateRunMaps(new GameRandom(42L), config);
        List<FloorMapGenerator.FloorMap> secondRun = generator.generateRunMaps(new GameRandom(42L), config);

        assertEquals(7, firstRun.size());
        assertEquals(firstRun, secondRun, "Same seed must produce identical 7-floor run maps");

        for (int floor = 1; floor <= 7; floor++) {
            FloorMapGenerator.FloorMap map = firstRun.get(floor - 1);
            assertEquals(floor, map.floor());
            assertEquals(8, map.columns().size());
            assertNull(map.start().category(), "Start node has no encounter category");
            assertEquals(NodeCategory.COMBAT, map.end().category(), "Ending node is a Combat node");
            assertTrue(map.isStartNode(map.start().id()));
            assertTrue(map.isEndNode(map.end().id()));

            for (List<FloorMapGenerator.Node> column : map.columns()) {
                for (FloorMapGenerator.Node node : column) {
                    assertNotNull(node.category(), "Every intermediate node must have a visible category");
                }
            }
        }
    }

    @Test
    void categoryWeightsFromVariablesReadsConfiguredWeightsFromVariablesJson(@TempDir Path tempDir) throws Exception {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        VariablesConfig variables = new VariablesLoader(warningLog)
            .load(Path.of("data", "variables.json"));

        Map<NodeCategory, Integer> fromVars = FloorMapGenerator.categoryWeightsFromVariables(variables);
        assertEquals(Map.of(
            NodeCategory.COMBAT, 50,
            NodeCategory.BOUNTY, 20,
            NodeCategory.ENCOUNTER, 25,
            NodeCategory.RECOVERY, 20
        ), fromVars);
    }

    @Test
    void honorsConfiguredCategoryWeightsDuringMapGeneration() {
        Map<NodeCategory, Integer> onlyRecovery = Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 0,
            NodeCategory.RECOVERY, 100
        );
        FloorMapGenerator.FloorMap map = new FloorMapGenerator()
            .generate(1, new GameRandom(7L), FloorMapGenerator.MapConfig.standard(), onlyRecovery);
        for (List<FloorMapGenerator.Node> column : map.columns()) {
            for (FloorMapGenerator.Node node : column) {
                assertEquals(NodeCategory.RECOVERY, node.category());
            }
        }
    }

    @Test
    void nodeContentsAreGeneratedWithFloorAndHiddenUntilEntry() {
        Map<NodeCategory, Integer> onlyRecovery = Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 0,
            NodeCategory.RECOVERY, 100
        );
        RunConfig runConfig = new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            onlyRecovery,
            10,
            5,
            50,
            10,
            List.of(50, 150, 300, 500)
        );

        NodeContentGenerator contentGenerator = (floor, node, rng) -> new NodeContent(
            node.id(),
            floor,
            node.category(),
            "generated-" + node.id() + "-" + rng.nextInt(10000),
            Map.of("floor", floor)
        );

        RunSession first = createSession(1234L, runConfig, contentGenerator);
        RunSession second = createSession(1234L, runConfig, contentGenerator);

        String firstNextId = first.availableNextNodeIds().get(0);
        // Visible category exists on map generation, but exact content is hidden until entry.
        assertEquals(NodeCategory.RECOVERY, first.currentFloorMap().findNode(firstNextId).orElseThrow().category());
        assertFalse(first.isNodeRevealed(firstNextId));
        assertTrue(first.revealedNodeContent(firstNextId).isEmpty());

        NodeContent revealedFirst = first.enterNode(firstNextId);
        NodeContent revealedSecond = second.enterNode(firstNextId);

        assertTrue(first.isNodeRevealed(firstNextId));
        assertEquals(revealedFirst, first.revealedNodeContent(firstNextId).orElseThrow());
        assertEquals(revealedFirst, revealedSecond, "Generated hidden contents must be deterministic for the same seed");
    }

    private static RunSession createSession(long seed, RunConfig config, NodeContentGenerator contentGenerator) {
        Map<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element e : Element.values()) {
            roots.put(e, 10);
        }
        Ability strike = Ability.withEffectIds("strike", "Strike", AbilityType.ACTIVE, List.of(karmic.engine.EngineContracts.QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), List.of("e1"));
        InitializedRunState initialState = new InitializedRunState(
            seed,
            new Realm(1, 2, 0),
            100,
            100,
            10.0,
            roots,
            0,
            List.of(),
            List.of(),
            Set.of(),
            List.of("strike"),
            List.of(),
            List.of()
        );
        return new RunSession(
            "run-1",
            initialState,
            new MetaProgressionState(new UpgradeTree(List.of())),
            new GameRandom(seed),
            config,
            RewardPoolCatalog.builder().build(),
            Map.of("strike", strike),
            contentGenerator,
            RecoveryHealModifier.identity(),
            RewardClaimHandler.noOp(),
            List.of()
        );
    }
}

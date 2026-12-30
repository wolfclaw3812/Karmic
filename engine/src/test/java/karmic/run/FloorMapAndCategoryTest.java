package karmic.run;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.data.VariablesConfig;
import karmic.data.VariablesLoader;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.QiCostTerm;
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

    private static final long RUN_SEED = 42L;
    private static final Path VARIABLES_FILE = Path.of("data", "variables.json");

    private static final Map<NodeCategory, Integer> ONLY_RECOVERY = Map.of(
        NodeCategory.COMBAT, 0,
        NodeCategory.BOUNTY, 0,
        NodeCategory.ENCOUNTER, 0,
        NodeCategory.RECOVERY, 100
    );

    private static final NodeContentGenerator SEEDED_CONTENT = (floor, node, rng) -> new NodeContent(
        node.id(),
        floor,
        node.category(),
        "generated-" + node.id() + "-" + rng.nextInt(10000),
        Map.of("floor", floor)
    );

    // --- Standard seeded run maps ---

    @Test
    void sameSeedProducesIdenticalSevenFloorRunMaps() {
        assertEquals(standardRunMaps(RUN_SEED), standardRunMaps(RUN_SEED));
    }

    @Test
    void standardRunGeneratesSevenFloorsInOrder() {
        List<FloorMapGenerator.FloorMap> maps = standardRunMaps(RUN_SEED);

        assertEquals(FloorMapGenerator.STANDARD_TOTAL_FLOORS, maps.size());
        for (int floor = 1; floor <= maps.size(); floor++) {
            assertEquals(floor, maps.get(floor - 1).floor());
        }
    }

    @Test
    void standardFloorsHaveEightIntermediateColumns() {
        for (FloorMapGenerator.FloorMap map : standardRunMaps(RUN_SEED)) {
            assertEquals(8, map.columns().size(), "Floor " + map.floor());
        }
    }

    @Test
    void startNodesHaveNoEncounterCategoryAndAreRecognizedAsStart() {
        for (FloorMapGenerator.FloorMap map : standardRunMaps(RUN_SEED)) {
            assertNull(map.start().category(), "Start node has no encounter category on floor " + map.floor());
            assertTrue(map.isStartNode(map.start().id()));
        }
    }

    @Test
    void endNodesAreBossNodesAndAreRecognizedAsEnd() {
        for (FloorMapGenerator.FloorMap map : standardRunMaps(RUN_SEED)) {
            assertEquals(NodeCategory.BOSS, map.end().category(), "Ending node is a Boss node on floor " + map.floor());
            assertTrue(map.isEndNode(map.end().id()));
        }
    }

    @Test
    void intermediateNodesHaveVisibleNonBossCategories() {
        for (FloorMapGenerator.FloorMap map : standardRunMaps(RUN_SEED)) {
            for (List<FloorMapGenerator.Node> column : map.columns()) {
                for (FloorMapGenerator.Node node : column) {
                    assertNotNull(node.category(), "Every intermediate node must have a visible category");
                    assertNotEquals(NodeCategory.BOSS, node.category(), "Only floor end nodes may be BOSS nodes");
                }
            }
        }
    }

    // --- Category weights ---

    @Test
    void categoryWeightsFromVariablesMatchNodeCategoryWeightsInVariablesJson(@TempDir Path tempDir) throws Exception {
        VariablesConfig variables = new VariablesLoader(new WarningLog(tempDir.resolve("warnings.log")))
            .load(VARIABLES_FILE);
        JsonNode rawWeights = new ObjectMapper().readTree(VARIABLES_FILE.toFile()).required("node_category_weights");

        Map<NodeCategory, Integer> expected = new EnumMap<>(NodeCategory.class);
        for (NodeCategory category : NodeCategory.values()) {
            if (category != NodeCategory.BOSS) {
                expected.put(category, rawWeights.required(category.name().toLowerCase()).asInt());
            }
        }

        assertEquals(expected, FloorMapGenerator.categoryWeightsFromVariables(variables));
    }

    @Test
    void honorsConfiguredCategoryWeightsDuringMapGeneration() {
        FloorMapGenerator.FloorMap map = new FloorMapGenerator()
            .generate(1, new GameRandom(7L), FloorMapGenerator.MapConfig.standard(), ONLY_RECOVERY);
        for (List<FloorMapGenerator.Node> column : map.columns()) {
            for (FloorMapGenerator.Node node : column) {
                assertEquals(NodeCategory.RECOVERY, node.category());
            }
        }
    }

    // --- Hidden node contents ---

    @Test
    void nextNodeCategoryIsVisibleButContentIsHiddenBeforeEntry() {
        RunSession session = createRecoverySession(1234L);
        String nextId = session.availableNextNodeIds().get(0);

        assertEquals(NodeCategory.RECOVERY, session.currentFloorMap().findNode(nextId).orElseThrow().category());
        assertFalse(session.isNodeRevealed(nextId));
        assertTrue(session.revealedNodeContent(nextId).isEmpty());
    }

    @Test
    void enteringNodeRevealsGeneratedContent() {
        RunSession session = createRecoverySession(1234L);
        String nextId = session.availableNextNodeIds().get(0);

        NodeContent revealed = session.enterNode(nextId);

        assertTrue(session.isNodeRevealed(nextId));
        assertEquals(revealed, session.revealedNodeContent(nextId).orElseThrow());
        assertEquals(1, revealed.floor());
    }

    @Test
    void revealedContentIsDeterministicForSameSeed() {
        RunSession first = createRecoverySession(1234L);
        RunSession second = createRecoverySession(1234L);
        String nextId = first.availableNextNodeIds().get(0);

        assertEquals(first.enterNode(nextId), second.enterNode(nextId),
            "Generated hidden contents must be deterministic for the same seed");
    }

    private static List<FloorMapGenerator.FloorMap> standardRunMaps(long seed) {
        return new FloorMapGenerator().generateRunMaps(new GameRandom(seed), FloorMapGenerator.MapConfig.standard());
    }

    private static RunSession createRecoverySession(long seed) {
        RunConfig config = new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            ONLY_RECOVERY,
            10,
            5,
            50,
            10,
            List.of(50, 150, 300, 500)
        );
        Map<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element e : Element.values()) {
            roots.put(e, 10);
        }
        Ability strike = Ability.withEffectIds(
            "strike", "Strike", AbilityType.ACTIVE, List.of(QiCostTerm.any(1)),
            Set.of(TargetingRule.TARGET_ENEMY), List.of("e1")
        );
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
            SEEDED_CONTENT,
            RecoveryHealModifier.identity(),
            RewardClaimHandler.noOp(),
            List.of()
        );
    }
}
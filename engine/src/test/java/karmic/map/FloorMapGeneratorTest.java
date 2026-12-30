package karmic.map;

import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.GameRandom;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Runs both as a JUnit test class and as a standalone verifier via {@link #main(String[])}
 * (used by the {@code verifyMapGenerator} Gradle task).
 */
public final class FloorMapGeneratorTest {
    private static final FloorMapGenerator GENERATOR = new FloorMapGenerator();

    private static final Map<NodeCategory, Integer> HEAVY_EVENT_WEIGHTS = Map.of(
        NodeCategory.COMBAT, 20,
        NodeCategory.BOUNTY, 10,
        NodeCategory.ENCOUNTER, 80,
        NodeCategory.RECOVERY, 10
    );

    public static void main(String[] args) {
        FloorMapGeneratorTest test = new FloorMapGeneratorTest();
        test.standardMapsAreDeterministic();
        test.standardMapsHaveEightIntermediateColumns();
        test.standardMapsAreFullyReachableWithValidEdges();
        test.standardMapsEndInBossNode();
        test.configurableColumnBoundsAreHonored();
        test.singleConnectionLayoutsRemainReachable();
        test.multipleConnectionLayoutsHonorTheirMinimum();
        test.firstColumnHonorsMinimumNodeCount();
        test.generatorConsumesTheSharedRandomStream();
        test.zeroEventCapGeneratesNoEncounterNodes();
        test.cappedEventMapsAreDeterministicReachableAndWithinCap();
        test.cappedEventNodesAppearInBothEarlyAndLateColumns();
        test.negativeEventCapIsRejected();
        test.cappingEncounterNodesWithoutFallbackCategoryIsRejected();
    }

    @Test
    void standardMapsAreDeterministic() {
        FloorMapGenerator.MapConfig config = FloorMapGenerator.MapConfig.standard();
        forEachStandardMap((seed, floor, map) ->
            check(map.equals(GENERATOR.generate(floor, seed, config)), "same seed must reproduce a map"));
    }

    @Test
    void standardMapsHaveEightIntermediateColumns() {
        forEachStandardMap((seed, floor, map) ->
            check(map.columns().size() == 8, "standard maps must have eight intermediate columns"));
    }

    @Test
    void standardMapsAreFullyReachableWithValidEdges() {
        FloorMapGenerator.MapConfig config = FloorMapGenerator.MapConfig.standard();
        forEachStandardMap((seed, floor, map) -> checkReachabilityAndEdges(map, config));
    }

    @Test
    void standardMapsEndInBossNode() {
        forEachStandardMap((seed, floor, map) ->
            check(map.end().category() == NodeCategory.BOSS, "floor end node must be a BOSS node"));
    }

    @Test
    void configurableColumnBoundsAreHonored() {
        FloorMapGenerator.MapConfig config = new FloorMapGenerator.MapConfig(2, 5, 1, 4, 1, 3);
        for (int seed = 0; seed < 300; seed++) {
            int count = GENERATOR.generate(1, seed, config).columns().size();
            check(count >= 2 && count <= 5, "configured column bounds must be honored");
        }
    }

    @Test
    void singleConnectionLayoutsRemainReachable() {
        FloorMapGenerator.MapConfig config = new FloorMapGenerator.MapConfig(1, 1, 1, 4, 1, 1);
        for (int seed = 0; seed < 100; seed++) {
            checkReachabilityAndEdges(GENERATOR.generate(1, seed, config), config);
        }
    }

    @Test
    void multipleConnectionLayoutsHonorTheirMinimum() {
        FloorMapGenerator.MapConfig config = new FloorMapGenerator.MapConfig(3, 3, 2, 4, 2, 3);
        for (int seed = 0; seed < 100; seed++) {
            checkReachabilityAndEdges(GENERATOR.generate(1, seed, config), config);
        }
    }

    @Test
    void firstColumnHonorsMinimumNodeCount() {
        FloorMapGenerator.MapConfig config = new FloorMapGenerator.MapConfig(1, 1, 2, 4, 1, 1);
        for (int seed = 0; seed < 100; seed++) {
            FloorMapGenerator.FloorMap map = GENERATOR.generate(1, seed, config);
            check(map.columns().get(0).size() >= config.minNodesPerColumn(),
                "the start node connects to every first-column node");
        }
    }

    @Test
    void generatorConsumesTheSharedRandomStream() {
        FloorMapGenerator.MapConfig config = FloorMapGenerator.MapConfig.standard();
        GameRandom first = new GameRandom(99);
        GameRandom second = new GameRandom(99);
        FloorMapGenerator.FloorMap firstMap = GENERATOR.generate(1, first, config);
        FloorMapGenerator.FloorMap secondMap = GENERATOR.generate(1, second, config);
        check(firstMap.equals(secondMap), "shared RNG streams with the same seed must produce the same map");
        check(first.nextInt(0, 1000) == second.nextInt(0, 1000),
            "map generation must consume the caller's RNG rather than reseeding internally");
    }

    @Test
    void zeroEventCapGeneratesNoEncounterNodes() {
        FloorMapGenerator.MapConfig config = FloorMapGenerator.MapConfig.standard();
        for (int seed = 0; seed < 100; seed++) {
            FloorMapGenerator.FloorMap zeroCapMap = generateCapped(seed, 0);
            check(countEncounterNodes(zeroCapMap) == 0,
                "floor with 0 possible events must generate 0 ENCOUNTER nodes");
            checkReachabilityAndEdges(zeroCapMap, config);
        }
    }

    @Test
    void cappedEventMapsAreDeterministicReachableAndWithinCap() {
        FloorMapGenerator.MapConfig config = FloorMapGenerator.MapConfig.standard();
        for (int seed = 0; seed < 200; seed++) {
            FloorMapGenerator.FloorMap capped = generateCapped(seed, 2);
            check(capped.equals(generateCapped(seed, 2)), "capped event map generation must remain deterministic");
            checkReachabilityAndEdges(capped, config);
            check(countEncounterNodes(capped) <= 2,
                "floor must never generate more ENCOUNTER nodes than maxEventNodes");
        }
    }

    @Test
    void cappedEventNodesAppearInBothEarlyAndLateColumns() {
        int earlyColumnEvents = 0;
        int lateColumnEvents = 0;
        for (int seed = 0; seed < 200; seed++) {
            for (FloorMapGenerator.Node node : generateCapped(seed, 2).allNodes()) {
                if (node.category() == NodeCategory.ENCOUNTER) {
                    if (node.column() <= 4) {
                        earlyColumnEvents++;
                    } else {
                        lateColumnEvents++;
                    }
                }
            }
        }
        check(earlyColumnEvents > 0 && lateColumnEvents > 0,
            "capped event nodes must appear across both early and late columns");
    }

    @Test
    void negativeEventCapIsRejected() {
        checkThrowsIllegalArgument(
            () -> generateCapped(1, -1),
            "negative maxEventNodes must be rejected"
        );
    }

    @Test
    void cappingEncounterNodesWithoutFallbackCategoryIsRejected() {
        Map<NodeCategory, Integer> onlyEncounter = Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 100,
            NodeCategory.RECOVERY, 0
        );
        checkThrowsIllegalArgument(
            () -> GENERATOR.generate(1, new GameRandom(1), FloorMapGenerator.MapConfig.standard(), onlyEncounter, 0),
            "capping ENCOUNTER nodes with no positive fallback category must throw"
        );
    }

    @FunctionalInterface
    private interface StandardMapCheck {
        void check(int seed, int floor, FloorMapGenerator.FloorMap map);
    }

    private static void forEachStandardMap(StandardMapCheck mapCheck) {
        FloorMapGenerator.MapConfig config = FloorMapGenerator.MapConfig.standard();
        for (int seed = 0; seed < 300; seed++) {
            for (int floor = 1; floor <= 7; floor++) {
                mapCheck.check(seed, floor, GENERATOR.generate(floor, seed, config));
            }
        }
    }

    private static FloorMapGenerator.FloorMap generateCapped(int seed, int maxEventNodes) {
        return GENERATOR.generate(
            1,
            new GameRandom(seed),
            FloorMapGenerator.MapConfig.standard(),
            HEAVY_EVENT_WEIGHTS,
            maxEventNodes
        );
    }

    private static long countEncounterNodes(FloorMapGenerator.FloorMap map) {
        return map.allNodes().stream()
            .filter(node -> node.category() == NodeCategory.ENCOUNTER)
            .count();
    }

    private static void checkReachabilityAndEdges(
        FloorMapGenerator.FloorMap map,
        FloorMapGenerator.MapConfig config
    ) {
        Map<String, FloorMapGenerator.Node> nodes = new HashMap<>();
        nodes.put(map.start().id(), map.start());
        nodes.put(map.end().id(), map.end());
        map.columns().forEach(column -> column.forEach(node -> nodes.put(node.id(), node)));

        Map<String, Set<String>> outgoing = new HashMap<>();
        Map<String, Set<String>> incoming = new HashMap<>();
        Map<String, Integer> incomingCounts = new HashMap<>();
        map.edges().forEach(edge -> {
            FloorMapGenerator.Node from = nodes.get(edge.from());
            FloorMapGenerator.Node to = nodes.get(edge.to());
            check(from != null && to != null, "edges must reference existing nodes");
            check(to.column() == from.column() + 1, "edges must connect only to the next column");
            outgoing.computeIfAbsent(edge.from(), ignored -> new HashSet<>()).add(edge.to());
            incoming.computeIfAbsent(edge.to(), ignored -> new HashSet<>()).add(edge.from());
            incomingCounts.merge(edge.to(), 1, Integer::sum);
        });

        for (int columnIndex = 0; columnIndex < map.columns().size(); columnIndex++) {
            for (FloorMapGenerator.Node node : map.columns().get(columnIndex)) {
                int incomingCount = incomingCounts.getOrDefault(node.id(), 0);
                check(incomingCount >= 1, "every intermediate node must have an incoming edge");
                if (columnIndex < map.columns().size() - 1) {
                    int connections = outgoing.getOrDefault(node.id(), Set.of()).size();
                    check(connections >= config.minConnections() && connections <= config.maxConnections(),
                        "intermediate nodes must honor connection limits");
                }
            }
        }

        Set<String> reachable = new HashSet<>();
        ArrayDeque<String> pending = new ArrayDeque<>();
        pending.add(map.start().id());
        while (!pending.isEmpty()) {
            String current = pending.removeFirst();
            if (reachable.add(current)) {
                pending.addAll(outgoing.getOrDefault(current, Set.of()));
            }
        }
        check(reachable.size() == nodes.size(), "every node must be reachable from the start");

        Set<String> canReachEnd = new HashSet<>();
        ArrayDeque<String> reversePending = new ArrayDeque<>();
        reversePending.add(map.end().id());
        while (!reversePending.isEmpty()) {
            String current = reversePending.removeFirst();
            if (canReachEnd.add(current)) {
                reversePending.addAll(incoming.getOrDefault(current, Set.of()));
            }
        }
        for (String id : nodes.keySet()) {
            check(canReachEnd.contains(id), "every node must be able to reach the end");
        }
    }

    private static void checkThrowsIllegalArgument(Runnable action, String message) {
        boolean threw = false;
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        check(threw, message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
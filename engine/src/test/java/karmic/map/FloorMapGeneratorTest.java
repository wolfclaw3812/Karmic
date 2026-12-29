package karmic.map;

import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.GameRandom;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class FloorMapGeneratorTest {
    private static final FloorMapGenerator GENERATOR = new FloorMapGenerator();

    public static void main(String[] args) {
        standardMapsAreDeterministicAndReachable();
        configurableColumnBoundsAreHonored();
        singleConnectionLayoutsRemainReachable();
        multipleConnectionLayoutsHonorTheirMinimum();
        firstColumnHonorsMinimumNodeCount();
        generatorConsumesTheSharedRandomStream();
        eventNodeCapLimitsEncounterNodesWithoutColumnBias();
    }

    private static void standardMapsAreDeterministicAndReachable() {
        FloorMapGenerator.MapConfig config = FloorMapGenerator.MapConfig.standard();
        for (int seed = 0; seed < 300; seed++) {
            for (int floor = 1; floor <= 7; floor++) {
                FloorMapGenerator.FloorMap map = GENERATOR.generate(floor, seed, config);
                check(map.equals(GENERATOR.generate(floor, seed, config)), "same seed must reproduce a map");
                check(map.columns().size() == 8, "standard maps must have eight intermediate columns");
                checkReachabilityAndEdges(map, config);
            }
        }
    }

    private static void configurableColumnBoundsAreHonored() {
        FloorMapGenerator.MapConfig config = new FloorMapGenerator.MapConfig(2, 5, 1, 4, 1, 3);
        for (int seed = 0; seed < 300; seed++) {
            int count = GENERATOR.generate(1, seed, config).columns().size();
            check(count >= 2 && count <= 5, "configured column bounds must be honored");
        }
    }

    private static void singleConnectionLayoutsRemainReachable() {
        FloorMapGenerator.MapConfig config = new FloorMapGenerator.MapConfig(1, 1, 1, 4, 1, 1);
        for (int seed = 0; seed < 100; seed++) {
            checkReachabilityAndEdges(GENERATOR.generate(1, seed, config), config);
        }
    }

    private static void multipleConnectionLayoutsHonorTheirMinimum() {
        FloorMapGenerator.MapConfig config = new FloorMapGenerator.MapConfig(3, 3, 2, 4, 2, 3);
        for (int seed = 0; seed < 100; seed++) {
            checkReachabilityAndEdges(GENERATOR.generate(1, seed, config), config);
        }
    }

    private static void firstColumnHonorsMinimumNodeCount() {
        FloorMapGenerator.MapConfig config = new FloorMapGenerator.MapConfig(1, 1, 2, 4, 1, 1);
        for (int seed = 0; seed < 100; seed++) {
            FloorMapGenerator.FloorMap map = GENERATOR.generate(1, seed, config);
            check(map.columns().get(0).size() >= config.minNodesPerColumn(),
                "the start node connects to every first-column node");
        }
    }

    private static void generatorConsumesTheSharedRandomStream() {
        FloorMapGenerator.MapConfig config = FloorMapGenerator.MapConfig.standard();
        GameRandom first = new GameRandom(99);
        GameRandom second = new GameRandom(99);
        FloorMapGenerator.FloorMap firstMap = GENERATOR.generate(1, first, config);
        FloorMapGenerator.FloorMap secondMap = GENERATOR.generate(1, second, config);
        check(firstMap.equals(secondMap), "shared RNG streams with the same seed must produce the same map");
        check(first.nextInt(0, 1000) == second.nextInt(0, 1000),
            "map generation must consume the caller's RNG rather than reseeding internally");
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

    private static void eventNodeCapLimitsEncounterNodesWithoutColumnBias() {
        FloorMapGenerator.MapConfig config = FloorMapGenerator.MapConfig.standard();
        Map<NodeCategory, Integer> heavyEventWeights = Map.of(
            NodeCategory.COMBAT, 20,
            NodeCategory.BOUNTY, 10,
            NodeCategory.ENCOUNTER, 80,
            NodeCategory.RECOVERY, 10
        );

        for (int seed = 0; seed < 100; seed++) {
            FloorMapGenerator.FloorMap zeroCapMap = GENERATOR.generate(
                1,
                new GameRandom(seed),
                config,
                heavyEventWeights,
                0
            );
            long eventNodes = zeroCapMap.allNodes().stream()
                .filter(node -> node.category() == NodeCategory.ENCOUNTER)
                .count();
            check(eventNodes == 0, "floor with 0 possible events must generate 0 ENCOUNTER nodes");
            checkReachabilityAndEdges(zeroCapMap, config);
        }

        int earlyColumnEvents = 0;
        int lateColumnEvents = 0;
        for (int seed = 0; seed < 200; seed++) {
            FloorMapGenerator.FloorMap capped = GENERATOR.generate(
                1,
                new GameRandom(seed),
                config,
                heavyEventWeights,
                2
            );
            FloorMapGenerator.FloorMap duplicate = GENERATOR.generate(
                1,
                new GameRandom(seed),
                config,
                heavyEventWeights,
                2
            );
            check(capped.equals(duplicate), "capped event map generation must remain deterministic");
            checkReachabilityAndEdges(capped, config);

            int eventNodes = 0;
            for (FloorMapGenerator.Node node : capped.allNodes()) {
                if (node.category() == NodeCategory.ENCOUNTER) {
                    eventNodes++;
                    if (node.column() <= 4) {
                        earlyColumnEvents++;
                    } else {
                        lateColumnEvents++;
                    }
                }
            }
            check(eventNodes <= 2, "floor must never generate more ENCOUNTER nodes than maxEventNodes");
        }
        check(earlyColumnEvents > 0 && lateColumnEvents > 0,
            "capped event nodes must appear across both early and late columns");

        boolean threwNegative = false;
        try {
            GENERATOR.generate(1, new GameRandom(1), config, heavyEventWeights, -1);
        } catch (IllegalArgumentException expected) {
            threwNegative = true;
        }
        check(threwNegative, "negative maxEventNodes must be rejected");

        Map<NodeCategory, Integer> onlyEncounter = Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 100,
            NodeCategory.RECOVERY, 0
        );
        boolean threwNoFallback = false;
        try {
            GENERATOR.generate(1, new GameRandom(1), config, onlyEncounter, 0);
        } catch (IllegalArgumentException expected) {
            threwNoFallback = true;
        }
        check(threwNoFallback, "capping ENCOUNTER nodes with no positive fallback category must throw");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}

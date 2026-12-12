package karmic.map;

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

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}

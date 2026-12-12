package karmic.map;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class FloorMapGenerator {
    public FloorMap generate(int floor, long seed, MapConfig config) {
        if (floor < 1 || floor > 7) {
            throw new IllegalArgumentException("floor must be between 1 and 7");
        }

        Random random = new Random(seed);
        int columnCount = random.nextInt(config.minColumns(), config.maxColumns() + 1);
        List<List<Node>> columns = new ArrayList<>(columnCount);
        int previousColumnSize = 1;

        for (int columnIndex = 1; columnIndex <= columnCount; columnIndex++) {
            int requestedSize = random.nextInt(config.minNodesPerColumn(), config.maxNodesPerColumn() + 1);
            int maxReachableSize = (int) Math.min(
                config.maxNodesPerColumn(),
                (long) previousColumnSize * config.maxConnections()
            );
            int columnSize = Math.min(requestedSize, maxReachableSize);
            List<Node> column = new ArrayList<>(columnSize);
            for (int nodeIndex = 0; nodeIndex < columnSize; nodeIndex++) {
                column.add(new Node(nodeId(floor, columnIndex, nodeIndex), columnIndex, nodeIndex));
            }
            columns.add(column);
            previousColumnSize = columnSize;
        }

        Node start = new Node("floor-" + floor + "-start", 0, 0);
        Node end = new Node("floor-" + floor + "-end", columnCount + 1, 0);
        Set<Edge> edges = new LinkedHashSet<>();

        for (Node node : columns.get(0)) {
            edges.add(new Edge(start.id(), node.id()));
        }

        for (int columnIndex = 0; columnIndex < columns.size() - 1; columnIndex++) {
            addLayerEdges(columns.get(columnIndex), columns.get(columnIndex + 1), config, random, edges);
        }

        for (Node node : columns.get(columns.size() - 1)) {
            edges.add(new Edge(node.id(), end.id()));
        }

        return new FloorMap(floor, start, columns, end, List.copyOf(edges));
    }

    private static void addLayerEdges(
        List<Node> sources,
        List<Node> targets,
        MapConfig config,
        Random random,
        Set<Edge> edges
    ) {
        List<Set<Integer>> targetIndexesBySource = new ArrayList<>(sources.size());
        for (int sourceIndex = 0; sourceIndex < sources.size(); sourceIndex++) {
            Set<Integer> targetIndexes = new LinkedHashSet<>();
            targetIndexes.add(sourceIndex % targets.size());
            targetIndexesBySource.add(targetIndexes);
        }

        for (int targetIndex = 0; targetIndex < targets.size(); targetIndex++) {
            final int missingTarget = targetIndex;
            boolean alreadyConnected = targetIndexesBySource.stream()
                .anyMatch(targetIndexes -> targetIndexes.contains(missingTarget));
            if (!alreadyConnected) {
                targetIndexesBySource.get(targetIndex % sources.size()).add(targetIndex);
            }
        }

        int maxConnections = Math.min(config.maxConnections(), targets.size());
        for (int sourceIndex = 0; sourceIndex < sources.size(); sourceIndex++) {
            Set<Integer> targetIndexes = targetIndexesBySource.get(sourceIndex);
            int minimumConnections = config.minConnections();
            int desiredConnections = random.nextInt(minimumConnections, maxConnections + 1);
            while (targetIndexes.size() < desiredConnections) {
                targetIndexes.add(random.nextInt(targets.size()));
            }
            for (int targetIndex : targetIndexes) {
                edges.add(new Edge(sources.get(sourceIndex).id(), targets.get(targetIndex).id()));
            }
        }
    }

    private static String nodeId(int floor, int columnIndex, int nodeIndex) {
        return "floor-" + floor + "-column-" + columnIndex + "-node-" + nodeIndex;
    }

    public record MapConfig(
        int minColumns,
        int maxColumns,
        int minNodesPerColumn,
        int maxNodesPerColumn,
        int minConnections,
        int maxConnections
    ) {
        public MapConfig {
            if (minColumns < 1 || maxColumns < minColumns || maxColumns == Integer.MAX_VALUE) {
                throw new IllegalArgumentException("column limits must be positive, ordered, and below Integer.MAX_VALUE");
            }
            if (minNodesPerColumn < 1 || maxNodesPerColumn < minNodesPerColumn
                || maxNodesPerColumn == Integer.MAX_VALUE) {
                throw new IllegalArgumentException("node limits must be positive, ordered, and below Integer.MAX_VALUE");
            }
            if (minConnections < 1 || maxConnections < minConnections
                || maxConnections == Integer.MAX_VALUE || minConnections > minNodesPerColumn) {
                throw new IllegalArgumentException("connection limits are invalid for the configured node limits");
            }
        }

        public static MapConfig standard() {
            return new MapConfig(8, 8, 1, 4, 1, 3);
        }
    }

    public record Node(String id, int column, int index) {}

    public record Edge(String from, String to) {}

    public record FloorMap(int floor, Node start, List<List<Node>> columns, Node end, List<Edge> edges) {
        public FloorMap {
            columns = columns.stream().map(List::copyOf).toList();
            edges = List.copyOf(edges);
        }
    }
}

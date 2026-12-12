package karmic.map;

import karmic.data.VariablesConfig;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.GameRandom;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class FloorMapGenerator {
    public static final int STANDARD_TOTAL_FLOORS = 7;

    public static Map<NodeCategory, Integer> defaultCategoryWeights() {
        Map<NodeCategory, Integer> weights = new EnumMap<>(NodeCategory.class);
        for (NodeCategory category : NodeCategory.values()) {
            weights.put(category, 20);
        }
        return Map.copyOf(weights);
    }

    public static Map<NodeCategory, Integer> categoryWeightsFromVariables(VariablesConfig variables) {
        Objects.requireNonNull(variables, "variables must not be null");
        Map<String, Integer> raw = variables.nodeCategoryWeights();
        Map<NodeCategory, Integer> weights = new EnumMap<>(NodeCategory.class);
        for (NodeCategory category : NodeCategory.values()) {
            Integer weight = raw.get(category.name().toLowerCase());
            if (weight == null) {
                throw new IllegalArgumentException("Missing node category weight for: " + category);
            }
            weights.put(category, weight);
        }
        return Map.copyOf(weights);
    }

    public List<FloorMap> generateRunMaps(
        int totalFloors,
        GameRandom random,
        MapConfig config,
        Map<NodeCategory, Integer> categoryWeights
    ) {
        if (totalFloors < 1) {
            throw new IllegalArgumentException("totalFloors must be at least 1");
        }
        Objects.requireNonNull(random, "random must not be null");
        Objects.requireNonNull(config, "config must not be null");
        List<FloorMap> floors = new ArrayList<>(totalFloors);
        for (int floor = 1; floor <= totalFloors; floor++) {
            floors.add(generate(floor, random, config, categoryWeights));
        }
        return List.copyOf(floors);
    }

    public List<FloorMap> generateRunMaps(GameRandom random, MapConfig config) {
        return generateRunMaps(STANDARD_TOTAL_FLOORS, random, config, defaultCategoryWeights());
    }

    public FloorMap generate(int floor, long seed, MapConfig config) {
        return generate(floor, new GameRandom(seed), config, defaultCategoryWeights());
    }

    public FloorMap generate(int floor, GameRandom random, MapConfig config) {
        return generate(floor, random, config, defaultCategoryWeights());
    }

    public FloorMap generate(
        int floor,
        GameRandom random,
        MapConfig config,
        Map<NodeCategory, Integer> categoryWeights
    ) {
        if (floor < 1 || floor > STANDARD_TOTAL_FLOORS) {
            throw new IllegalArgumentException("floor must be between 1 and " + STANDARD_TOTAL_FLOORS);
        }
        Objects.requireNonNull(random, "random must not be null");
        Objects.requireNonNull(config, "config must not be null");
        Map<NodeCategory, Integer> validatedWeights = validateCategoryWeights(categoryWeights);

        int columnCount = random.nextInt(config.minColumns(), config.maxColumns() + 1);
        List<List<Node>> columns = new ArrayList<>(columnCount);
        int previousColumnSize = 1;

        for (int columnIndex = 1; columnIndex <= columnCount; columnIndex++) {
            int requestedSize = random.nextInt(config.minNodesPerColumn(), config.maxNodesPerColumn() + 1);
            int maxReachableSize = columnIndex == 1
                ? config.maxNodesPerColumn()
                : (int) Math.min(
                    config.maxNodesPerColumn(),
                    (long) previousColumnSize * config.maxConnections()
                );
            int columnSize = Math.min(requestedSize, maxReachableSize);
            List<Node> column = new ArrayList<>(columnSize);
            for (int nodeIndex = 0; nodeIndex < columnSize; nodeIndex++) {
                NodeCategory category = sampleCategory(random, validatedWeights);
                column.add(new Node(nodeId(floor, columnIndex, nodeIndex), columnIndex, nodeIndex, category));
            }
            columns.add(column);
            previousColumnSize = columnSize;
        }

        Node start = new Node("floor-" + floor + "-start", 0, 0, null);
        Node end = new Node("floor-" + floor + "-end", columnCount + 1, 0, NodeCategory.COMBAT);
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

    private static Map<NodeCategory, Integer> validateCategoryWeights(Map<NodeCategory, Integer> categoryWeights) {
        Objects.requireNonNull(categoryWeights, "categoryWeights must not be null");
        Map<NodeCategory, Integer> normalized = new EnumMap<>(NodeCategory.class);
        long totalWeight = 0;
        for (NodeCategory category : NodeCategory.values()) {
            int weight = categoryWeights.getOrDefault(category, 0);
            if (weight < 0) {
                throw new IllegalArgumentException("Node category weight must be non-negative for " + category);
            }
            normalized.put(category, weight);
            totalWeight += weight;
        }
        if (totalWeight <= 0) {
            throw new IllegalArgumentException("At least one node category must have a positive weight");
        }
        return normalized;
    }

    private static NodeCategory sampleCategory(GameRandom random, Map<NodeCategory, Integer> weights) {
        long totalWeight = 0;
        for (NodeCategory category : NodeCategory.values()) {
            totalWeight += weights.get(category);
        }
        long roll = random.nextLong(totalWeight);
        long cumulative = 0;
        for (NodeCategory category : NodeCategory.values()) {
            cumulative += weights.get(category);
            if (roll < cumulative) {
                return category;
            }
        }
        throw new IllegalStateException("Weighted category sampling failed");
    }

    private static void addLayerEdges(
        List<Node> sources,
        List<Node> targets,
        MapConfig config,
        GameRandom random,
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

    public record Node(String id, int column, int index, NodeCategory category) {
        public Node(String id, int column, int index) {
            this(id, column, index, null);
        }
    }

    public record Edge(String from, String to) {}

    public record FloorMap(int floor, Node start, List<List<Node>> columns, Node end, List<Edge> edges) {
        public FloorMap {
            columns = columns.stream().map(List::copyOf).toList();
            edges = List.copyOf(edges);
        }

        public List<Node> allNodes() {
            List<Node> all = new ArrayList<>();
            all.add(start);
            for (List<Node> column : columns) {
                all.addAll(column);
            }
            all.add(end);
            return List.copyOf(all);
        }

        public Map<String, Node> nodesById() {
            Map<String, Node> index = new LinkedHashMap<>();
            index.put(start.id(), start);
            for (List<Node> column : columns) {
                for (Node node : column) {
                    index.put(node.id(), node);
                }
            }
            index.put(end.id(), end);
            return Map.copyOf(index);
        }

        public Optional<Node> findNode(String nodeId) {
            if (nodeId == null) {
                return Optional.empty();
            }
            if (start.id().equals(nodeId)) {
                return Optional.of(start);
            }
            if (end.id().equals(nodeId)) {
                return Optional.of(end);
            }
            for (List<Node> column : columns) {
                for (Node node : column) {
                    if (node.id().equals(nodeId)) {
                        return Optional.of(node);
                    }
                }
            }
            return Optional.empty();
        }

        public List<String> outgoingNodeIds(String nodeId) {
            List<String> targets = new ArrayList<>();
            for (Edge edge : edges) {
                if (edge.from().equals(nodeId)) {
                    targets.add(edge.to());
                }
            }
            return List.copyOf(targets);
        }

        public List<String> incomingNodeIds(String nodeId) {
            List<String> sources = new ArrayList<>();
            for (Edge edge : edges) {
                if (edge.to().equals(nodeId)) {
                    sources.add(edge.from());
                }
            }
            return List.copyOf(sources);
        }

        public boolean isStartNode(String nodeId) {
            return start.id().equals(nodeId);
        }

        public boolean isEndNode(String nodeId) {
            return end.id().equals(nodeId);
        }
    }
}

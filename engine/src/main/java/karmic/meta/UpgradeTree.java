package karmic.meta;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class UpgradeTree {
    private static final UpgradeTree EMPTY = new UpgradeTree(List.of(), List.of());

    private final Map<String, PermanentUpgradeNode> nodesById;
    private final List<PermanentUpgradeNode> topologicalOrder;
    private final Map<String, DifficultyModifierNode> difficultyModifiersById;
    private final List<DifficultyModifierNode> difficultyModifiers;

    public UpgradeTree(Collection<PermanentUpgradeNode> nodes) {
        this(nodes, List.of());
    }

    public UpgradeTree(
        Collection<PermanentUpgradeNode> nodes,
        Collection<DifficultyModifierNode> difficultyModifiers
    ) {
        if (nodes == null) {
            throw new IllegalArgumentException("Upgrade nodes must not be null");
        }
        if (difficultyModifiers == null) {
            throw new IllegalArgumentException("Difficulty modifiers must not be null");
        }
        Map<String, PermanentUpgradeNode> indexed = new LinkedHashMap<>();
        for (PermanentUpgradeNode node : nodes) {
            if (node == null) {
                throw new IllegalArgumentException("Upgrade node must not be null");
            }
            if (indexed.putIfAbsent(node.id(), node) != null) {
                throw new IllegalArgumentException("Duplicate upgrade ID: " + node.id());
            }
        }

        Map<String, Integer> inDegree = new LinkedHashMap<>();
        Map<String, List<String>> dependents = new HashMap<>();
        for (PermanentUpgradeNode node : indexed.values()) {
            inDegree.put(node.id(), node.prerequisiteIds().size());
            for (String prereq : node.prerequisiteIds()) {
                if (prereq.equals(node.id())) {
                    throw new IllegalArgumentException("Upgrade cannot depend on itself: " + node.id());
                }
                if (!indexed.containsKey(prereq)) {
                    throw new IllegalArgumentException(
                        "Upgrade '" + node.id() + "' references unknown prerequisite: " + prereq
                    );
                }
                dependents.computeIfAbsent(prereq, ignored -> new ArrayList<>()).add(node.id());
            }
        }

        Deque<String> ready = new ArrayDeque<>();
        for (Map.Entry<String, Integer> entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                ready.addLast(entry.getKey());
            }
        }

        List<PermanentUpgradeNode> ordered = new ArrayList<>(indexed.size());
        while (!ready.isEmpty()) {
            String currentId = ready.removeFirst();
            ordered.add(indexed.get(currentId));
            for (String dependentId : dependents.getOrDefault(currentId, List.of())) {
                int updated = inDegree.get(dependentId) - 1;
                inDegree.put(dependentId, updated);
                if (updated == 0) {
                    ready.addLast(dependentId);
                }
            }
        }

        if (ordered.size() != indexed.size()) {
            throw new IllegalArgumentException("Upgrade tree contains a prerequisite cycle");
        }

        this.nodesById = Collections.unmodifiableMap(indexed);
        this.topologicalOrder = List.copyOf(ordered);

        Map<String, DifficultyModifierNode> indexedModifiers = new LinkedHashMap<>();
        for (DifficultyModifierNode modifier : difficultyModifiers) {
            if (modifier == null) {
                throw new IllegalArgumentException("Difficulty modifier must not be null");
            }
            if (indexed.containsKey(modifier.id())) {
                throw new IllegalArgumentException(
                    "Difficulty modifier ID collides with permanent upgrade ID: " + modifier.id()
                );
            }
            if (indexedModifiers.putIfAbsent(modifier.id(), modifier) != null) {
                throw new IllegalArgumentException("Duplicate difficulty modifier ID: " + modifier.id());
            }
        }
        this.difficultyModifiersById = Collections.unmodifiableMap(indexedModifiers);
        this.difficultyModifiers = List.copyOf(indexedModifiers.values());
    }

    public static UpgradeTree empty() {
        return EMPTY;
    }

    public Optional<PermanentUpgradeNode> find(String id) {
        return Optional.ofNullable(nodesById.get(id));
    }

    public List<PermanentUpgradeNode> nodesInTopologicalOrder() {
        return topologicalOrder;
    }

    public Set<String> allIds() {
        return nodesById.keySet();
    }

    public int size() {
        return nodesById.size();
    }

    public boolean isEmpty() {
        return nodesById.isEmpty();
    }

    public Optional<DifficultyModifierNode> findDifficultyModifier(String id) {
        return Optional.ofNullable(difficultyModifiersById.get(id));
    }

    public List<DifficultyModifierNode> difficultyModifiers() {
        return difficultyModifiers;
    }

    public Set<String> difficultyModifierIds() {
        return difficultyModifiersById.keySet();
    }
}

package karmic.data;

import com.fasterxml.jackson.databind.JsonNode;
import karmic.map.FloorMapGenerator;

import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

public record VariablesConfig(
    Map<String, Integer> integerValues,
    Map<String, Integer> nodeCategoryWeights,
    Map<String, JsonNode> deferredValues,
    Set<String> unresolvedKeys
) {
    public VariablesConfig {
        integerValues = Map.copyOf(integerValues);
        nodeCategoryWeights = Map.copyOf(nodeCategoryWeights);
        deferredValues = Map.copyOf(deferredValues);
        unresolvedKeys = Set.copyOf(unresolvedKeys);
    }

    public int requireInt(String key) {
        Integer value = integerValues.get(key);
        if (value == null) {
            throw new IllegalStateException("Configuration value is unresolved or missing: " + key);
        }
        return value;
    }

    public OptionalInt findInt(String key) {
        Integer value = integerValues.get(key);
        return value == null ? OptionalInt.empty() : OptionalInt.of(value);
    }

    public FloorMapGenerator.MapConfig floorMapConfig() {
        return new FloorMapGenerator.MapConfig(
            requireInt("min_columns_per_floor"),
            requireInt("max_columns_per_floor"),
            requireInt("min_nodes_per_column"),
            requireInt("max_nodes_per_column"),
            requireInt("min_node_connections"),
            requireInt("max_node_connections")
        );
    }
}

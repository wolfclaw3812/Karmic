package karmic.data;

import com.fasterxml.jackson.databind.JsonNode;
import karmic.map.FloorMapGenerator;

import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;

public record VariablesConfig(
    Map<String, Integer> integerValues,
    Map<String, Double> decimalValues,
    Map<String, Integer> nodeCategoryWeights,
    Map<String, JsonNode> deferredValues,
    Set<String> unresolvedKeys
) {
    public VariablesConfig {
        integerValues = Map.copyOf(integerValues);
        decimalValues = Map.copyOf(decimalValues);
        nodeCategoryWeights = Map.copyOf(nodeCategoryWeights);
        deferredValues = Map.copyOf(deferredValues);
        unresolvedKeys = Set.copyOf(unresolvedKeys);
    }

    public VariablesConfig(
        Map<String, Integer> integerValues,
        Map<String, Integer> nodeCategoryWeights,
        Map<String, JsonNode> deferredValues,
        Set<String> unresolvedKeys
    ) {
        this(integerValues, Map.of(), nodeCategoryWeights, deferredValues, unresolvedKeys);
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

    public double requireDouble(String key) {
        Double value = decimalValues.get(key);
        if (value == null) {
            throw new IllegalStateException("Configuration decimal value is unresolved or missing: " + key);
        }
        return value;
    }

    public OptionalDouble findDouble(String key) {
        Double value = decimalValues.get(key);
        return value == null ? OptionalDouble.empty() : OptionalDouble.of(value);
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

    public List<Integer> realmBreakthroughThresholds() {
        return List.of(
            requireInt("realm_2_breakthrough_threshold"),
            requireInt("realm_3_breakthrough_threshold"),
            requireInt("realm_4_breakthrough_threshold"),
            requireInt("realm_5_breakthrough_threshold")
        );
    }

    public List<Integer> baseQiDrawnByRealm() {
        return List.of(
            requireInt("realm_1_base_qi_drawn"),
            requireInt("realm_2_base_qi_drawn"),
            requireInt("realm_3_base_qi_drawn"),
            requireInt("realm_4_base_qi_drawn"),
            requireInt("realm_5_base_qi_drawn")
        );
    }

    public int baseQiDrawnForRealm(int realmLevel) {
        if (realmLevel < 1 || realmLevel > 5) {
            throw new IllegalArgumentException("realmLevel must be in 1..5");
        }
        return requireInt("realm_" + realmLevel + "_base_qi_drawn");
    }
}

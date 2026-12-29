package karmic.data;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.engine.NumericValues;
import karmic.engine.WarningLog;
import karmic.map.FloorMapGenerator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class VariablesLoader {
    public static final List<String> REALM_BREAKTHROUGH_THRESHOLD_KEYS = List.of(
        "realm_2_breakthrough_threshold",
        "realm_3_breakthrough_threshold",
        "realm_4_breakthrough_threshold",
        "realm_5_breakthrough_threshold"
    );
    public static final List<String> BASE_QI_DRAWN_BY_REALM_KEYS = List.of(
        "realm_1_base_qi_drawn",
        "realm_2_base_qi_drawn",
        "realm_3_base_qi_drawn",
        "realm_4_base_qi_drawn",
        "realm_5_base_qi_drawn"
    );
    private static final List<String> INTEGER_KEYS = List.of(
        "max_nested_trigger_depth",
        "max_enemies_per_combat",
        "max_qi_per_element",
        "max_spirit_root",
        "min_spirit_root",
        "max_status_stacks",
        "total_floors",
        "min_columns_per_floor",
        "max_columns_per_floor",
        "min_nodes_per_column",
        "max_nodes_per_column",
        "min_node_connections",
        "max_node_connections",
        "base_talent_reroll_cost",
        "base_root_reroll_cost",
        "base_cultivation_points_per_node",
        "base_karma_points_per_node",
        "karma_points_on_victory",
        "karma_points_on_defeat",
        "realm_2_breakthrough_threshold",
        "realm_3_breakthrough_threshold",
        "realm_4_breakthrough_threshold",
        "realm_5_breakthrough_threshold",
        "realm_1_base_qi_drawn",
        "realm_2_base_qi_drawn",
        "realm_3_base_qi_drawn",
        "realm_4_base_qi_drawn",
        "realm_5_base_qi_drawn",
        "player_starting_max_hp",
        "player_starting_speed"
    );
    public static final List<String> DECIMAL_KEYS = List.of(
        "vulnerable_attack_multiplier",
        "weak_attack_multiplier",
        "ferocity_attack_multiplier"
    );
    private static final Set<String> UNRESOLVED_ALLOWED = Set.of(
        "min_spirit_root",
        "base_talent_reroll_cost",
        "base_root_reroll_cost",
        "base_cultivation_points_per_node",
        "base_karma_points_per_node",
        "karma_points_on_victory",
        "karma_points_on_defeat",
        "realm_2_breakthrough_threshold",
        "realm_3_breakthrough_threshold",
        "realm_4_breakthrough_threshold",
        "realm_5_breakthrough_threshold",
        "realm_1_base_qi_drawn",
        "realm_2_base_qi_drawn",
        "realm_3_base_qi_drawn",
        "realm_4_base_qi_drawn",
        "realm_5_base_qi_drawn",
        "player_starting_max_hp",
        "player_starting_speed"
    );
    private static final Set<String> NODE_CATEGORY_KEYS = Set.of(
        "combat", "bounty", "encounter", "recovery"
    );
    private static final Set<String> TALENT_RARITY_KEYS = Set.of(
        "common", "uncommon", "rare", "legendary"
    );
    private static final Map<String, Integer> DOMAIN_MAXIMUMS = Map.of(
        "max_enemies_per_combat", 10,
        "max_qi_per_element", 1 << 10,
        "max_spirit_root", 1 << 10,
        "min_spirit_root", 1 << 10,
        "max_status_stacks", (1 << 16) - 1
    );

    private final WarningLog warningLog;
    private final ObjectMapper objectMapper = new ObjectMapper(
        JsonFactory.builder().enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS).build()
    );

    public VariablesLoader(WarningLog warningLog) {
        this.warningLog = warningLog;
    }

    public VariablesConfig load(Path source) throws IOException {
        JsonNode root;
        try (var reader = Files.newBufferedReader(source)) {
            root = objectMapper.readTree(reader);
        } catch (IOException exception) {
            warningLog.record(source.toString(), null, "invalid critical configuration: " + exception.getMessage());
            throw new DataLoadException("Invalid critical configuration: " + source, exception);
        }
        if (root == null || !root.isObject()) {
            return fail(source, null, "expected a JSON object at the root");
        }

        Map<String, Integer> values = new HashMap<>();
        Map<String, Double> decimalValues = new HashMap<>();
        Set<String> unresolved = new HashSet<>();
        List<String> errors = new ArrayList<>();

        for (String key : INTEGER_KEYS) {
            JsonNode value = root.get(key);
            if (value == null) {
                errors.add(key + " is required");
                continue;
            }
            if (value.isTextual() && "TODO".equals(value.textValue()) && UNRESOLVED_ALLOWED.contains(key)) {
                unresolved.add(key);
                continue;
            }
            Integer parsed = parseInteger(source, key, value, errors);
            if (parsed != null) {
                values.put(key, parsed);
            }
        }

        for (String key : DECIMAL_KEYS) {
            JsonNode value = root.get(key);
            if (value == null) {
                errors.add(key + " is required");
                continue;
            }
            Double parsed = parseDecimal(source, key, value, errors);
            if (parsed != null) {
                decimalValues.put(key, parsed);
            }
        }

        Map<String, Integer> weights = parseNodeCategoryWeights(source, root.get("node_category_weights"), errors);
        Map<String, Integer> talentRarityWeights = parseTalentRarityWeights(
            source, root.get("talent_rarity_weights"), errors
        );
        for (String error : errors) {
            warningLog.record(source.toString(), null, error);
        }
        if (!errors.isEmpty()) {
            throw new DataLoadException("Invalid critical configuration: " + source);
        }
        validateRelationships(source, values, unresolved, talentRarityWeights);
        return new VariablesConfig(values, decimalValues, weights, talentRarityWeights, Map.of(), unresolved);
    }

    private Double parseDecimal(Path source, String key, JsonNode value, List<String> errors) throws IOException {
        if (!value.isNumber()) {
            errors.add(key + " must be a number");
            return null;
        }
        double numericValue = value.doubleValue();
        if (!Double.isFinite(numericValue)) {
            return NumericValues.finiteOrMaximum(
                numericValue, Integer.MAX_VALUE, warningLog, source.toString(), key
            );
        }
        if (numericValue < 0) {
            errors.add(key + " must not be negative");
            return null;
        }
        return numericValue;
    }

    private Integer parseInteger(Path source, String key, JsonNode value, List<String> errors) throws IOException {
        if (!value.isNumber()) {
            errors.add(key + " must be an integer" + (UNRESOLVED_ALLOWED.contains(key) ? " or TODO" : ""));
            return null;
        }

        double numericValue = value.doubleValue();
        if (!Double.isFinite(numericValue)) {
            int maximum = DOMAIN_MAXIMUMS.getOrDefault(key, Integer.MAX_VALUE);
            return (int) NumericValues.finiteOrMaximum(
                numericValue, maximum, warningLog, source.toString(), key
            );
        }
        if (!value.isIntegralNumber()) {
            errors.add(key + " must be an integer");
            return null;
        }
        if (numericValue > Integer.MAX_VALUE || numericValue < Integer.MIN_VALUE) {
            errors.add(key + " is outside the supported integer range");
            return null;
        }
        if (numericValue < 0 && !"player_starting_speed".equals(key)) {
            errors.add(key + " must not be negative");
            return null;
        }
        int maximum = DOMAIN_MAXIMUMS.getOrDefault(key, Integer.MAX_VALUE);
        if (numericValue > maximum) {
            errors.add(key + " exceeds its maximum of " + maximum);
            return null;
        }
        return (int) numericValue;
    }

    private Map<String, Integer> parseNodeCategoryWeights(
        Path source,
        JsonNode categoryWeights,
        List<String> errors
    ) throws IOException {
        Map<String, Integer> result = new HashMap<>();
        if (categoryWeights == null || !categoryWeights.isObject()) {
            errors.add("node_category_weights must be an object");
            return result;
        }
        for (String key : NODE_CATEGORY_KEYS) {
            JsonNode value = categoryWeights.get(key);
            if (value == null) {
                errors.add("node_category_weights." + key + " is required");
                continue;
            }
            Integer parsed = parseInteger(source, "node_category_weights." + key, value, errors);
            if (parsed != null) {
                result.put(key, parsed);
            }
        }
        return result;
    }

    private Map<String, Integer> parseTalentRarityWeights(
        Path source,
        JsonNode rarityWeights,
        List<String> errors
    ) throws IOException {
        Map<String, Integer> result = new HashMap<>();
        if (rarityWeights == null || !rarityWeights.isObject()) {
            errors.add("talent_rarity_weights must be an object");
            return result;
        }
        for (String key : TALENT_RARITY_KEYS) {
            JsonNode value = rarityWeights.get(key);
            if (value == null) {
                errors.add("talent_rarity_weights." + key + " is required");
                continue;
            }
            Integer parsed = parseInteger(source, "talent_rarity_weights." + key, value, errors);
            if (parsed != null) {
                result.put(key, parsed);
            }
        }
        return result;
    }

    private void validateRelationships(
        Path source,
        Map<String, Integer> values,
        Set<String> unresolved,
        Map<String, Integer> talentRarityWeights
    ) throws IOException {
        List<String> errors = new ArrayList<>();
        if (!talentRarityWeights.isEmpty()) {
            long totalRarityWeight = 0;
            for (int weight : talentRarityWeights.values()) {
                totalRarityWeight += weight;
            }
            if (totalRarityWeight <= 0) {
                errors.add("talent_rarity_weights must have at least one positive weight");
            }
        }
        if (values.containsKey("min_columns_per_floor") && values.containsKey("max_columns_per_floor")
            && values.get("min_columns_per_floor") > values.get("max_columns_per_floor")) {
            errors.add("min_columns_per_floor must not exceed max_columns_per_floor");
        }
        if (values.containsKey("min_nodes_per_column") && values.containsKey("max_nodes_per_column")
            && values.get("min_nodes_per_column") > values.get("max_nodes_per_column")) {
            errors.add("min_nodes_per_column must not exceed max_nodes_per_column");
        }
        if (values.containsKey("min_node_connections") && values.containsKey("max_node_connections")
            && values.get("min_node_connections") > values.get("max_node_connections")) {
            errors.add("min_node_connections must not exceed max_node_connections");
        }
        if (!unresolved.contains("min_spirit_root")
            && values.containsKey("min_spirit_root")
            && values.containsKey("max_spirit_root")
            && values.get("min_spirit_root") > values.get("max_spirit_root")) {
            errors.add("min_spirit_root must not exceed max_spirit_root");
        }
        Integer previousThreshold = null;
        String previousThresholdKey = null;
        for (String key : REALM_BREAKTHROUGH_THRESHOLD_KEYS) {
            if (!unresolved.contains(key) && values.containsKey(key)) {
                int currentThreshold = values.get(key);
                if (previousThreshold != null && currentThreshold < previousThreshold) {
                    errors.add(key + " must not be less than " + previousThresholdKey);
                }
                previousThreshold = currentThreshold;
                previousThresholdKey = key;
            }
        }
        if (values.containsKey("total_floors") && values.get("total_floors") != 7) {
            errors.add("total_floors must equal 7");
        }
        if (values.containsKey("max_nested_trigger_depth") && values.get("max_nested_trigger_depth") < 1) {
            errors.add("max_nested_trigger_depth must be at least 1");
        }
        if (values.containsKey("max_enemies_per_combat")
            && (values.get("max_enemies_per_combat") < 1 || values.get("max_enemies_per_combat") > 10)) {
            errors.add("max_enemies_per_combat must be between 1 and 10");
        }
        Set<String> mapConfigKeys = Set.of(
            "min_columns_per_floor",
            "max_columns_per_floor",
            "min_nodes_per_column",
            "max_nodes_per_column",
            "min_node_connections",
            "max_node_connections"
        );
        if (values.keySet().containsAll(mapConfigKeys)) {
            try {
                new FloorMapGenerator.MapConfig(
                    values.get("min_columns_per_floor"),
                    values.get("max_columns_per_floor"),
                    values.get("min_nodes_per_column"),
                    values.get("max_nodes_per_column"),
                    values.get("min_node_connections"),
                    values.get("max_node_connections")
                );
            } catch (IllegalArgumentException exception) {
                errors.add("invalid map configuration: " + exception.getMessage());
            }
        }
        for (String error : errors) {
            warningLog.record(source.toString(), null, error);
        }
        if (!errors.isEmpty()) {
            throw new DataLoadException("Invalid critical configuration: " + source);
        }
    }

    private VariablesConfig fail(Path source, String location, String message) throws IOException {
        warningLog.record(source.toString(), location, message);
        throw new DataLoadException("Invalid critical configuration: " + source + ": " + message);
    }
}

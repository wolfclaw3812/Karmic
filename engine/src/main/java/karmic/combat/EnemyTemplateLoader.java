package karmic.combat;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.combat.EnemyAiModels.AiCondition;
import karmic.combat.EnemyAiModels.AiRule;
import karmic.combat.EnemyAiModels.AiState;
import karmic.combat.EnemyAiModels.AiTransition;
import karmic.combat.EnemyAiModels.EnemyAiProfile;
import karmic.combat.EnemyAiModels.SelectionMode;
import karmic.combat.EnemyAiModels.StatusCondition;
import karmic.combat.EnemyAiModels.TargetPolicy;
import karmic.combat.EnemyAiModels.TransitionTrigger;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.data.ContentLoadResult;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.WarningLog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Loads enemy templates (including optional data-driven AI state machines, combos, and conditions)
 * from JSON files such as {@code data/enemies.json}.
 */
public final class EnemyTemplateLoader {
    private final WarningLog warningLog;
    private final ObjectMapper objectMapper = new ObjectMapper(
        JsonFactory.builder().enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS).build()
    );

    public EnemyTemplateLoader(WarningLog warningLog) {
        this.warningLog = Objects.requireNonNull(warningLog, "warningLog must not be null");
    }

    public ContentLoadResult<EnemyTemplate> loadEnemies(Path source, List<Ability> abilityCatalog) throws IOException {
        Objects.requireNonNull(abilityCatalog, "abilityCatalog must not be null");
        Map<String, Ability> byId = new HashMap<>();
        for (Ability ability : abilityCatalog) {
            byId.put(ability.id(), ability);
        }
        return loadEnemies(source, byId);
    }

    public ContentLoadResult<EnemyTemplate> loadEnemies(Path source, Map<String, Ability> abilitiesById)
        throws IOException {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(abilitiesById, "abilitiesById must not be null");

        JsonNode root;
        try (var reader = Files.newBufferedReader(source)) {
            root = objectMapper.readTree(reader);
        } catch (IOException exception) {
            warningLog.record(source.toString(), null, "invalid enemies JSON: " + exception.getMessage());
            return new ContentLoadResult<>(
                List.of(),
                List.of(new ContentLoadResult.InvalidContent(source.toString(), "enemies", null, "invalid JSON"))
            );
        }

        if (root == null || !root.isObject() || !root.path("enemies").isArray()) {
            warningLog.record(source.toString(), "enemies", "expected 'enemies' array in root JSON object");
            return new ContentLoadResult<>(
                List.of(),
                List.of(new ContentLoadResult.InvalidContent(source.toString(), "enemies", null, "missing enemies array"))
            );
        }

        JsonNode entries = root.get("enemies");
        List<EnemyTemplate> valid = new ArrayList<>();
        List<ContentLoadResult.InvalidContent> invalid = new ArrayList<>();
        Set<Integer> seenIds = new HashSet<>();

        for (int index = 0; index < entries.size(); index++) {
            String location = "enemies[" + index + "]";
            JsonNode entry = entries.get(index);
            if (entry == null || !entry.isObject()) {
                invalid.add(invalidate(source, location, null, "entry must be a JSON object"));
                continue;
            }
            Integer id = intField(entry, "id");
            String name = textField(entry, "name");
            Integer maxHp = intField(entry, "maxHp");
            Double speed = doubleField(entry, "speed");
            Integer baseQiDrawCount = intField(entry, "baseQiDrawCount");
            if (id == null || id < 1) {
                invalid.add(invalidate(source, location, null, "id must be a positive integer"));
                continue;
            }
            String idStr = String.valueOf(id);
            if (name == null || name.isBlank()) {
                invalid.add(invalidate(source, location, idStr, "name must be a non-empty string"));
                continue;
            }
            if (maxHp == null || maxHp < 1) {
                invalid.add(invalidate(source, location, idStr, "maxHp must be a positive integer"));
                continue;
            }
            if (speed == null || !Double.isFinite(speed) || speed < 0.0) {
                invalid.add(invalidate(source, location, idStr, "speed must be a finite non-negative number"));
                continue;
            }
            if (baseQiDrawCount == null || baseQiDrawCount < 0) {
                invalid.add(invalidate(source, location, idStr, "baseQiDrawCount must be a non-negative integer"));
                continue;
            }

            Map<Element, Integer> spiritRoots = parseSpiritRoots(entry.get("spiritRoots"));
            if (spiritRoots == null) {
                invalid.add(invalidate(source, location, idStr, "spiritRoots must map valid Elements to non-negative integers"));
                continue;
            }

            List<Ability> activeAbilities = parseAbilities(entry.get("activeAbilities"), abilitiesById, AbilityType.ACTIVE);
            if (activeAbilities == null) {
                invalid.add(invalidate(source, location, idStr, "activeAbilities must reference known ACTIVE ability IDs"));
                continue;
            }

            List<Ability> passiveAbilities = parseAbilities(entry.get("passiveAbilities"), abilitiesById, AbilityType.PASSIVE);
            if (passiveAbilities == null) {
                invalid.add(invalidate(source, location, idStr, "passiveAbilities must reference known PASSIVE ability IDs"));
                continue;
            }

            Set<String> ownedActiveIds = new HashSet<>();
            for (Ability ability : activeAbilities) {
                ownedActiveIds.add(ability.id());
            }

            ParsedAi parsedAi = parseAi(entry.get("ai"), ownedActiveIds);
            if (parsedAi.error != null) {
                invalid.add(invalidate(source, location, idStr, parsedAi.error));
                continue;
            }

            String sprite = null;
            if (entry.has("sprite") && !entry.get("sprite").isNull()) {
                sprite = textField(entry, "sprite");
                if (sprite == null || sprite.isBlank()) {
                    invalid.add(invalidate(source, location, idStr, "sprite must be a non-empty string when provided"));
                    continue;
                }
            }

            String portrait = null;
            if (entry.has("portrait") && !entry.get("portrait").isNull()) {
                portrait = textField(entry, "portrait");
                if (portrait == null || portrait.isBlank()) {
                    invalid.add(invalidate(source, location, idStr, "portrait must be a non-empty string when provided"));
                    continue;
                }
            }

            Integer realm = null;
            if (entry.has("realm") && !entry.get("realm").isNull()) {
                JsonNode realmNode = entry.get("realm");
                if (!realmNode.isIntegralNumber() || !realmNode.canConvertToInt()) {
                    invalid.add(invalidate(source, location, idStr, "realm must be an integer when provided"));
                    continue;
                }
                realm = realmNode.intValue();
            }

            if (!seenIds.add(id)) {
                invalid.add(invalidate(source, location, idStr, "duplicate enemy ID among valid entries"));
                continue;
            }

            valid.add(new EnemyTemplate(
                id,
                name,
                maxHp,
                speed,
                spiritRoots,
                baseQiDrawCount,
                activeAbilities,
                passiveAbilities,
                parsedAi.profile,
                sprite,
                portrait,
                realm
            ));
        }

        return new ContentLoadResult<>(valid, invalid);
    }

    public static Map<Integer, EnemyTemplate> toMap(List<EnemyTemplate> templates) {
        Objects.requireNonNull(templates, "templates must not be null");
        Map<Integer, EnemyTemplate> map = new LinkedHashMap<>();
        for (EnemyTemplate template : templates) {
            map.put(template.enemyId(), template);
        }
        return Map.copyOf(map);
    }

    private record ParsedAi(EnemyAiProfile profile, String error) {}

    private static ParsedAi parseAi(JsonNode node, Set<String> ownedActiveIds) {
        if (node == null || node.isNull() || (node.isObject() && node.isEmpty())) {
            return new ParsedAi(EnemyAiProfile.EMPTY, null);
        }
        if (!node.isObject()) {
            return new ParsedAi(null, "ai must be a JSON object");
        }

        if (node.has("states")) {
            JsonNode statesNode = node.get("states");
            if (!statesNode.isObject() || statesNode.isEmpty()) {
                return new ParsedAi(null, "ai.states must be a non-empty object");
            }
            Map<String, AiState> states = new LinkedHashMap<>();
            var fields = statesNode.fields();
            while (fields.hasNext()) {
                var field = fields.next();
                String stateName = field.getKey();
                if (stateName == null || stateName.isBlank()) {
                    return new ParsedAi(null, "ai.states contains blank state name");
                }
                ParsedState parsedState = parseState(field.getValue(), ownedActiveIds);
                if (parsedState.error != null) {
                    return new ParsedAi(null, "ai.states." + stateName + ": " + parsedState.error);
                }
                states.put(stateName, parsedState.state);
            }
            String initialState = textField(node, "initialState");
            try {
                return new ParsedAi(new EnemyAiProfile(initialState, states), null);
            } catch (IllegalArgumentException exception) {
                return new ParsedAi(null, "ai: " + exception.getMessage());
            }
        }

        // Single-state shorthand: { "mode": "...", "rules": [...], "transitions": [...] }
        ParsedState parsedState = parseState(node, ownedActiveIds);
        if (parsedState.error != null) {
            return new ParsedAi(null, "ai: " + parsedState.error);
        }
        try {
            return new ParsedAi(
                new EnemyAiProfile(EnemyAiProfile.DEFAULT_STATE, Map.of(EnemyAiProfile.DEFAULT_STATE, parsedState.state)),
                null
            );
        } catch (IllegalArgumentException exception) {
            return new ParsedAi(null, "ai: " + exception.getMessage());
        }
    }

    private record ParsedState(AiState state, String error) {}

    private static ParsedState parseState(JsonNode node, Set<String> ownedActiveIds) {
        if (node == null || !node.isObject()) {
            return new ParsedState(null, "state must be a JSON object");
        }
        SelectionMode mode = SelectionMode.RANDOM;
        if (node.has("mode") && !node.get("mode").isNull()) {
            mode = enumValue(node.get("mode"), SelectionMode.class);
            if (mode == null) {
                return new ParsedState(null, "mode must be RANDOM, PRIORITY, or WEIGHTED");
            }
        }

        List<AiRule> rules = new ArrayList<>();
        if (node.has("rules") && !node.get("rules").isNull()) {
            JsonNode rulesNode = node.get("rules");
            if (!rulesNode.isArray()) {
                return new ParsedState(null, "rules must be an array");
            }
            for (int i = 0; i < rulesNode.size(); i++) {
                ParsedRule parsedRule = parseRule(rulesNode.get(i), ownedActiveIds);
                if (parsedRule.error != null) {
                    return new ParsedState(null, "rules[" + i + "]: " + parsedRule.error);
                }
                rules.add(parsedRule.rule);
            }
        }

        List<AiTransition> transitions = new ArrayList<>();
        if (node.has("transitions") && !node.get("transitions").isNull()) {
            JsonNode transitionsNode = node.get("transitions");
            if (!transitionsNode.isArray()) {
                return new ParsedState(null, "transitions must be an array");
            }
            for (int i = 0; i < transitionsNode.size(); i++) {
                ParsedTransition parsedTransition = parseTransition(transitionsNode.get(i), ownedActiveIds);
                if (parsedTransition.error != null) {
                    return new ParsedState(null, "transitions[" + i + "]: " + parsedTransition.error);
                }
                transitions.add(parsedTransition.transition);
            }
        }

        return new ParsedState(new AiState(mode, rules, transitions), null);
    }

    private record ParsedRule(AiRule rule, String error) {}

    private static ParsedRule parseRule(JsonNode node, Set<String> ownedActiveIds) {
        if (node == null || !node.isObject()) {
            return new ParsedRule(null, "rule must be a JSON object");
        }
        boolean hasAbility = node.has("ability") && !node.get("ability").isNull();
        boolean hasCombo = node.has("combo") && !node.get("combo").isNull();
        if (hasAbility == hasCombo) {
            return new ParsedRule(null, "rule must specify exactly one of 'ability' or 'combo'");
        }

        List<String> abilities = new ArrayList<>();
        if (hasAbility) {
            String abilityId = textField(node, "ability");
            if (abilityId == null || abilityId.isBlank()) {
                return new ParsedRule(null, "ability must be a non-empty string");
            }
            if (!ownedActiveIds.contains(abilityId)) {
                return new ParsedRule(null, "ability '" + abilityId + "' is not in enemy's activeAbilities");
            }
            abilities.add(abilityId);
        } else {
            JsonNode comboNode = node.get("combo");
            if (!comboNode.isArray() || comboNode.size() < 2) {
                return new ParsedRule(null, "combo must be an array of at least 2 ability IDs");
            }
            for (JsonNode step : comboNode) {
                if (step == null || !step.isTextual() || step.textValue().isBlank()) {
                    return new ParsedRule(null, "combo steps must be non-empty ability IDs");
                }
                String stepId = step.textValue().trim();
                if (!ownedActiveIds.contains(stepId)) {
                    return new ParsedRule(null, "combo ability '" + stepId + "' is not in enemy's activeAbilities");
                }
                abilities.add(stepId);
            }
        }

        ParsedCondition parsedWhen = parseCondition(node.get("when"));
        if (parsedWhen.error != null) {
            return new ParsedRule(null, "when: " + parsedWhen.error);
        }

        int weight = 1;
        if (node.has("weight") && !node.get("weight").isNull()) {
            Integer w = intField(node, "weight");
            if (w == null || w < 1) {
                return new ParsedRule(null, "weight must be an integer >= 1");
            }
            weight = w;
        }

        TargetPolicy targetPolicy = TargetPolicy.RANDOM;
        if (node.has("target") && !node.get("target").isNull()) {
            targetPolicy = enumValue(node.get("target"), TargetPolicy.class);
            if (targetPolicy == null) {
                return new ParsedRule(null, "target must be RANDOM, PLAYER, LOWEST_HP, HIGHEST_HP, or SELF");
            }
        }

        boolean requireFullQiUpfront = true;
        if (node.has("requireFullQiUpfront") && !node.get("requireFullQiUpfront").isNull()) {
            if (!node.get("requireFullQiUpfront").isBoolean()) {
                return new ParsedRule(null, "requireFullQiUpfront must be a boolean");
            }
            requireFullQiUpfront = node.get("requireFullQiUpfront").booleanValue();
        }

        boolean reserveQi = false;
        if (node.has("reserveQi") && !node.get("reserveQi").isNull()) {
            if (!node.get("reserveQi").isBoolean()) {
                return new ParsedRule(null, "reserveQi must be a boolean");
            }
            reserveQi = node.get("reserveQi").booleanValue();
        }

        Integer maxConsecutive = null;
        if (node.has("maxConsecutive") && !node.get("maxConsecutive").isNull()) {
            maxConsecutive = intField(node, "maxConsecutive");
            if (maxConsecutive == null || maxConsecutive < 1) {
                return new ParsedRule(null, "maxConsecutive must be an integer >= 1");
            }
        }

        return new ParsedRule(
            new AiRule(abilities, parsedWhen.condition, weight, targetPolicy, requireFullQiUpfront, reserveQi, maxConsecutive),
            null
        );
    }

    private record ParsedTransition(AiTransition transition, String error) {}

    private static ParsedTransition parseTransition(JsonNode node, Set<String> ownedActiveIds) {
        if (node == null || !node.isObject()) {
            return new ParsedTransition(null, "transition must be a JSON object");
        }
        String toState = textField(node, "to");
        if (toState == null || toState.isBlank()) {
            return new ParsedTransition(null, "to must be a non-empty state name");
        }
        String afterAbility = null;
        if (node.has("afterAbility") && !node.get("afterAbility").isNull()) {
            afterAbility = textField(node, "afterAbility");
            if (afterAbility == null || afterAbility.isBlank()) {
                return new ParsedTransition(null, "afterAbility must be a non-empty ability ID");
            }
            if (!ownedActiveIds.contains(afterAbility)) {
                return new ParsedTransition(null, "afterAbility '" + afterAbility + "' is not in enemy's activeAbilities");
            }
        }
        TransitionTrigger trigger = afterAbility != null ? TransitionTrigger.AFTER_ACTION : TransitionTrigger.TURN_END;
        if (node.has("trigger") && !node.get("trigger").isNull()) {
            trigger = enumValue(node.get("trigger"), TransitionTrigger.class);
            if (trigger == null) {
                return new ParsedTransition(null, "trigger must be TURN_START, AFTER_ACTION, or TURN_END");
            }
        }
        ParsedCondition parsedWhen = parseCondition(node.get("when"));
        if (parsedWhen.error != null) {
            return new ParsedTransition(null, "when: " + parsedWhen.error);
        }
        return new ParsedTransition(new AiTransition(trigger, afterAbility, parsedWhen.condition, toState), null);
    }

    private record ParsedCondition(AiCondition condition, String error) {}

    private static ParsedCondition parseCondition(JsonNode node) {
        if (node == null || node.isNull()) {
            return new ParsedCondition(AiCondition.EMPTY, null);
        }
        if (!node.isObject()) {
            return new ParsedCondition(null, "condition must be a JSON object");
        }
        try {
            Double selfHpBelow = optionalDouble(node, "selfHpPercentBelow");
            Double selfHpAbove = optionalDouble(node, "selfHpPercentAbove");
            StatusCondition selfHasStatus = optionalStatusCondition(node, "selfHasStatus");
            String selfMissingStatus = optionalText(node, "selfMissingStatus");
            Boolean selfHasNegativeStatus = optionalBoolean(node, "selfHasNegativeStatus");
            Integer selfBlockBelow = optionalInt(node, "selfBlockBelow");
            Double targetHpBelow = optionalDouble(node, "targetHpPercentBelow");
            StatusCondition targetHasStatus = optionalStatusCondition(node, "targetHasStatus");
            String targetMissingStatus = optionalText(node, "targetMissingStatus");
            Boolean targetHasBlock = optionalBoolean(node, "targetHasBlock");
            Integer turnAtLeast = optionalInt(node, "turnAtLeast");
            Integer turnMultipleOf = optionalInt(node, "turnMultipleOf");
            Integer livingAlliesAtLeast = optionalInt(node, "livingAlliesAtLeast");
            Integer livingAlliesBelow = optionalInt(node, "livingAlliesBelow");
            Integer maxUsesPerTurn = optionalInt(node, "maxUsesPerTurn");
            Integer maxUsesPerCombat = optionalInt(node, "maxUsesPerCombat");
            Integer cooldownTurns = optionalInt(node, "cooldownTurns");

            return new ParsedCondition(
                new AiCondition(
                    selfHpBelow,
                    selfHpAbove,
                    selfHasStatus,
                    selfMissingStatus,
                    selfHasNegativeStatus,
                    selfBlockBelow,
                    targetHpBelow,
                    targetHasStatus,
                    targetMissingStatus,
                    targetHasBlock,
                    turnAtLeast,
                    turnMultipleOf,
                    livingAlliesAtLeast,
                    livingAlliesBelow,
                    maxUsesPerTurn,
                    maxUsesPerCombat,
                    cooldownTurns
                ),
                null
            );
        } catch (IllegalArgumentException exception) {
            return new ParsedCondition(null, exception.getMessage());
        }
    }

    private static StatusCondition optionalStatusCondition(JsonNode node, String field) {
        if (!node.has(field) || node.get(field).isNull()) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value.isTextual()) {
            return new StatusCondition(value.textValue().trim(), 1);
        }
        if (value.isObject()) {
            String id = textField(value, "id");
            int minStacks = 1;
            if (value.has("minStacks") && !value.get("minStacks").isNull()) {
                Integer parsed = intField(value, "minStacks");
                if (parsed == null) {
                    throw new IllegalArgumentException(field + ".minStacks must be an integer");
                }
                minStacks = parsed;
            }
            return new StatusCondition(id, minStacks);
        }
        throw new IllegalArgumentException(field + " must be a status ID string or {id, minStacks} object");
    }

    private static Map<Element, Integer> parseSpiritRoots(JsonNode node) {
        EnumMap<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element element : Element.values()) {
            roots.put(element, 0);
        }
        if (node == null || node.isNull()) {
            return Map.copyOf(roots);
        }
        if (!node.isObject()) {
            return null;
        }
        var fields = node.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            Element element;
            try {
                element = Element.valueOf(field.getKey().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                return null;
            }
            JsonNode val = field.getValue();
            if (val == null || !val.isIntegralNumber() || !val.canConvertToInt() || val.intValue() < 0) {
                return null;
            }
            roots.put(element, val.intValue());
        }
        return Map.copyOf(roots);
    }

    private static List<Ability> parseAbilities(
        JsonNode node,
        Map<String, Ability> abilitiesById,
        AbilityType expectedType
    ) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            return null;
        }
        List<Ability> result = new ArrayList<>(node.size());
        for (JsonNode item : node) {
            if (item == null || !item.isTextual() || item.textValue().isBlank()) {
                return null;
            }
            String abilityId = item.textValue().trim();
            Ability ability = abilitiesById.get(abilityId);
            if (ability == null || ability.type() != expectedType) {
                return null;
            }
            result.add(ability);
        }
        return List.copyOf(result);
    }

    private static <E extends Enum<E>> E enumValue(JsonNode node, Class<E> enumType) {
        if (node == null || !node.isTextual()) {
            return null;
        }
        try {
            return Enum.valueOf(enumType, node.textValue().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static Integer intField(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            return null;
        }
        return value.intValue();
    }

    private static Double doubleField(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isNumber()) {
            return null;
        }
        return value.doubleValue();
    }

    private static String textField(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            return null;
        }
        return value.textValue().trim();
    }

    private static Integer optionalInt(JsonNode node, String field) {
        if (!node.has(field) || node.get(field).isNull()) {
            return null;
        }
        Integer val = intField(node, field);
        if (val == null) {
            throw new IllegalArgumentException(field + " must be an integer");
        }
        return val;
    }

    private static Double optionalDouble(JsonNode node, String field) {
        if (!node.has(field) || node.get(field).isNull()) {
            return null;
        }
        Double val = doubleField(node, field);
        if (val == null) {
            throw new IllegalArgumentException(field + " must be a number");
        }
        return val;
    }

    private static Boolean optionalBoolean(JsonNode node, String field) {
        if (!node.has(field) || node.get(field).isNull()) {
            return null;
        }
        JsonNode val = node.get(field);
        if (!val.isBoolean()) {
            throw new IllegalArgumentException(field + " must be a boolean");
        }
        return val.booleanValue();
    }

    private static String optionalText(JsonNode node, String field) {
        if (!node.has(field) || node.get(field).isNull()) {
            return null;
        }
        String val = textField(node, field);
        if (val == null) {
            throw new IllegalArgumentException(field + " must be a string");
        }
        return val;
    }

    private ContentLoadResult.InvalidContent invalidate(Path source, String location, String id, String reason)
        throws IOException {
        warningLog.record(source.toString(), location, reason);
        return new ContentLoadResult.InvalidContent(source.toString(), location, id, reason);
    }
}

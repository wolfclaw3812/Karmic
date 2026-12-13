package karmic.data;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.BonusEffects;
import karmic.engine.EngineContracts.EffectDefinition;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.PreviousAbilityCondition;
import karmic.engine.EngineContracts.PreviousAbilityConditionType;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EffectRegistry;
import karmic.engine.NumericValues;
import karmic.engine.WarningLog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ContentLoader {
    private final WarningLog warningLog;
    private final ObjectMapper objectMapper = new ObjectMapper(
        JsonFactory.builder().enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS).build()
    );

    public ContentLoader(WarningLog warningLog) {
        this.warningLog = warningLog;
    }

    public ContentLoadResult<Talent> loadTalents(
        Path source,
        EffectRegistry<? extends EffectDefinition> runStartEffects
    )
        throws IOException {
        JsonNode entries = readEntries(source, "talents");
        List<Talent> valid = new ArrayList<>();
        List<ContentLoadResult.InvalidContent> invalid = new ArrayList<>();
        Set<String> validIds = new HashSet<>();
        if (entries == null) {
            invalid.add(new ContentLoadResult.InvalidContent(
                source.toString(), "talents", null, "content file is invalid"
            ));
            return new ContentLoadResult<>(valid, invalid);
        }

        for (int index = 0; index < entries.size(); index++) {
            String location = "talents[" + index + "]";
            JsonNode entry = entries.get(index);
            String id = textualField(entry, "id");
            String name = textualField(entry, "name");
            List<String> effects = effectIds(entry, "effects");
            String issue = commonDefinitionIssue(id, name, effects);
            if (issue == null) {
                issue = unknownEffect(effects, runStartEffects.ids());
            }
            if (issue == null && !validIds.add(id)) {
                issue = "duplicate Talent ID among valid entries";
            }
            if (issue != null) {
                invalid.add(invalidate(source, location, id, issue));
                continue;
            }
            valid.add(new Talent(id, name, effects));
        }
        return new ContentLoadResult<>(valid, invalid);
    }

    public ContentLoadResult<Ability> loadAbilities(
        Path source,
        EffectRegistry<? extends EffectDefinition> abilityEffects
    )
        throws IOException {
        JsonNode entries = readEntries(source, "abilities");
        List<Ability> valid = new ArrayList<>();
        List<ContentLoadResult.InvalidContent> invalid = new ArrayList<>();
        Set<String> validIds = new HashSet<>();
        if (entries == null) {
            invalid.add(new ContentLoadResult.InvalidContent(
                source.toString(), "abilities", null, "content file is invalid"
            ));
            return new ContentLoadResult<>(valid, invalid);
        }

        for (int index = 0; index < entries.size(); index++) {
            String location = "abilities[" + index + "]";
            JsonNode entry = entries.get(index);
            String id = textualField(entry, "id");
            String name = textualField(entry, "name");
            List<EffectInvocation> effects = parseAbilityEffects(source, location, entry);
            List<String> effectIdList = effects == null
                ? null
                : effects.stream().map(EffectInvocation::effectId).toList();
            String issue = commonDefinitionIssue(id, name, effectIdList);
            AbilityType type = null;
            if (issue == null) {
                type = enumValue(entry, "type", AbilityType.class);
                if (type == null) {
                    issue = "type must be ACTIVE or PASSIVE";
                }
            }
            List<QiCostTerm> cost = null;
            if (issue == null) {
                cost = parseCost(source, location, entry.get("cost"));
                if (cost == null) {
                    issue = "cost must be an array of valid QiCostTerm entries";
                }
            }
            Set<TargetingRule> targetingRules = null;
            if (issue == null) {
                targetingRules = targetingRules(entry.get("targetingRules"));
                if (targetingRules == null) {
                    issue = "targetingRules must be an array of valid targeting rules";
                }
            }
            String icon = null;
            if (issue == null && entry != null && entry.isObject() && entry.has("icon") && !entry.get("icon").isNull()) {
                icon = textualField(entry, "icon");
                if (icon == null || icon.isBlank()) {
                    issue = "icon must be a non-empty string when provided";
                }
            }
            if (issue == null && type == AbilityType.PASSIVE && !cost.isEmpty()) {
                issue = "PASSIVE Abilities must have an empty cost";
            }
            if (issue == null) {
                issue = unknownEffect(effectIdList, abilityEffects.ids());
            }
            BonusEffects bonusEffects = null;
            if (issue == null && entry.has("bonusEffects")) {
                JsonNode bonus = entry.get("bonusEffects");
                String previousId = textualField(bonus, "previousAbilityId");
                List<PreviousAbilityCondition> conditions = parsePreviousAbilityConditions(bonus);
                List<EffectInvocation> bonusInvocations = parseAbilityEffects(source, location + ".bonusEffects", bonus);
                if (type != AbilityType.ACTIVE) {
                    issue = "bonusEffects are only allowed on ACTIVE Abilities";
                } else if (bonus == null || !bonus.isObject()
                    || (bonus.has("previousAbilityId") && (previousId == null || previousId.isBlank()))
                    || conditions == null || (previousId == null && conditions.isEmpty())
                    || bonusInvocations == null || bonusInvocations.isEmpty()) {
                    issue = "bonusEffects must contain valid previous ability conditions and one or more valid effects";
                } else {
                    issue = unknownEffect(
                        bonusInvocations.stream().map(EffectInvocation::effectId).toList(), abilityEffects.ids()
                    );
                    if (issue == null) {
                        bonusEffects = new BonusEffects(previousId, conditions, bonusInvocations);
                    }
                }
            }
            if (issue == null && !validIds.add(id)) {
                issue = "duplicate Ability ID among valid entries";
            }
            if (issue != null) {
                invalid.add(invalidate(source, location, id, issue));
                continue;
            }
            valid.add(new Ability(id, name, type, cost, targetingRules, effects, icon, bonusEffects));
        }
        return new ContentLoadResult<>(valid, invalid);
    }

    private static List<PreviousAbilityCondition> parsePreviousAbilityConditions(JsonNode bonus) {
        if (bonus == null || !bonus.isObject() || !bonus.has("conditions")) {
            return List.of();
        }
        JsonNode conditions = bonus.get("conditions");
        if (!conditions.isArray() || conditions.isEmpty()) {
            return null;
        }
        List<PreviousAbilityCondition> result = new ArrayList<>();
        for (JsonNode condition : conditions) {
            PreviousAbilityConditionType type = enumValue(condition, "type", PreviousAbilityConditionType.class);
            String value = textualField(condition, "value");
            if (type == null || value == null || value.isBlank()) {
                return null;
            }
            result.add(new PreviousAbilityCondition(type, value));
        }
        return List.copyOf(result);
    }

    private JsonNode readEntries(Path source, String property) throws IOException {
        final JsonNode root;
        try (var reader = Files.newBufferedReader(source)) {
            root = objectMapper.readTree(reader);
        } catch (IOException exception) {
            warningLog.record(source.toString(), null, "invalid non-critical JSON content: " + exception.getMessage());
            return null;
        }
        if (root == null || !root.isObject() || !root.path(property).isArray()) {
            warningLog.record(source.toString(), property, "expected an array in the root JSON object");
            return null;
        }
        return root.get(property);
    }

    private static String textualField(JsonNode entry, String name) {
        if (entry == null || !entry.isObject()) {
            return null;
        }
        JsonNode value = entry.get(name);
        return value != null && value.isTextual() ? value.textValue().trim() : null;
    }

    private List<EffectInvocation> parseAbilityEffects(
        Path source,
        String location,
        JsonNode entry
    ) throws IOException {
        if (entry == null || !entry.isObject() || !entry.path("effects").isArray()) {
            return null;
        }
        JsonNode array = entry.path("effects");
        List<EffectInvocation> invocations = new ArrayList<>(array.size());
        for (int index = 0; index < array.size(); index++) {
            JsonNode item = array.get(index);
            if (item == null) {
                return null;
            }
            if (item.isTextual()) {
                String id = item.textValue().trim();
                if (id.isBlank()) {
                    return null;
                }
                invocations.add(EffectInvocation.of(id));
            } else if (item.isObject()) {
                String id = textualField(item, "id");
                if (id == null || id.isBlank()) {
                    return null;
                }
                Map<String, Object> params = new LinkedHashMap<>();
                var fields = item.fields();
                while (fields.hasNext()) {
                    var field = fields.next();
                    String key = field.getKey();
                    if ("id".equals(key)) {
                        continue;
                    }
                    JsonNode val = field.getValue();
                    if (val.isNumber()) {
                        double numeric = val.doubleValue();
                        boolean nonFinite = !Double.isFinite(numeric);
                        numeric = NumericValues.finiteOrMaximum(
                            numeric,
                            Integer.MAX_VALUE,
                            warningLog,
                            source.toString(),
                            location + ".effects[" + index + "]." + key
                        );
                        if (nonFinite) {
                            params.put(key, Integer.MAX_VALUE);
                        } else if (val.isIntegralNumber() && numeric >= Integer.MIN_VALUE && numeric <= Integer.MAX_VALUE) {
                            params.put(key, (int) numeric);
                        } else {
                            params.put(key, numeric);
                        }
                    } else if (val.isTextual()) {
                        params.put(key, val.textValue());
                    } else if (val.isBoolean()) {
                        params.put(key, val.booleanValue());
                    } else if (!val.isNull()) {
                        return null;
                    }
                }
                invocations.add(EffectInvocation.of(id, params));
            } else {
                return null;
            }
        }
        return invocations;
    }

    private static List<String> effectIds(JsonNode entry, String name) {
        if (entry == null || !entry.isObject() || !entry.path(name).isArray()) {
            return null;
        }
        List<String> effects = new ArrayList<>();
        for (JsonNode value : entry.path(name)) {
            if (!value.isTextual() || value.textValue().isBlank()) {
                return null;
            }
            effects.add(value.textValue());
        }
        return effects;
    }

    private static String commonDefinitionIssue(String id, String name, List<String> effects) {
        if (id == null || id.isBlank()) {
            return "id must be a non-empty string";
        }
        if (name == null || name.isBlank()) {
            return "name must be a non-empty string";
        }
        if (effects == null || effects.isEmpty()) {
            return "effects must contain one or more effect IDs";
        }
        return null;
    }

    private static String unknownEffect(List<String> effectIds, Set<String> registeredEffectIds) {
        for (String effectId : effectIds) {
            if (!registeredEffectIds.contains(effectId)) {
                return "unknown effect ID: " + effectId;
            }
        }
        return null;
    }

    private List<QiCostTerm> parseCost(Path source, String location, JsonNode value) throws IOException {
        if (value == null || !value.isArray()) {
            return null;
        }
        List<QiCostTerm> terms = new ArrayList<>(value.size());
        for (int index = 0; index < value.size(); index++) {
            String termLocation = location + ".cost[" + index + "]";
            JsonNode termNode = value.get(index);
            if (termNode == null || !termNode.isObject()) {
                return null;
            }
            String kind = textualField(termNode, "kind");
            Integer amount = parsePositiveAmount(source, termLocation + ".amount", termNode.get("amount"));
            if (kind == null || amount == null) {
                return null;
            }
            switch (kind) {
                case "ELEMENT" -> {
                    Element element = parseElement(termNode.get("element"));
                    if (element == null) {
                        return null;
                    }
                    terms.add(QiCostTerm.element(element, amount));
                }
                case "SINGLE_ELEMENT" -> {
                    Set<Element> excluded = parseExcludeElements(termNode.get("excludeElements"));
                    if (excluded == null) {
                        return null;
                    }
                    terms.add(QiCostTerm.singleElement(amount, excluded));
                }
                case "ANY" -> terms.add(QiCostTerm.any(amount));
                default -> {
                    return null;
                }
            }
        }
        return List.copyOf(terms);
    }

    private Integer parsePositiveAmount(Path source, String location, JsonNode value) throws IOException {
        if (value == null || !value.isNumber()) {
            return null;
        }
        double numericValue = value.doubleValue();
        boolean nonFinite = !Double.isFinite(numericValue);
        numericValue = NumericValues.finiteOrMaximum(
            numericValue, Integer.MAX_VALUE, warningLog, source.toString(), location
        );
        if (nonFinite) {
            return Integer.MAX_VALUE;
        }
        if (!value.isIntegralNumber() || numericValue < 1 || numericValue > Integer.MAX_VALUE) {
            return null;
        }
        return (int) numericValue;
    }

    private static Element parseElement(JsonNode node) {
        if (node == null || !node.isTextual()) {
            return null;
        }
        try {
            return Element.valueOf(node.textValue().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static Set<Element> parseExcludeElements(JsonNode node) {
        if (node == null || node.isNull()) {
            return Set.of();
        }
        if (!node.isArray()) {
            return null;
        }
        EnumSet<Element> excluded = EnumSet.noneOf(Element.class);
        for (JsonNode item : node) {
            Element element = parseElement(item);
            if (element == null) {
                return null;
            }
            excluded.add(element);
        }
        return Set.copyOf(excluded);
    }

    private static <E extends Enum<E>> E enumValue(JsonNode entry, String key, Class<E> enumType) {
        String value = textualField(entry, key);
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(enumType, value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static Set<TargetingRule> targetingRules(JsonNode value) {
        if (value == null || value.isNull()) {
            return Set.of(TargetingRule.SELF);
        }
        if (!value.isArray()) {
            return null;
        }
        if (value.isEmpty()) {
            return Set.of(TargetingRule.SELF);
        }
        Set<TargetingRule> result = new HashSet<>();
        for (JsonNode item : value) {
            if (!item.isTextual()) {
                return null;
            }
            try {
                result.add(TargetingRule.valueOf(item.textValue()));
            } catch (IllegalArgumentException exception) {
                return null;
            }
        }
        return result;
    }

    private ContentLoadResult.InvalidContent invalidate(
        Path source,
        String location,
        String id,
        String issue
    ) throws IOException {
        warningLog.record(source.toString(), location, issue);
        return new ContentLoadResult.InvalidContent(source.toString(), location, id, issue);
    }
}

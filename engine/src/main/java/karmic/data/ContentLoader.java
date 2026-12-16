package karmic.data;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.combat.CombatEvents;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.BonusCondition;
import karmic.engine.EngineContracts.BonusConditionGroup;
import karmic.engine.EngineContracts.ConditionCombinator;
import karmic.engine.EngineContracts.EffectDefinition;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.EffectTargeting;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.HybridChildEffect;
import karmic.engine.EngineContracts.HybridChildTargeting;
import karmic.engine.EngineContracts.HybridLingeringDefinition;
import karmic.engine.EngineContracts.HybridScalingMode;
import karmic.engine.EngineContracts.HybridStackLossKind;
import karmic.engine.EngineContracts.HybridStackLossRule;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.PreviousAbilityCondition;
import karmic.engine.EngineContracts.PreviousAbilityConditionType;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts;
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
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

public final class ContentLoader {
    private final WarningLog warningLog;
    private final ObjectMapper objectMapper = new ObjectMapper(
        JsonFactory.builder().enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS).build()
    );
    private final Map<String, Function<JsonNode, BonusCondition>> bonusConditionParsers = new LinkedHashMap<>();

    public ContentLoader(WarningLog warningLog) {
        this.warningLog = warningLog;
        registerDefaultBonusConditionParsers();
    }

    private void registerDefaultBonusConditionParsers() {
        for (PreviousAbilityConditionType condType : PreviousAbilityConditionType.values()) {
            bonusConditionParsers.put(condType.name(), node -> {
                String value = textualField(node, "value");
                if (value == null || value.isBlank()) {
                    return null;
                }
                return new PreviousAbilityCondition(condType, value);
            });
        }
    }

    public void registerBonusConditionParser(String type, Function<JsonNode, BonusCondition> parser) {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("condition type must not be blank");
        }
        Objects.requireNonNull(parser, "parser must not be null");
        bonusConditionParsers.put(type.trim(), parser);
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
            Integer realm = null;
            if (issue == null && entry != null && entry.isObject() && entry.has("realm") && !entry.get("realm").isNull()) {
                JsonNode realmNode = entry.get("realm");
                if (!realmNode.isIntegralNumber() || !realmNode.canConvertToInt()) {
                    issue = "realm must be an integer when provided";
                } else {
                    realm = realmNode.intValue();
                }
            }
            if (issue == null && type == AbilityType.PASSIVE && !cost.isEmpty()) {
                issue = "PASSIVE Abilities must have an empty cost";
            }
            if (issue == null && entry != null && entry.has("bonusEffects")) {
                issue = "top-level bonusEffects is no longer supported; use per-effect bonusConditions";
            }
            if (issue == null && type == AbilityType.PASSIVE
                && effects.stream().anyMatch(EffectInvocation::hasBonusConditions)) {
                issue = "PASSIVE Abilities cannot have top-level bonusConditions";
            }
            if (issue == null) {
                issue = unknownAbilityEffects(effects, abilityEffects.ids());
            }
            if (issue == null && !validIds.add(id)) {
                issue = "duplicate Ability ID among valid entries";
            }
            if (issue != null) {
                invalid.add(invalidate(source, location, id, issue));
                continue;
            }
            valid.add(new Ability(id, name, type, cost, targetingRules, effects, icon, realm));
        }
        return new ContentLoadResult<>(valid, invalid);
    }

    private static String unknownAbilityEffects(
        List<EffectInvocation> invocations,
        Set<String> registeredEffectIds
    ) {
        for (EffectInvocation invocation : invocations) {
            if (EngineContracts.HYBRID_LINGERING_EFFECT_ID.equals(invocation.effectId())) {
                HybridLingeringDefinition hybrid = invocation.hybridLingering();
                if (hybrid != null) {
                    for (HybridChildEffect child : hybrid.effects()) {
                        if (!registeredEffectIds.contains(child.effectId())) {
                            return "unknown effect ID: " + child.effectId();
                        }
                    }
                }
            } else if (!registeredEffectIds.contains(invocation.effectId())) {
                return "unknown effect ID: " + invocation.effectId();
            }
        }
        return null;
    }

    private BonusConditionGroup parseBonusConditions(JsonNode parent) {
        if (parent == null || !parent.isObject() || !parent.has("bonusConditions")
            || parent.get("bonusConditions").isNull()) {
            return BonusConditionGroup.empty();
        }
        JsonNode groupNode = parent.get("bonusConditions");
        if (!groupNode.isObject()) {
            return null;
        }
        ConditionCombinator combinator = ConditionCombinator.OR;
        if (groupNode.has("combinator") && !groupNode.get("combinator").isNull()) {
            combinator = enumValue(groupNode, "combinator", ConditionCombinator.class);
            if (combinator == null || !groupNode.get("combinator").textValue().equals(combinator.name())) {
                return null;
            }
        }
        JsonNode conditionsNode = groupNode.get("conditions");
        if (conditionsNode == null || !conditionsNode.isArray()) {
            return null;
        }
        if (conditionsNode.isEmpty()) {
            return BonusConditionGroup.empty();
        }
        List<BonusCondition> conditions = new ArrayList<>(conditionsNode.size());
        for (JsonNode condNode : conditionsNode) {
            if (condNode == null || !condNode.isObject()) {
                return null;
            }
            String type = textualField(condNode, "type");
            if (type == null || type.isBlank()) {
                return null;
            }
            Function<JsonNode, BonusCondition> parser = bonusConditionParsers.get(type);
            if (parser == null) {
                return null;
            }
            BonusCondition parsed = parser.apply(condNode);
            if (parsed == null) {
                return null;
            }
            conditions.add(parsed);
        }
        return new BonusConditionGroup(combinator, conditions);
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
                EffectTargeting targeting = null;
                if (item.has("targeting")) {
                    targeting = enumValue(item, "targeting", EffectTargeting.class);
                    if (targeting == null || !item.get("targeting").textValue().equals(targeting.name())) {
                        warningLog.record(source.toString(), location + ".effects[" + index + "].targeting",
                            "effect targeting must be SELF, ALL_ENEMIES, or ALL_ALLIES");
                        return null;
                    }
                }
                BonusConditionGroup bonusConditions = parseBonusConditions(item);
                if (bonusConditions == null) {
                    warningLog.record(source.toString(), location + ".effects[" + index + "].bonusConditions",
                        "invalid bonusConditions");
                    return null;
                }
                if (EngineContracts.HYBRID_LINGERING_EFFECT_ID.equals(id)) {
                    HybridLingeringDefinition hybrid = parseHybridLingering(
                        source, location + ".effects[" + index + "]", item
                    );
                    if (hybrid == null) {
                        return null;
                    }
                    invocations.add(EffectInvocation.hybrid(hybrid, targeting, bonusConditions));
                    continue;
                }
                Map<String, Object> params = parseScalarParams(
                    source, location + ".effects[" + index + "]", item, Set.of("id", "targeting", "bonusConditions")
                );
                if (params == null) {
                    return null;
                }
                invocations.add(new EffectInvocation(id, params, targeting, bonusConditions));
            } else {
                return null;
            }
        }
        return invocations;
    }

    private HybridLingeringDefinition parseHybridLingering(
        Path source,
        String location,
        JsonNode item
    ) throws IOException {
        String trigger = textualField(item, "trigger");
        if (trigger == null || !CombatEvents.ALL_LIFECYCLE_EVENT_SET.contains(trigger)) {
            warningLog.record(source.toString(), location + ".trigger", "invalid hybrid lingering trigger");
            return null;
        }
        int stacks = 1;
        if (item.has("stacks") && !item.get("stacks").isNull()) {
            Integer parsedStacks = parsePositiveAmount(source, location + ".stacks", item.get("stacks"));
            if (parsedStacks == null) {
                return null;
            }
            stacks = parsedStacks;
        }
        HybridScalingMode scaling = HybridScalingMode.FIXED;
        if (item.has("scaling") && !item.get("scaling").isNull()) {
            scaling = enumValue(item, "scaling", HybridScalingMode.class);
            if (scaling == null || !item.get("scaling").textValue().equals(scaling.name())) {
                warningLog.record(source.toString(), location + ".scaling", "scaling must be FIXED or PER_STACK");
                return null;
            }
        }
        HybridStackLossRule stackLoss = parseHybridStackLoss(source, location + ".stackLoss", item.get("stackLoss"));
        if (stackLoss == null) {
            return null;
        }
        JsonNode childrenNode = item.get("effects");
        if (childrenNode == null || !childrenNode.isArray() || childrenNode.isEmpty()) {
            warningLog.record(source.toString(), location + ".effects", "hybrid lingering requires non-empty effects");
            return null;
        }
        List<HybridChildEffect> children = new ArrayList<>(childrenNode.size());
        for (int i = 0; i < childrenNode.size(); i++) {
            HybridChildEffect child = parseHybridChildEffect(source, location + ".effects[" + i + "]", childrenNode.get(i));
            if (child == null) {
                return null;
            }
            children.add(child);
        }
        return new HybridLingeringDefinition(trigger, stacks, scaling, stackLoss, children);
    }

    private HybridStackLossRule parseHybridStackLoss(
        Path source,
        String location,
        JsonNode node
    ) throws IOException {
        if (node == null || node.isNull()) {
            return HybridStackLossRule.none();
        }
        if (!node.isObject()) {
            warningLog.record(source.toString(), location, "stackLoss must be an object");
            return null;
        }
        HybridStackLossKind kind = enumValue(node, "kind", HybridStackLossKind.class);
        if (kind == null || !node.get("kind").textValue().equals(kind.name())) {
            warningLog.record(source.toString(), location + ".kind", "invalid stackLoss kind");
            return null;
        }
        if (kind == HybridStackLossKind.NONE) {
            if (node.has("amount") && !node.get("amount").isNull()
                || node.has("removeAll") && node.get("removeAll").asBoolean(false)
                || node.has("event") && !node.get("event").isNull()) {
                warningLog.record(source.toString(), location, "NONE stackLoss must not set amount, removeAll, or event");
                return null;
            }
            return HybridStackLossRule.none();
        }
        boolean removeAll = node.has("removeAll") && node.get("removeAll").isBoolean()
            && node.get("removeAll").booleanValue();
        if (node.has("removeAll") && !node.get("removeAll").isBoolean() && !node.get("removeAll").isNull()) {
            return null;
        }
        Integer amount = null;
        if (!removeAll) {
            if (node.has("amount") && !node.get("amount").isNull()) {
                amount = parsePositiveAmount(source, location + ".amount", node.get("amount"));
                if (amount == null) {
                    return null;
                }
            } else {
                amount = 1;
            }
        } else if (node.has("amount") && !node.get("amount").isNull()) {
            warningLog.record(source.toString(), location, "stackLoss cannot specify both removeAll and amount");
            return null;
        }
        String event = null;
        if (kind == HybridStackLossKind.ON_EVENT) {
            event = textualField(node, "event");
            if (event == null || !CombatEvents.ALL_LIFECYCLE_EVENT_SET.contains(event)) {
                warningLog.record(source.toString(), location + ".event", "ON_EVENT stackLoss requires a valid event");
                return null;
            }
        } else if (node.has("event") && !node.get("event").isNull()) {
            warningLog.record(source.toString(), location + ".event", "only ON_EVENT stackLoss may specify event");
            return null;
        }
        return new HybridStackLossRule(kind, amount, removeAll, event);
    }

    private HybridChildEffect parseHybridChildEffect(
        Path source,
        String location,
        JsonNode item
    ) throws IOException {
        if (item == null) {
            return null;
        }
        if (item.isTextual()) {
            String id = item.textValue().trim();
            if (id.isBlank() || EngineContracts.HYBRID_LINGERING_EFFECT_ID.equals(id)) {
                return null;
            }
            return new HybridChildEffect(id, Map.of(), HybridChildTargeting.SELF, null);
        }
        if (!item.isObject()) {
            return null;
        }
        String id = textualField(item, "id");
        if (id == null || id.isBlank() || EngineContracts.HYBRID_LINGERING_EFFECT_ID.equals(id)) {
            return null;
        }
        HybridChildTargeting targeting = HybridChildTargeting.SELF;
        if (item.has("targeting") && !item.get("targeting").isNull()) {
            targeting = enumValue(item, "targeting", HybridChildTargeting.class);
            if (targeting == null || !item.get("targeting").textValue().equals(targeting.name())) {
                warningLog.record(source.toString(), location + ".targeting", "invalid hybrid child targeting");
                return null;
            }
        }
        BonusConditionGroup bonusConditions = parseBonusConditions(item);
        if (bonusConditions == null) {
            warningLog.record(source.toString(), location + ".bonusConditions", "invalid child bonusConditions");
            return null;
        }
        Map<String, Object> params = parseScalarParams(
            source, location, item, Set.of("id", "targeting", "bonusConditions")
        );
        if (params == null) {
            return null;
        }
        return new HybridChildEffect(id, params, targeting, bonusConditions);
    }

    private Map<String, Object> parseScalarParams(
        Path source,
        String location,
        JsonNode item,
        Set<String> reservedKeys
    ) throws IOException {
        Map<String, Object> params = new LinkedHashMap<>();
        var fields = item.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            String key = field.getKey();
            if (reservedKeys.contains(key)) {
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
                    location + "." + key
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
        return params;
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

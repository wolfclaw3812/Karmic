package karmic.data;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.EffectDefinition;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EffectRegistry;
import karmic.engine.NumericValues;
import karmic.engine.WarningLog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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
            List<String> effects = effectIds(entry, "effects");
            String issue = commonDefinitionIssue(id, name, effects);
            AbilityType type = null;
            if (issue == null) {
                type = enumValue(entry, "type", AbilityType.class);
                if (type == null) {
                    issue = "type must be ACTIVE or PASSIVE";
                }
            }
            Integer cost = null;
            if (issue == null) {
                cost = parseCost(source, location, entry.get("cost"));
                if (cost == null) {
                    issue = "cost must be a non-negative integer";
                }
            }
            Set<TargetingRule> targetingRules = null;
            if (issue == null) {
                targetingRules = targetingRules(entry.get("targetingRules"));
                if (targetingRules == null || targetingRules.isEmpty()) {
                    issue = "targetingRules must contain one or more valid targeting rules";
                }
            }
            if (issue == null && type == AbilityType.PASSIVE && cost != 0) {
                issue = "PASSIVE Abilities must have a cost of zero";
            }
            if (issue == null) {
                issue = unknownEffect(effects, abilityEffects.ids());
            }
            if (issue == null && !validIds.add(id)) {
                issue = "duplicate Ability ID among valid entries";
            }
            if (issue != null) {
                invalid.add(invalidate(source, location, id, issue));
                continue;
            }
            valid.add(new Ability(id, name, type, cost, targetingRules, effects));
        }
        return new ContentLoadResult<>(valid, invalid);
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

    private Integer parseCost(Path source, String location, JsonNode value) throws IOException {
        if (value == null || !value.isNumber()) {
            return null;
        }
        double numericValue = value.doubleValue();
        boolean nonFinite = !Double.isFinite(numericValue);
        numericValue = NumericValues.finiteOrMaximum(
            numericValue, Integer.MAX_VALUE, warningLog, source.toString(), location + ".cost"
        );
        if (nonFinite) {
            return Integer.MAX_VALUE;
        }
        if (!value.isIntegralNumber() || numericValue < 0 || numericValue > Integer.MAX_VALUE) {
            return null;
        }
        return (int) numericValue;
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
        if (value == null || !value.isArray()) {
            return null;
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

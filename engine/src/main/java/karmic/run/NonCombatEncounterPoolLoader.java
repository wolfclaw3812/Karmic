package karmic.run;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.combat.EnemyEncounterModels.DialogueLine;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterPoolLoader;
import karmic.data.ContentLoadResult;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.run.NonCombatEncounterModels.EncounterDecision;
import karmic.run.NonCombatEncounterModels.EncounterEffect;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Loads per-Floor non-combat encounter pool JSON files (supporting weight = 0, single-decision
 * options with effects including {@code start_enemy_encounter}, and optional dialogue hooks)
 * and performs weighted selection using GameRandom.
 */
public final class NonCombatEncounterPoolLoader {
    private final WarningLog warningLog;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public NonCombatEncounterPoolLoader(WarningLog warningLog) {
        this.warningLog = Objects.requireNonNull(warningLog, "warningLog must not be null");
    }

    public ContentLoadResult<NonCombatEncounterDefinition> loadPool(Path source) throws IOException {
        Objects.requireNonNull(source, "source must not be null");
        JsonNode root;
        try (var reader = Files.newBufferedReader(source)) {
            root = objectMapper.readTree(reader);
        } catch (IOException exception) {
            warningLog.record(source.toString(), null, "invalid non-combat encounter pool JSON: " + exception.getMessage());
            return new ContentLoadResult<>(
                List.of(),
                List.of(new ContentLoadResult.InvalidContent(source.toString(), "entries", null, "invalid JSON"))
            );
        }

        if (root == null || !root.isObject() || !root.path("entries").isArray()) {
            warningLog.record(source.toString(), "entries", "expected 'entries' array in non-combat encounter pool");
            return new ContentLoadResult<>(
                List.of(),
                List.of(new ContentLoadResult.InvalidContent(source.toString(), "entries", null, "missing entries array"))
            );
        }

        JsonNode entries = root.get("entries");
        List<NonCombatEncounterDefinition> valid = new ArrayList<>();
        List<ContentLoadResult.InvalidContent> invalid = new ArrayList<>();
        Set<Integer> seenIds = new HashSet<>();

        for (int index = 0; index < entries.size(); index++) {
            String location = "entries[" + index + "]";
            JsonNode entry = entries.get(index);
            if (entry == null || !entry.isObject()) {
                invalid.add(invalidate(source, location, null, "entry must be a JSON object"));
                continue;
            }
            Integer id = intField(entry, "id");
            String name = textField(entry, "name");
            Integer weight = intField(entry, "weight");
            if (id == null || id < 1) {
                invalid.add(invalidate(source, location, null, "id must be a positive integer"));
                continue;
            }
            if (name == null || name.isBlank()) {
                invalid.add(invalidate(source, location, String.valueOf(id), "name must be a non-empty string"));
                continue;
            }
            if (weight == null || weight < 0) {
                invalid.add(invalidate(source, location, String.valueOf(id), "weight must be a non-negative integer"));
                continue;
            }
            List<DialogueLine> preDialogue = parseDialogue(entry.get("preDialogue"));
            if (preDialogue == null) {
                invalid.add(invalidate(source, location, String.valueOf(id), "preDialogue contains invalid entries"));
                continue;
            }
            EncounterDecision decision = parseDecision(entry.get("decision"));
            if (decision == null) {
                invalid.add(invalidate(source, location, String.valueOf(id), "decision must contain a non-empty prompt and valid options"));
                continue;
            }
            List<DialogueLine> postDialogue = parseDialogue(entry.get("postDialogue"));
            if (postDialogue == null) {
                invalid.add(invalidate(source, location, String.valueOf(id), "postDialogue contains invalid entries"));
                continue;
            }
            if (!seenIds.add(id)) {
                invalid.add(invalidate(source, location, String.valueOf(id), "duplicate encounter ID among valid entries"));
                continue;
            }
            valid.add(new NonCombatEncounterDefinition(id, name, weight, preDialogue, decision, postDialogue));
        }

        return new ContentLoadResult<>(valid, invalid);
    }

    /**
     * Loads {@code encounters_floor1.json} through {@code encounters_floor<totalFloors>.json}
     * from the given pools directory.
     */
    public Map<Integer, ContentLoadResult<NonCombatEncounterDefinition>> loadFloorPools(
        Path poolsDirectory,
        int totalFloors
    ) throws IOException {
        Objects.requireNonNull(poolsDirectory, "poolsDirectory must not be null");
        if (totalFloors < 1) {
            throw new IllegalArgumentException("totalFloors must be at least 1");
        }
        Map<Integer, ContentLoadResult<NonCombatEncounterDefinition>> pools = new LinkedHashMap<>();
        for (int floor = 1; floor <= totalFloors; floor++) {
            Path file = poolsDirectory.resolve("encounters_floor" + floor + ".json");
            pools.put(floor, loadPool(file));
        }
        return Collections.unmodifiableMap(pools);
    }

    public static Optional<NonCombatEncounterDefinition> findById(
        List<NonCombatEncounterDefinition> pool,
        int encounterId
    ) {
        Objects.requireNonNull(pool, "pool must not be null");
        for (NonCombatEncounterDefinition entry : pool) {
            if (entry.id() == encounterId) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves the enemy encounter triggered by an encounter option against the given enemy encounter pool
     * (including weight == 0 entries). Returns empty if the option does not trigger an enemy encounter.
     *
     * @throws IllegalStateException if the option references an enemyEncounterID not present in enemyPool
     */
    public static Optional<EnemyEncounterDefinition> resolveTriggeredEnemyEncounter(
        EncounterOption option,
        List<EnemyEncounterDefinition> enemyPool
    ) {
        Objects.requireNonNull(option, "option must not be null");
        Objects.requireNonNull(enemyPool, "enemyPool must not be null");
        Optional<Integer> triggeredId = option.triggeredEnemyEncounterId();
        if (triggeredId.isEmpty()) {
            return Optional.empty();
        }
        int id = triggeredId.get();
        return Optional.of(
            EnemyEncounterPoolLoader.findById(enemyPool, id)
                .orElseThrow(() -> new IllegalStateException(
                    "Option " + option.id() + " references unknown enemyEncounterID: " + id
                ))
        );
    }

    /**
     * Returns all distinct encounters in {@code pool} that can occur: positive weight and not
     * present in {@code excludedEncounterIds}.
     */
    public static List<NonCombatEncounterDefinition> eligibleEncounters(
        List<NonCombatEncounterDefinition> pool,
        Set<Integer> excludedEncounterIds
    ) {
        Objects.requireNonNull(pool, "pool must not be null");
        Objects.requireNonNull(excludedEncounterIds, "excludedEncounterIds must not be null");
        List<NonCombatEncounterDefinition> eligible = new ArrayList<>();
        Set<Integer> seenIds = new HashSet<>();
        for (NonCombatEncounterDefinition entry : pool) {
            Objects.requireNonNull(entry, "pool entry must not be null");
            if (entry.weight() <= 0 || excludedEncounterIds.contains(entry.id())) {
                continue;
            }
            if (seenIds.add(entry.id())) {
                eligible.add(entry);
            }
        }
        return List.copyOf(eligible);
    }

    /**
     * Counts distinct possible events (entries with {@code weight > 0}) in {@code pool}.
     */
    public static int countPossibleEncounters(List<NonCombatEncounterDefinition> pool) {
        return countPossibleEncounters(pool, Set.of());
    }

    /**
     * Counts distinct possible events (entries with {@code weight > 0} and not in
     * {@code excludedEncounterIds}) in {@code pool}.
     */
    public static int countPossibleEncounters(
        List<NonCombatEncounterDefinition> pool,
        Set<Integer> excludedEncounterIds
    ) {
        return eligibleEncounters(pool, excludedEncounterIds).size();
    }

    /**
     * Selects one encounter from the pool using weighted random selection.
     * Entries with weight == 0 are never selected. Returns empty if no entries have positive weight.
     */
    public static Optional<NonCombatEncounterDefinition> selectWeighted(
        List<NonCombatEncounterDefinition> pool,
        GameRandom random
    ) {
        return selectWeighted(pool, Set.of(), random);
    }

    /**
     * Selects one encounter from the pool using weighted random selection, excluding any IDs in
     * {@code excludedEncounterIds}. Entries with weight == 0 are never selected.
     */
    public static Optional<NonCombatEncounterDefinition> selectWeighted(
        List<NonCombatEncounterDefinition> pool,
        Set<Integer> excludedEncounterIds,
        GameRandom random
    ) {
        Objects.requireNonNull(random, "random must not be null");
        List<NonCombatEncounterDefinition> eligible = eligibleEncounters(pool, excludedEncounterIds);

        long totalWeight = 0;
        for (NonCombatEncounterDefinition entry : eligible) {
            totalWeight += entry.weight();
        }
        if (totalWeight <= 0) {
            return Optional.empty();
        }
        long roll = random.nextLong(totalWeight);
        long cumulative = 0;
        for (NonCombatEncounterDefinition entry : eligible) {
            cumulative += entry.weight();
            if (roll < cumulative) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    /**
     * Selects {@code count} distinct encounters without replacement using weighted random selection,
     * excluding {@code excludedEncounterIds} and {@code weight == 0} entries.
     */
    public static List<NonCombatEncounterDefinition> selectDistinctWeighted(
        List<NonCombatEncounterDefinition> pool,
        Set<Integer> excludedEncounterIds,
        int count,
        GameRandom random
    ) {
        Objects.requireNonNull(pool, "pool must not be null");
        Objects.requireNonNull(excludedEncounterIds, "excludedEncounterIds must not be null");
        Objects.requireNonNull(random, "random must not be null");
        if (count < 0) {
            throw new IllegalArgumentException("count must be non-negative: " + count);
        }
        int possible = countPossibleEncounters(pool, excludedEncounterIds);
        if (count > possible) {
            throw new IllegalArgumentException(
                "Requested " + count + " distinct encounters, but only " + possible + " possible encounters exist"
            );
        }
        if (count == 0) {
            return List.of();
        }
        Set<Integer> excluded = new HashSet<>(excludedEncounterIds);
        List<NonCombatEncounterDefinition> selected = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            NonCombatEncounterDefinition choice = selectWeighted(pool, excluded, random)
                .orElseThrow(() -> new IllegalStateException("Unexpectedly exhausted eligible encounters"));
            excluded.add(choice.id());
            selected.add(choice);
        }
        return List.copyOf(selected);
    }

    private static EncounterDecision parseDecision(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String prompt = textField(node, "prompt");
        if (prompt == null || prompt.isBlank()) {
            return null;
        }
        JsonNode optionsNode = node.get("options");
        if (optionsNode == null || !optionsNode.isArray() || optionsNode.isEmpty()) {
            return null;
        }
        List<EncounterOption> options = new ArrayList<>();
        Set<Integer> seenOptionIds = new HashSet<>();
        for (JsonNode item : optionsNode) {
            if (item == null || !item.isObject()) {
                return null;
            }
            Integer optionId = intField(item, "id");
            String label = textField(item, "label");
            if (optionId == null || optionId < 1 || !seenOptionIds.add(optionId)) {
                return null;
            }
            if (label == null || label.isBlank()) {
                return null;
            }
            List<EncounterEffect> effects = parseEffects(item.get("effects"));
            if (effects == null) {
                return null;
            }
            List<DialogueLine> outcomeDialogue = parseDialogue(item.get("outcomeDialogue"));
            if (outcomeDialogue == null) {
                return null;
            }
            options.add(new EncounterOption(optionId, label, effects, outcomeDialogue));
        }
        return new EncounterDecision(prompt, options);
    }

    private static List<EncounterEffect> parseEffects(JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            return null;
        }
        List<EncounterEffect> effects = new ArrayList<>();
        int combatTriggerCount = 0;
        for (JsonNode item : node) {
            if (item == null || item.isNull()) {
                return null;
            }
            if (item.isTextual()) {
                String id = item.textValue();
                if (id == null || id.isBlank() || NonCombatEncounterModels.isReservedBuiltInEffectId(id.trim())) {
                    return null;
                }
                effects.add(EncounterEffect.ofId(id));
            } else if (item.isObject()) {
                EncounterEffect parsed = parseObjectEffect(item);
                if (parsed == null) {
                    return null;
                }
                if (parsed.isCombatTrigger()) {
                    combatTriggerCount++;
                    if (combatTriggerCount > 1) {
                        return null;
                    }
                }
                effects.add(parsed);
            } else {
                return null;
            }
        }
        return effects;
    }

    private static EncounterEffect parseObjectEffect(JsonNode item) {
        String id = textField(item, "id");
        if (id == null || id.isBlank()) {
            return null;
        }
        try {
            return switch (id) {
                case NonCombatEncounterModels.START_ENEMY_ENCOUNTER_EFFECT_ID -> {
                    Integer enemyEncounterId = strictPositiveIntField(item, "enemyEncounterID");
                    yield enemyEncounterId == null ? null : EncounterEffect.startEnemyEncounter(enemyEncounterId);
                }
                case NonCombatEncounterModels.START_ENEMY_ENCOUNTER_POOL_EFFECT_ID -> {
                    String pool = textField(item, "pool");
                    yield (pool == null || pool.isBlank()) ? null : EncounterEffect.startEnemyEncounterPool(pool);
                }
                case NonCombatEncounterModels.GRANT_REWARD_EFFECT_ID -> {
                    String rewardId = textField(item, "rewardID");
                    yield (rewardId == null || rewardId.isBlank()) ? null : EncounterEffect.grantReward(rewardId);
                }
                case NonCombatEncounterModels.GRANT_REWARD_POOL_EFFECT_ID -> parseGrantRewardPoolEffect(item);
                default -> {
                    JsonNode rawEnemyId = item.get("enemyEncounterID");
                    if (rawEnemyId != null && !rawEnemyId.isNull()) {
                        if (!rawEnemyId.isIntegralNumber() || rawEnemyId.intValue() < 1) {
                            yield null;
                        }
                    }
                    Map<String, Object> params = new LinkedHashMap<>();
                    for (Map.Entry<String, JsonNode> field : item.properties()) {
                        if (!"id".equals(field.getKey())) {
                            params.put(field.getKey(), jsonNodeToValue(field.getValue()));
                        }
                    }
                    yield EncounterEffect.custom(id, params);
                }
            };
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static EncounterEffect parseGrantRewardPoolEffect(JsonNode item) {
        int count = RewardSelector.MAX_REWARD_CHOICES;
        JsonNode countNode = item.get("count");
        if (countNode != null && !countNode.isNull()) {
            if (!countNode.isIntegralNumber() || countNode.intValue() < 1) {
                return null;
            }
            count = countNode.intValue();
        }

        JsonNode poolNode = item.get("pool");
        if (poolNode != null && !poolNode.isNull()) {
            if (!poolNode.isTextual()) {
                return null;
            }
            String pool = poolNode.textValue().trim();
            if (!pool.isEmpty()) {
                return EncounterEffect.grantRewardPoolFile(pool, count);
            }
        }

        String qualityText = textField(item, "quality");
        if (qualityText == null || qualityText.isBlank()) {
            return null;
        }
        RewardQuality quality;
        try {
            quality = RewardQuality.valueOf(qualityText.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }

        Integer explicitRealm = null;
        JsonNode realmNode = item.get("realm");
        if (realmNode != null && !realmNode.isNull()) {
            if (realmNode.isTextual()) {
                String realmText = realmNode.textValue().trim();
                if (!realmText.isEmpty() && !NonCombatEncounterModels.CURRENT_REALM.equalsIgnoreCase(realmText)) {
                    return null;
                }
            } else if (realmNode.isIntegralNumber()) {
                int parsedRealm = realmNode.intValue();
                if (parsedRealm < RealmProgression.MIN_REALM || parsedRealm > RealmProgression.MAX_REALM) {
                    return null;
                }
                explicitRealm = parsedRealm;
            } else {
                return null;
            }
        }

        return EncounterEffect.grantRewardPoolByQuality(explicitRealm, quality, count);
    }

    private static Integer strictPositiveIntField(JsonNode object, String field) {
        JsonNode value = object.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            return null;
        }
        int parsed = value.intValue();
        return parsed >= 1 ? parsed : null;
    }

    private static Object jsonNodeToValue(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            return node.textValue();
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isIntegralNumber()) {
            if (node.canConvertToInt()) {
                return node.intValue();
            }
            return node.longValue();
        }
        if (node.isNumber()) {
            return node.doubleValue();
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>(node.size());
            for (JsonNode child : node) {
                list.add(jsonNodeToValue(child));
            }
            return Collections.unmodifiableList(list);
        }
        if (node.isObject()) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (Map.Entry<String, JsonNode> entry : node.properties()) {
                map.put(entry.getKey(), jsonNodeToValue(entry.getValue()));
            }
            return Collections.unmodifiableMap(map);
        }
        return node.asText();
    }

    private static List<DialogueLine> parseDialogue(JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            return null;
        }
        List<DialogueLine> lines = new ArrayList<>();
        for (JsonNode item : node) {
            if (item == null || !item.isObject()) {
                return null;
            }
            JsonNode speakerIdNode = item.get("speakerID");
            Integer speakerId = null;
            if (speakerIdNode != null && !speakerIdNode.isNull()) {
                if (!speakerIdNode.isIntegralNumber() || speakerIdNode.intValue() < 0) {
                    return null;
                }
                speakerId = speakerIdNode.intValue();
            }
            String speakerName = textField(item, "speakerName");
            if (speakerName != null && speakerName.isEmpty()) {
                speakerName = null;
            }
            String text = textField(item, "text");
            if (text == null) {
                return null;
            }
            lines.add(new DialogueLine(speakerId, speakerName, text));
        }
        return lines;
    }

    private static Integer intField(JsonNode object, String field) {
        JsonNode value = object.get(field);
        return value != null && value.isIntegralNumber() ? value.intValue() : null;
    }

    private static String textField(JsonNode object, String field) {
        JsonNode value = object.get(field);
        return value != null && value.isTextual() ? value.textValue() : null;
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

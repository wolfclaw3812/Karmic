package karmic.combat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.combat.EnemyEncounterModels.DialogueLine;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.data.ContentLoadResult;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;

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
 * Loads per-Floor enemy encounter pool JSON files (supporting weight = 0, spawns, and optional
 * preDialogue/postDialogue hooks) and performs weighted encounter selection using GameRandom.
 */
public final class EnemyEncounterPoolLoader {
    private final WarningLog warningLog;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public EnemyEncounterPoolLoader(WarningLog warningLog) {
        this.warningLog = Objects.requireNonNull(warningLog, "warningLog must not be null");
    }

    public ContentLoadResult<EnemyEncounterDefinition> loadPool(Path source) throws IOException {
        return loadPool(source, null, Integer.MAX_VALUE);
    }

    public ContentLoadResult<EnemyEncounterDefinition> loadPool(
        Path source,
        Set<Integer> knownEnemyIds,
        int maxEnemiesPerCombat
    ) throws IOException {
        Objects.requireNonNull(source, "source must not be null");
        if (maxEnemiesPerCombat < 1) {
            throw new IllegalArgumentException("maxEnemiesPerCombat must be at least 1");
        }
        JsonNode root;
        try (var reader = Files.newBufferedReader(source)) {
            root = objectMapper.readTree(reader);
        } catch (IOException exception) {
            warningLog.record(source.toString(), null, "invalid enemy encounter pool JSON: " + exception.getMessage());
            return new ContentLoadResult<>(
                List.of(),
                List.of(new ContentLoadResult.InvalidContent(source.toString(), "entries", null, "invalid JSON"))
            );
        }

        if (root == null || !root.isObject() || !root.path("entries").isArray()) {
            warningLog.record(source.toString(), "entries", "expected 'entries' array in enemy encounter pool");
            return new ContentLoadResult<>(
                List.of(),
                List.of(new ContentLoadResult.InvalidContent(source.toString(), "entries", null, "missing entries array"))
            );
        }

        JsonNode entries = root.get("entries");
        List<EnemyEncounterDefinition> valid = new ArrayList<>();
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
            String idStr = String.valueOf(id);
            if (name == null || name.isBlank()) {
                invalid.add(invalidate(source, location, idStr, "name must be a non-empty string"));
                continue;
            }
            if (weight == null || weight < 0) {
                invalid.add(invalidate(source, location, idStr, "weight must be a non-negative integer"));
                continue;
            }
            List<EnemySpawn> spawns = parseSpawns(entry.get("spawns"));
            if (spawns == null || spawns.isEmpty()) {
                invalid.add(invalidate(source, location, idStr, "spawns must be a non-empty array of {slot, enemyID}"));
                continue;
            }
            if (spawns.size() > maxEnemiesPerCombat) {
                invalid.add(invalidate(
                    source,
                    location,
                    idStr,
                    "spawns count (" + spawns.size() + ") exceeds max_enemies_per_combat (" + maxEnemiesPerCombat + ")"
                ));
                continue;
            }
            if (knownEnemyIds != null) {
                Integer unknownEnemyId = firstUnknownEnemyId(spawns, knownEnemyIds);
                if (unknownEnemyId != null) {
                    invalid.add(invalidate(
                        source,
                        location,
                        idStr,
                        "spawns references unknown enemyID: " + unknownEnemyId
                    ));
                    continue;
                }
            }
            List<DialogueLine> preDialogue = parseDialogue(entry.get("preDialogue"));
            if (preDialogue == null) {
                invalid.add(invalidate(source, location, idStr, "preDialogue contains invalid entries"));
                continue;
            }
            List<DialogueLine> postDialogue = parseDialogue(entry.get("postDialogue"));
            if (postDialogue == null) {
                invalid.add(invalidate(source, location, idStr, "postDialogue contains invalid entries"));
                continue;
            }
            if (!seenIds.add(id)) {
                invalid.add(invalidate(source, location, idStr, "duplicate encounter ID among valid entries"));
                continue;
            }
            valid.add(new EnemyEncounterDefinition(id, name, weight, spawns, preDialogue, postDialogue));
        }

        return new ContentLoadResult<>(valid, invalid);
    }

    public Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> loadFloorPools(
        Path poolsDirectory,
        int totalFloors
    ) throws IOException {
        return loadFloorPools(poolsDirectory, totalFloors, null, Integer.MAX_VALUE);
    }

    public Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> loadFloorPools(
        Path poolsDirectory,
        int totalFloors,
        Set<Integer> knownEnemyIds,
        int maxEnemiesPerCombat
    ) throws IOException {
        return loadFloorPoolsWithPrefix(
            poolsDirectory,
            "enemy_encounters_floor",
            totalFloors,
            knownEnemyIds,
            maxEnemiesPerCombat
        );
    }

    public Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> loadBossFloorPools(
        Path poolsDirectory,
        int totalFloors
    ) throws IOException {
        return loadBossFloorPools(poolsDirectory, totalFloors, null, Integer.MAX_VALUE);
    }

    public Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> loadBossFloorPools(
        Path poolsDirectory,
        int totalFloors,
        Set<Integer> knownEnemyIds,
        int maxEnemiesPerCombat
    ) throws IOException {
        return loadFloorPoolsWithPrefix(
            poolsDirectory,
            "boss_encounters_floor",
            totalFloors,
            knownEnemyIds,
            maxEnemiesPerCombat
        );
    }

    private Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> loadFloorPoolsWithPrefix(
        Path poolsDirectory,
        String filePrefix,
        int totalFloors,
        Set<Integer> knownEnemyIds,
        int maxEnemiesPerCombat
    ) throws IOException {
        Objects.requireNonNull(poolsDirectory, "poolsDirectory must not be null");
        if (totalFloors < 1) {
            throw new IllegalArgumentException("totalFloors must be at least 1");
        }
        if (maxEnemiesPerCombat < 1) {
            throw new IllegalArgumentException("maxEnemiesPerCombat must be at least 1");
        }
        Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> pools = new LinkedHashMap<>();
        for (int floor = 1; floor <= totalFloors; floor++) {
            Path file = poolsDirectory.resolve(filePrefix + floor + ".json");
            pools.put(floor, loadPool(file, knownEnemyIds, maxEnemiesPerCombat));
        }
        return Collections.unmodifiableMap(pools);
    }

    public static int countSelectableEncounters(List<EnemyEncounterDefinition> pool) {
        Objects.requireNonNull(pool, "pool must not be null");
        int count = 0;
        for (EnemyEncounterDefinition entry : pool) {
            if (entry.weight() > 0) {
                count++;
            }
        }
        return count;
    }

    /**
     * Looks up an enemy encounter definition by ID, including entries with weight == 0
     * (for example, event-only fights triggered from a non-combat encounter).
     */
    public static Optional<EnemyEncounterDefinition> findById(
        List<EnemyEncounterDefinition> pool,
        int encounterId
    ) {
        Objects.requireNonNull(pool, "pool must not be null");
        for (EnemyEncounterDefinition entry : pool) {
            if (entry.id() == encounterId) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    /**
     * Selects one encounter from the pool using weighted random selection.
     * Entries with weight == 0 are never selected. Returns empty if no entries have positive weight.
     */
    public static Optional<EnemyEncounterDefinition> selectWeighted(
        List<EnemyEncounterDefinition> pool,
        GameRandom random
    ) {
        Objects.requireNonNull(pool, "pool must not be null");
        Objects.requireNonNull(random, "random must not be null");

        long totalWeight = 0;
        for (EnemyEncounterDefinition entry : pool) {
            if (entry.weight() > 0) {
                totalWeight += entry.weight();
            }
        }
        if (totalWeight <= 0) {
            return Optional.empty();
        }
        long roll = random.nextLong(totalWeight);
        long cumulative = 0;
        for (EnemyEncounterDefinition entry : pool) {
            if (entry.weight() <= 0) {
                continue;
            }
            cumulative += entry.weight();
            if (roll < cumulative) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    private static List<EnemySpawn> parseSpawns(JsonNode node) {
        if (node == null || !node.isArray()) {
            return null;
        }
        List<EnemySpawn> spawns = new ArrayList<>();
        Set<Integer> usedSlots = new HashSet<>();
        for (JsonNode item : node) {
            if (item == null || !item.isObject()) {
                return null;
            }
            Integer slot = intField(item, "slot");
            Integer enemyId = intField(item, "enemyID");
            if (slot == null || slot < 1 || enemyId == null || enemyId < 1) {
                return null;
            }
            if (!usedSlots.add(slot)) {
                return null;
            }
            spawns.add(new EnemySpawn(slot, enemyId));
        }
        return spawns;
    }

    private static Integer firstUnknownEnemyId(List<EnemySpawn> spawns, Set<Integer> knownEnemyIds) {
        for (EnemySpawn spawn : spawns) {
            if (!knownEnemyIds.contains(spawn.enemyId())) {
                return spawn.enemyId();
            }
        }
        return null;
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

package karmic.run;

import karmic.combat.EnemyEncounterModels.DialogueLine;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Data contracts for per-Floor non-combat encounter pools (data/pools/encounters_floor*.json).
 */
public final class NonCombatEncounterModels {
    private NonCombatEncounterModels() {}

    public static final String START_ENEMY_ENCOUNTER_EFFECT_ID = "start_enemy_encounter";
    public static final String START_ENEMY_ENCOUNTER_POOL_EFFECT_ID = "start_enemy_encounter_pool";
    public static final String GRANT_REWARD_EFFECT_ID = "grant_reward";
    public static final String GRANT_REWARD_POOL_EFFECT_ID = "grant_reward_pool";

    public static final String CURRENT_FLOOR_POOL = "current_floor";
    public static final String CURRENT_REALM = "current";

    private static final Pattern ENEMY_FLOOR_POOL_FILE = Pattern.compile(
        "^enemy_encounters_floor([1-9][0-9]*)\\.json$",
        Pattern.CASE_INSENSITIVE
    );

    public static boolean isReservedBuiltInEffectId(String id) {
        return START_ENEMY_ENCOUNTER_EFFECT_ID.equals(id)
            || START_ENEMY_ENCOUNTER_POOL_EFFECT_ID.equals(id)
            || GRANT_REWARD_EFFECT_ID.equals(id)
            || GRANT_REWARD_POOL_EFFECT_ID.equals(id);
    }

    /**
     * Effect attached to a non-combat encounter option.
     * Supports parameterized built-in effects authored in {@code tools/event-editor.html}
     * as well as custom string/object effect definitions.
     */
    public sealed interface EncounterEffect permits
        EncounterEffect.StartEnemyEncounter,
        EncounterEffect.StartEnemyEncounterPool,
        EncounterEffect.GrantReward,
        EncounterEffect.GrantRewardPool,
        EncounterEffect.CustomEncounterEffect {

        String id();

        default boolean isStartEnemyEncounter() {
            return this instanceof StartEnemyEncounter;
        }

        default boolean isCombatTrigger() {
            return this instanceof StartEnemyEncounter || this instanceof StartEnemyEncounterPool;
        }

        default Integer enemyEncounterId() {
            return this instanceof StartEnemyEncounter specific ? specific.specificEnemyEncounterId() : null;
        }

        static EncounterEffect ofId(String id) {
            return new CustomEncounterEffect(id, Map.of());
        }

        static StartEnemyEncounter startEnemyEncounter(int enemyEncounterId) {
            return new StartEnemyEncounter(enemyEncounterId);
        }

        static StartEnemyEncounterPool startEnemyEncounterPool(String pool) {
            return new StartEnemyEncounterPool(pool);
        }

        static GrantReward grantReward(String rewardId) {
            return new GrantReward(rewardId);
        }

        static GrantRewardPool grantRewardPoolFile(String pool, int count) {
            return new GrantRewardPool(pool, null, null, count);
        }

        static GrantRewardPool grantRewardPoolByQuality(
            Integer explicitRealm,
            RewardQuality quality,
            int count
        ) {
            return new GrantRewardPool(null, explicitRealm, quality, count);
        }

        static CustomEncounterEffect custom(String id, Map<String, Object> params) {
            return new CustomEncounterEffect(id, params);
        }

        record StartEnemyEncounter(int specificEnemyEncounterId) implements EncounterEffect {
            public StartEnemyEncounter {
                if (specificEnemyEncounterId < 1) {
                    throw new IllegalArgumentException(
                        "start_enemy_encounter requires a positive enemyEncounterId"
                    );
                }
            }

            @Override
            public String id() {
                return START_ENEMY_ENCOUNTER_EFFECT_ID;
            }

            @Override
            public Integer enemyEncounterId() {
                return specificEnemyEncounterId;
            }
        }

        record StartEnemyEncounterPool(String pool) implements EncounterEffect {
            public StartEnemyEncounterPool {
                Objects.requireNonNull(pool, "pool must not be null");
                pool = pool.trim();
                if (pool.isEmpty()) {
                    throw new IllegalArgumentException("start_enemy_encounter_pool requires a non-blank pool");
                }
                if (!CURRENT_FLOOR_POOL.equalsIgnoreCase(pool)
                    && !ENEMY_FLOOR_POOL_FILE.matcher(pool).matches()) {
                    throw new IllegalArgumentException(
                        "start_enemy_encounter_pool pool must be 'current_floor' or 'enemy_encounters_floor<N>.json', got: "
                            + pool
                    );
                }
                if (CURRENT_FLOOR_POOL.equalsIgnoreCase(pool)) {
                    pool = CURRENT_FLOOR_POOL;
                } else {
                    pool = pool.toLowerCase(Locale.ROOT);
                }
            }

            @Override
            public String id() {
                return START_ENEMY_ENCOUNTER_POOL_EFFECT_ID;
            }

            public OptionalInt explicitFloor() {
                if (CURRENT_FLOOR_POOL.equals(pool)) {
                    return OptionalInt.empty();
                }
                Matcher matcher = ENEMY_FLOOR_POOL_FILE.matcher(pool);
                if (!matcher.matches()) {
                    throw new IllegalStateException("Unexpected pool format: " + pool);
                }
                return OptionalInt.of(Integer.parseInt(matcher.group(1)));
            }

            public int resolveFloor(int currentFloor) {
                if (currentFloor < 1) {
                    throw new IllegalArgumentException("currentFloor must be >= 1, got: " + currentFloor);
                }
                return explicitFloor().orElse(currentFloor);
            }
        }

        record GrantReward(String rewardId) implements EncounterEffect {
            public GrantReward {
                Objects.requireNonNull(rewardId, "rewardId must not be null");
                rewardId = rewardId.trim();
                if (rewardId.isEmpty()) {
                    throw new IllegalArgumentException("grant_reward requires a non-blank rewardId");
                }
            }

            @Override
            public String id() {
                return GRANT_REWARD_EFFECT_ID;
            }
        }

        record GrantRewardPool(
            String pool,
            Integer realm,
            RewardQuality quality,
            int count
        ) implements EncounterEffect {
            public GrantRewardPool {
                if (count < 1) {
                    throw new IllegalArgumentException("grant_reward_pool count must be >= 1, got: " + count);
                }
                String normalizedPool = pool == null ? null : pool.trim();
                if (normalizedPool != null && normalizedPool.isEmpty()) {
                    normalizedPool = null;
                }
                if (normalizedPool != null) {
                    if (realm != null || quality != null) {
                        throw new IllegalArgumentException(
                            "grant_reward_pool with a pool file cannot also specify realm or quality"
                        );
                    }
                    pool = normalizedPool;
                } else {
                    Objects.requireNonNull(
                        quality,
                        "grant_reward_pool requires either a non-blank pool file or a RewardQuality"
                    );
                    if (realm != null
                        && (realm < RealmProgression.MIN_REALM || realm > RealmProgression.MAX_REALM)) {
                        throw new IllegalArgumentException(
                            "grant_reward_pool realm must be null ('current') or in 1..5, got: " + realm
                        );
                    }
                    pool = null;
                }
            }

            @Override
            public String id() {
                return GRANT_REWARD_POOL_EFFECT_ID;
            }

            public boolean usesPoolFile() {
                return pool != null;
            }
        }

        record CustomEncounterEffect(String id, Map<String, Object> params) implements EncounterEffect {
            public CustomEncounterEffect {
                Objects.requireNonNull(id, "id must not be null");
                if (id.isBlank()) {
                    throw new IllegalArgumentException("id must not be blank");
                }
                if (isReservedBuiltInEffectId(id)) {
                    throw new IllegalArgumentException(
                        "Built-in effect '" + id + "' must use its typed EncounterEffect representation"
                    );
                }
                if (params == null || params.isEmpty()) {
                    params = Map.of();
                } else {
                    Map<String, Object> copy = new LinkedHashMap<>();
                    for (Map.Entry<String, Object> entry : params.entrySet()) {
                        String key = Objects.requireNonNull(entry.getKey(), "param key must not be null");
                        if (key.isBlank()) {
                            throw new IllegalArgumentException("param key must not be blank");
                        }
                        copy.put(key, entry.getValue());
                    }
                    params = Collections.unmodifiableMap(copy);
                }
                Object rawEnemyId = params.get("enemyEncounterID");
                if (rawEnemyId != null) {
                    if (!(rawEnemyId instanceof Number num)
                        || num.intValue() < 1
                        || num.doubleValue() != num.intValue()) {
                        throw new IllegalArgumentException("enemyEncounterID must be a positive integer when present");
                    }
                }
            }
        }
    }

    /**
     * Single player choice within a non-combat encounter decision.
     */
    public record EncounterOption(
        int id,
        String label,
        List<EncounterEffect> effects,
        List<DialogueLine> outcomeDialogue
    ) {
        public EncounterOption {
            if (id < 1) {
                throw new IllegalArgumentException("id must be >= 1, got: " + id);
            }
            Objects.requireNonNull(label, "label must not be null");
            if (label.isBlank()) {
                throw new IllegalArgumentException("label must not be blank");
            }
            effects = effects == null ? List.of() : List.copyOf(effects);
            long combatTriggers = effects.stream().filter(EncounterEffect::isCombatTrigger).count();
            if (combatTriggers > 1) {
                throw new IllegalArgumentException("option may specify at most one combat trigger effect");
            }
            outcomeDialogue = outcomeDialogue == null ? List.of() : List.copyOf(outcomeDialogue);
        }

        public Optional<Integer> triggeredEnemyEncounterId() {
            return effects.stream()
                .filter(EncounterEffect::isStartEnemyEncounter)
                .map(EncounterEffect::enemyEncounterId)
                .findFirst();
        }

        public Optional<EncounterEffect> combatTriggerEffect() {
            return effects.stream()
                .filter(EncounterEffect::isCombatTrigger)
                .findFirst();
        }
    }

    /**
     * Single decision block for a non-combat encounter.
     */
    public record EncounterDecision(String prompt, List<EncounterOption> options) {
        public EncounterDecision {
            Objects.requireNonNull(prompt, "prompt must not be null");
            if (prompt.isBlank()) {
                throw new IllegalArgumentException("prompt must not be blank");
            }
            Objects.requireNonNull(options, "options must not be null");
            options = List.copyOf(options);
            if (options.isEmpty()) {
                throw new IllegalArgumentException("options must not be empty");
            }
        }

        public Optional<EncounterOption> findOption(int optionId) {
            return options.stream().filter(option -> option.id() == optionId).findFirst();
        }
    }

    /**
     * Per-floor event identity, scoped to a floor pool file and its encounter ID.
     */
    public record EncounterKey(int floor, int id) {
        public EncounterKey {
            if (floor < 1) {
                throw new IllegalArgumentException("floor must be >= 1, got: " + floor);
            }
            if (id < 1) {
                throw new IllegalArgumentException("id must be >= 1, got: " + id);
            }
        }
    }

    /**
     * Weighted non-combat encounter definition from a floor pool.
     * weight = 0 is explicitly permitted to disable normal weighted selection.
     */
    public record NonCombatEncounterDefinition(
        int id,
        String name,
        int weight,
        List<DialogueLine> preDialogue,
        EncounterDecision decision,
        List<DialogueLine> postDialogue
    ) {
        public NonCombatEncounterDefinition {
            if (id < 1) {
                throw new IllegalArgumentException("id must be >= 1, got: " + id);
            }
            Objects.requireNonNull(name, "name must not be null");
            if (name.isBlank()) {
                throw new IllegalArgumentException("name must not be blank");
            }
            if (weight < 0) {
                throw new IllegalArgumentException("weight must be non-negative: " + weight);
            }
            Objects.requireNonNull(decision, "decision must not be null");
            preDialogue = preDialogue == null ? List.of() : List.copyOf(preDialogue);
            postDialogue = postDialogue == null ? List.of() : List.copyOf(postDialogue);
        }
    }
}

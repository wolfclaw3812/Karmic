package karmic.run;

import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemyEncounterKey;
import karmic.combat.EnemyEncounterPoolLoader;
import karmic.engine.GameRandom;
import karmic.run.NonCombatEncounterModels.EncounterEffect;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Runtime resolver that executes a chosen {@link EncounterOption}'s ordered effects into an
 * {@link EncounterResolution}, resolving specific and pool-rolled enemy encounters, specific and
 * pool-rolled reward grants (split into pre-combat and post-combat sequences), and custom registered effects.
 */
public final class EncounterOptionResolver {

    @FunctionalInterface
    public interface EncounterEffectHandler {
        void apply(
            EncounterEffect.CustomEncounterEffect effect,
            int currentFloor,
            GameRandom random,
            EncounterResolution.Builder builder
        );
    }

    private final Map<Integer, List<EnemyEncounterDefinition>> enemyEncounterPoolsByFloor;
    private final Set<String> knownRewardIds;
    private final Map<String, EncounterEffectHandler> customHandlers;

    public EncounterOptionResolver(Map<Integer, List<EnemyEncounterDefinition>> enemyEncounterPoolsByFloor) {
        this(enemyEncounterPoolsByFloor, null, Map.of());
    }

    public EncounterOptionResolver(
        Map<Integer, List<EnemyEncounterDefinition>> enemyEncounterPoolsByFloor,
        Set<String> knownRewardIds,
        Map<String, EncounterEffectHandler> customHandlers
    ) {
        Objects.requireNonNull(enemyEncounterPoolsByFloor, "enemyEncounterPoolsByFloor must not be null");
        Map<Integer, List<EnemyEncounterDefinition>> copiedPools = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<EnemyEncounterDefinition>> entry : enemyEncounterPoolsByFloor.entrySet()) {
            Integer floor = Objects.requireNonNull(entry.getKey(), "floor key must not be null");
            if (floor < 1) {
                throw new IllegalArgumentException("floor key must be >= 1, got: " + floor);
            }
            List<EnemyEncounterDefinition> pool = Objects.requireNonNull(
                entry.getValue(),
                "enemy encounter pool for floor " + floor + " must not be null"
            );
            copiedPools.put(floor, List.copyOf(pool));
        }
        this.enemyEncounterPoolsByFloor = Map.copyOf(copiedPools);
        this.knownRewardIds = knownRewardIds == null ? null : Set.copyOf(new LinkedHashSet<>(knownRewardIds));

        Objects.requireNonNull(customHandlers, "customHandlers must not be null");
        Map<String, EncounterEffectHandler> copiedHandlers = new LinkedHashMap<>();
        for (Map.Entry<String, EncounterEffectHandler> entry : customHandlers.entrySet()) {
            String id = Objects.requireNonNull(entry.getKey(), "handler effect id must not be null");
            if (id.isBlank()) {
                throw new IllegalArgumentException("handler effect id must not be blank");
            }
            if (NonCombatEncounterModels.isReservedBuiltInEffectId(id)) {
                throw new IllegalArgumentException("Cannot override built-in encounter effect '" + id + "'");
            }
            copiedHandlers.put(id, Objects.requireNonNull(entry.getValue(), "handler must not be null"));
        }
        this.customHandlers = Map.copyOf(copiedHandlers);
    }

    public static Builder builder() {
        return new Builder();
    }

    public Optional<EnemyEncounterDefinition> findEnemyEncounter(EnemyEncounterKey key) {
        Objects.requireNonNull(key, "key must not be null");
        List<EnemyEncounterDefinition> pool = enemyEncounterPoolsByFloor.getOrDefault(key.floor(), List.of());
        return EnemyEncounterPoolLoader.findById(pool, key.id());
    }

    public EncounterResolution resolveOption(
        NonCombatEncounterDefinition encounter,
        int optionId,
        int currentFloor,
        GameRandom random
    ) {
        Objects.requireNonNull(encounter, "encounter must not be null");
        EncounterOption option = encounter.decision().findOption(optionId)
            .orElseThrow(() -> new IllegalArgumentException(
                "Encounter " + encounter.id() + " ('" + encounter.name() + "') has no option with id " + optionId
            ));
        return resolveOption(option, currentFloor, random);
    }

    public EncounterResolution resolveOption(
        EncounterOption option,
        int currentFloor,
        GameRandom random
    ) {
        Objects.requireNonNull(option, "option must not be null");
        Objects.requireNonNull(random, "random must not be null");
        if (currentFloor < 1) {
            throw new IllegalArgumentException("currentFloor must be >= 1, got: " + currentFloor);
        }

        EncounterResolution.Builder builder = EncounterResolution.builder();
        for (EncounterEffect effect : option.effects()) {
            switch (effect) {
                case EncounterEffect.StartEnemyEncounter specific -> {
                    List<EnemyEncounterDefinition> floorPool =
                        enemyEncounterPoolsByFloor.getOrDefault(currentFloor, List.of());
                    EnemyEncounterPoolLoader.findById(floorPool, specific.specificEnemyEncounterId())
                        .orElseThrow(() -> new IllegalStateException(
                            "Option " + option.id() + " references unknown enemyEncounterID "
                                + specific.specificEnemyEncounterId() + " on floor " + currentFloor
                        ));
                    builder.triggerCombat(currentFloor, specific.specificEnemyEncounterId());
                }
                case EncounterEffect.StartEnemyEncounterPool poolEffect -> {
                    int targetFloor = poolEffect.resolveFloor(currentFloor);
                    List<EnemyEncounterDefinition> targetPool =
                        enemyEncounterPoolsByFloor.getOrDefault(targetFloor, List.of());
                    EnemyEncounterDefinition selected = EnemyEncounterPoolLoader
                        .selectWeighted(targetPool, random)
                        .orElseThrow(() -> new IllegalStateException(
                            "Option " + option.id() + " could not select a positive-weight enemy encounter from floor "
                                + targetFloor + " pool (" + poolEffect.pool() + ")"
                        ));
                    builder.triggerCombat(targetFloor, selected.id());
                }
                case EncounterEffect.GrantReward grant -> {
                    if (knownRewardIds != null && !knownRewardIds.contains(grant.rewardId())) {
                        throw new IllegalStateException(
                            "Option " + option.id() + " references unknown rewardID: " + grant.rewardId()
                        );
                    }
                    builder.addRewardGrant(RewardGrantSpec.specificReward(grant.rewardId()));
                }
                case EncounterEffect.GrantRewardPool poolGrant ->
                    builder.addRewardGrant(RewardGrantSpec.fromEncounterEffect(poolGrant));
                case EncounterEffect.CustomEncounterEffect custom -> {
                    EncounterEffectHandler handler = customHandlers.get(custom.id());
                    if (handler == null) {
                        throw new IllegalStateException(
                            "Option " + option.id() + " references unregistered custom encounter effect: "
                                + custom.id()
                        );
                    }
                    handler.apply(custom, currentFloor, random, builder);
                }
            }
        }
        return builder.build();
    }

    public static final class Builder {
        private Map<Integer, List<EnemyEncounterDefinition>> enemyEncounterPoolsByFloor = Map.of();
        private Set<String> knownRewardIds;
        private final Map<String, EncounterEffectHandler> customHandlers = new LinkedHashMap<>();

        private Builder() {}

        public Builder enemyEncounterPoolsByFloor(Map<Integer, List<EnemyEncounterDefinition>> pools) {
            this.enemyEncounterPoolsByFloor = Objects.requireNonNull(pools, "pools must not be null");
            return this;
        }

        public Builder knownRewardIds(Set<String> knownRewardIds) {
            this.knownRewardIds = knownRewardIds;
            return this;
        }

        public Builder registerEffectHandler(String effectId, EncounterEffectHandler handler) {
            Objects.requireNonNull(effectId, "effectId must not be null");
            Objects.requireNonNull(handler, "handler must not be null");
            if (effectId.isBlank()) {
                throw new IllegalArgumentException("effectId must not be blank");
            }
            if (this.customHandlers.containsKey(effectId)) {
                throw new IllegalArgumentException("Duplicate custom encounter effect handler: " + effectId);
            }
            this.customHandlers.put(effectId, handler);
            return this;
        }

        public EncounterOptionResolver build() {
            return new EncounterOptionResolver(enemyEncounterPoolsByFloor, knownRewardIds, customHandlers);
        }
    }
}

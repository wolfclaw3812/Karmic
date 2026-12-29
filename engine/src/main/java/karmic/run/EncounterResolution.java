package karmic.run;

import karmic.combat.EnemyEncounterModels.EnemyEncounterKey;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Reward;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Result of resolving an Encounter node via an injectable encounter handler or {@link EncounterOptionResolver}.
 * Instant defeat sets currentHp = 0 bypassing revives; non-lethal outcomes apply stat deltas, execute
 * pre-combat reward grants in order, optionally transition into a triggered enemy encounter combat,
 * and on combat victory execute the standard MEDIUM combat reward followed by any post-combat reward grants.
 */
public record EncounterResolution(
    boolean instantDefeat,
    boolean lethalDefeat,
    int hpDelta,
    Map<Element, Integer> spiritRootDeltas,
    int bonusCultivation,
    List<RewardGrantSpec> preCombatRewardGrants,
    List<RewardGrantSpec> postCombatRewardGrants,
    TriggeredCombat triggeredCombat
) {
    /**
     * Triggered enemy encounter target. When {@code explicitFloor} is null, resolves against the
     * active floor of the {@link RunSession}.
     */
    public record TriggeredCombat(Integer explicitFloor, int encounterId) {
        public TriggeredCombat {
            if (explicitFloor != null && explicitFloor < 1) {
                throw new IllegalArgumentException("explicitFloor must be >= 1 when present, got: " + explicitFloor);
            }
            if (encounterId < 1) {
                throw new IllegalArgumentException("encounterId must be positive, got: " + encounterId);
            }
        }

        public EnemyEncounterKey resolveKey(int currentFloor) {
            if (currentFloor < 1) {
                throw new IllegalArgumentException("currentFloor must be >= 1, got: " + currentFloor);
            }
            return new EnemyEncounterKey(explicitFloor != null ? explicitFloor : currentFloor, encounterId);
        }
    }

    public EncounterResolution {
        if (bonusCultivation < 0) {
            throw new IllegalArgumentException("bonusCultivation must be non-negative");
        }
        preCombatRewardGrants = preCombatRewardGrants == null ? List.of() : List.copyOf(preCombatRewardGrants);
        postCombatRewardGrants = postCombatRewardGrants == null ? List.of() : List.copyOf(postCombatRewardGrants);
        if (triggeredCombat != null && (instantDefeat || lethalDefeat)) {
            throw new IllegalArgumentException(
                "triggeredCombat cannot be combined with instantDefeat or lethalDefeat"
            );
        }
        if (triggeredCombat == null && !postCombatRewardGrants.isEmpty()) {
            throw new IllegalArgumentException(
                "postCombatRewardGrants requires a triggeredCombat"
            );
        }
        if ((instantDefeat || lethalDefeat)
            && (!preCombatRewardGrants.isEmpty() || !postCombatRewardGrants.isEmpty())) {
            throw new IllegalArgumentException(
                "Reward grants cannot be combined with instantDefeat or lethalDefeat"
            );
        }
        spiritRootDeltas = spiritRootDeltas == null ? Map.of() : Map.copyOf(spiritRootDeltas);
    }

    public EncounterResolution(
        boolean instantDefeat,
        boolean lethalDefeat,
        int hpDelta,
        Map<Element, Integer> spiritRootDeltas,
        int bonusCultivation,
        List<Reward> rewardChoices,
        Integer triggeredEnemyEncounterId
    ) {
        this(
            instantDefeat,
            lethalDefeat,
            hpDelta,
            spiritRootDeltas,
            bonusCultivation,
            buildLegacyPreCombatGrants(rewardChoices, triggeredEnemyEncounterId),
            buildLegacyPostCombatGrants(rewardChoices, triggeredEnemyEncounterId),
            buildLegacyTriggeredCombat(triggeredEnemyEncounterId)
        );
    }

    public EncounterResolution(
        boolean instantDefeat,
        boolean lethalDefeat,
        int hpDelta,
        Map<Element, Integer> spiritRootDeltas,
        int bonusCultivation,
        List<Reward> rewardChoices
    ) {
        this(instantDefeat, lethalDefeat, hpDelta, spiritRootDeltas, bonusCultivation, rewardChoices, null);
    }

    private static TriggeredCombat buildLegacyTriggeredCombat(Integer triggeredEnemyEncounterId) {
        if (triggeredEnemyEncounterId == null) {
            return null;
        }
        if (triggeredEnemyEncounterId < 1) {
            throw new IllegalArgumentException("triggeredEnemyEncounterId must be positive");
        }
        return new TriggeredCombat(null, triggeredEnemyEncounterId);
    }

    private static List<RewardGrantSpec> buildLegacyPreCombatGrants(
        List<Reward> rewardChoices,
        Integer triggeredEnemyEncounterId
    ) {
        if (triggeredEnemyEncounterId != null || rewardChoices == null || rewardChoices.isEmpty()) {
            return List.of();
        }
        return List.of(RewardGrantSpec.fixedChoices(RewardQuality.LOW, rewardChoices));
    }

    private static List<RewardGrantSpec> buildLegacyPostCombatGrants(
        List<Reward> rewardChoices,
        Integer triggeredEnemyEncounterId
    ) {
        if (triggeredEnemyEncounterId == null || rewardChoices == null || rewardChoices.isEmpty()) {
            return List.of();
        }
        return List.of(RewardGrantSpec.fixedChoices(RewardQuality.MEDIUM, rewardChoices));
    }

    public boolean triggersEnemyEncounter() {
        return triggeredCombat != null;
    }

    public Integer triggeredEnemyEncounterId() {
        return triggeredCombat != null ? triggeredCombat.encounterId() : null;
    }

    public Optional<EnemyEncounterKey> triggeredEnemyEncounterKey(int currentFloor) {
        return triggeredCombat == null
            ? Optional.empty()
            : Optional.of(triggeredCombat.resolveKey(currentFloor));
    }

    /**
     * Returns fixed reward choices when this resolution carries a single {@link RewardGrantSpec.FixedChoices}
     * grant, or empty otherwise.
     */
    public List<Reward> rewardChoices() {
        List<RewardGrantSpec> source = triggeredCombat != null ? postCombatRewardGrants : preCombatRewardGrants;
        if (source.size() == 1 && source.get(0) instanceof RewardGrantSpec.FixedChoices fixed) {
            return fixed.choices();
        }
        return List.of();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static EncounterResolution completed() {
        return new EncounterResolution(false, false, 0, Map.of(), 0, List.of(), List.of(), null);
    }

    public static EncounterResolution completedWithDeltas(
        int hpDelta,
        Map<Element, Integer> spiritRootDeltas,
        int bonusCultivation
    ) {
        return new EncounterResolution(
            false,
            false,
            hpDelta,
            spiritRootDeltas,
            bonusCultivation,
            List.of(),
            List.of(),
            null
        );
    }

    public static EncounterResolution triggerEnemyEncounter(int enemyEncounterId) {
        return new EncounterResolution(
            false,
            false,
            0,
            Map.of(),
            0,
            List.of(),
            List.of(),
            new TriggeredCombat(null, enemyEncounterId)
        );
    }

    public static EncounterResolution triggerEnemyEncounter(EnemyEncounterKey encounterKey) {
        Objects.requireNonNull(encounterKey, "encounterKey must not be null");
        return new EncounterResolution(
            false,
            false,
            0,
            Map.of(),
            0,
            List.of(),
            List.of(),
            new TriggeredCombat(encounterKey.floor(), encounterKey.id())
        );
    }

    public static EncounterResolution triggerEnemyEncounter(
        int enemyEncounterId,
        int hpDelta,
        Map<Element, Integer> spiritRootDeltas,
        int bonusCultivation,
        List<Reward> rewardChoices
    ) {
        return new EncounterResolution(
            false,
            false,
            hpDelta,
            spiritRootDeltas,
            bonusCultivation,
            rewardChoices,
            enemyEncounterId
        );
    }

    public static EncounterResolution instantDefeatOutcome() {
        return new EncounterResolution(true, false, 0, Map.of(), 0, List.of(), List.of(), null);
    }

    public static EncounterResolution lethalDefeatOutcome() {
        return new EncounterResolution(false, true, 0, Map.of(), 0, List.of(), List.of(), null);
    }

    public static final class Builder {
        private boolean instantDefeat;
        private boolean lethalDefeat;
        private int hpDelta;
        private final EnumMap<Element, Integer> spiritRootDeltas = new EnumMap<>(Element.class);
        private int bonusCultivation;
        private final List<RewardGrantSpec> preCombatRewardGrants = new ArrayList<>();
        private final List<RewardGrantSpec> postCombatRewardGrants = new ArrayList<>();
        private TriggeredCombat triggeredCombat;

        private Builder() {}

        public Builder markInstantDefeat() {
            this.instantDefeat = true;
            return this;
        }

        public Builder markLethalDefeat() {
            this.lethalDefeat = true;
            return this;
        }

        public Builder addHpDelta(int delta) {
            this.hpDelta = Math.addExact(this.hpDelta, delta);
            return this;
        }

        public Builder addSpiritRootDelta(Element element, int delta) {
            Objects.requireNonNull(element, "element must not be null");
            if (delta != 0) {
                this.spiritRootDeltas.merge(element, delta, Math::addExact);
                if (this.spiritRootDeltas.getOrDefault(element, 0) == 0) {
                    this.spiritRootDeltas.remove(element);
                }
            }
            return this;
        }

        public Builder addBonusCultivation(int amount) {
            if (amount < 0) {
                throw new IllegalArgumentException("bonusCultivation increment must be non-negative: " + amount);
            }
            this.bonusCultivation = Math.addExact(this.bonusCultivation, amount);
            return this;
        }

        public boolean hasTriggeredCombat() {
            return triggeredCombat != null;
        }

        public Builder triggerCombat(int floor, int encounterId) {
            if (this.triggeredCombat != null) {
                throw new IllegalStateException("At most one combat trigger may be staged in an EncounterResolution");
            }
            this.triggeredCombat = new TriggeredCombat(floor, encounterId);
            return this;
        }

        /**
         * Appends a reward grant in execution order: before any combat trigger -> pre-combat;
         * after a combat trigger -> post-combat.
         */
        public Builder addRewardGrant(RewardGrantSpec spec) {
            Objects.requireNonNull(spec, "spec must not be null");
            if (triggeredCombat == null) {
                preCombatRewardGrants.add(spec);
            } else {
                postCombatRewardGrants.add(spec);
            }
            return this;
        }

        public Builder addPreCombatRewardGrant(RewardGrantSpec spec) {
            preCombatRewardGrants.add(Objects.requireNonNull(spec, "spec must not be null"));
            return this;
        }

        public Builder addPostCombatRewardGrant(RewardGrantSpec spec) {
            if (triggeredCombat == null) {
                throw new IllegalStateException("Cannot add post-combat reward grant before a combat trigger");
            }
            postCombatRewardGrants.add(Objects.requireNonNull(spec, "spec must not be null"));
            return this;
        }

        public EncounterResolution build() {
            if (instantDefeat) {
                return EncounterResolution.instantDefeatOutcome();
            }
            if (lethalDefeat) {
                return EncounterResolution.lethalDefeatOutcome();
            }
            return new EncounterResolution(
                false,
                false,
                hpDelta,
                spiritRootDeltas,
                bonusCultivation,
                preCombatRewardGrants,
                postCombatRewardGrants,
                triggeredCombat
            );
        }
    }
}

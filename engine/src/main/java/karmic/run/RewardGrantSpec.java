package karmic.run;

import karmic.engine.EngineContracts.Reward;
import karmic.run.NonCombatEncounterModels.EncounterEffect;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Lazy, serializable specification for a single reward offering queued during node or encounter resolution.
 */
public sealed interface RewardGrantSpec permits
    RewardGrantSpec.SpecificReward,
    RewardGrantSpec.RealmQualityPool,
    RewardGrantSpec.NamedCsvPool,
    RewardGrantSpec.FixedChoices {

    static SpecificReward specificReward(String rewardId) {
        return new SpecificReward(rewardId);
    }

    static RealmQualityPool realmQualityPool(Integer explicitRealm, RewardQuality quality, int count) {
        return new RealmQualityPool(explicitRealm, quality, count);
    }

    static NamedCsvPool namedCsvPool(String poolFile, int count) {
        return new NamedCsvPool(poolFile, count);
    }

    static FixedChoices fixedChoices(RewardQuality quality, List<Reward> choices) {
        return new FixedChoices(quality, choices);
    }

    static RewardGrantSpec fromEncounterEffect(EncounterEffect effect) {
        Objects.requireNonNull(effect, "effect must not be null");
        return switch (effect) {
            case EncounterEffect.GrantReward grant -> new SpecificReward(grant.rewardId());
            case EncounterEffect.GrantRewardPool pool -> pool.usesPoolFile()
                ? new NamedCsvPool(pool.pool(), pool.count())
                : new RealmQualityPool(pool.realm(), pool.quality(), pool.count());
            default -> throw new IllegalArgumentException(
                "Effect '" + effect.id() + "' is not a reward grant effect"
            );
        };
    }

    record SpecificReward(String rewardId) implements RewardGrantSpec {
        public SpecificReward {
            Objects.requireNonNull(rewardId, "rewardId must not be null");
            rewardId = rewardId.trim();
            if (rewardId.isEmpty()) {
                throw new IllegalArgumentException("rewardId must not be blank");
            }
        }
    }

    record RealmQualityPool(
        Integer explicitRealm,
        RewardQuality quality,
        int count
    ) implements RewardGrantSpec {
        public RealmQualityPool {
            Objects.requireNonNull(quality, "quality must not be null");
            if (explicitRealm != null
                && (explicitRealm < RealmProgression.MIN_REALM || explicitRealm > RealmProgression.MAX_REALM)) {
                throw new IllegalArgumentException("explicitRealm must be null or in 1..5, got: " + explicitRealm);
            }
            if (count < 1) {
                throw new IllegalArgumentException("count must be >= 1, got: " + count);
            }
        }
    }

    record NamedCsvPool(String poolFile, int count) implements RewardGrantSpec {
        public NamedCsvPool {
            Objects.requireNonNull(poolFile, "poolFile must not be null");
            poolFile = poolFile.trim();
            if (poolFile.isEmpty()) {
                throw new IllegalArgumentException("poolFile must not be blank");
            }
            if (count < 1) {
                throw new IllegalArgumentException("count must be >= 1, got: " + count);
            }
        }
    }

    record FixedChoices(RewardQuality quality, List<Reward> choices) implements RewardGrantSpec {
        public FixedChoices {
            Objects.requireNonNull(quality, "quality must not be null");
            Objects.requireNonNull(choices, "choices must not be null");
            choices = List.copyOf(choices);
            if (choices.isEmpty()) {
                throw new IllegalArgumentException("choices must not be empty");
            }
            Set<String> seenIds = new LinkedHashSet<>();
            for (Reward choice : choices) {
                Objects.requireNonNull(choice, "choice must not be null");
                if (!seenIds.add(choice.id())) {
                    throw new IllegalArgumentException("Duplicate reward ID in FixedChoices: " + choice.id());
                }
            }
        }
    }
}

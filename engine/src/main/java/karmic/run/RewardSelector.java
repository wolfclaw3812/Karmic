package karmic.run;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.GameRandom;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class RewardSelector {
    public static final int MAX_REWARD_CHOICES = 3;

    public record RewardOffering(
        int realm,
        RewardQuality quality,
        boolean usedBackupPool,
        List<Reward> choices
    ) {
        public RewardOffering {
            Objects.requireNonNull(quality, "quality must not be null");
            choices = List.copyOf(choices);
        }
    }

    public double computeFinalWeight(Reward reward, Map<Element, Integer> spiritRoots) {
        Objects.requireNonNull(reward, "reward must not be null");
        Objects.requireNonNull(spiritRoots, "spiritRoots must not be null");
        double weight = reward.baseDropRate();
        for (Element element : Element.values()) {
            double modifier = reward.elementModifiers().getOrDefault(element, 0.0);
            int root = spiritRoots.getOrDefault(element, 0);
            weight += modifier * root;
        }
        return Math.max(0.0, weight);
    }

    public RewardOffering selectRewards(
        int playerRealm,
        RewardQuality quality,
        Map<Element, Integer> spiritRoots,
        Set<String> ownedRewardIds,
        RewardPoolCatalog catalog,
        GameRandom random
    ) {
        return selectRewards(playerRealm, null, quality, spiritRoots, ownedRewardIds, catalog, random);
    }

    public RewardOffering selectRewards(
        int playerRealm,
        Integer explicitRealm,
        RewardQuality quality,
        Map<Element, Integer> spiritRoots,
        Set<String> ownedRewardIds,
        RewardPoolCatalog catalog,
        GameRandom random
    ) {
        return selectRewards(
            playerRealm,
            explicitRealm,
            quality,
            MAX_REWARD_CHOICES,
            spiritRoots,
            ownedRewardIds,
            catalog,
            random
        );
    }

    public RewardOffering selectRewards(
        int playerRealm,
        Integer explicitRealm,
        RewardQuality quality,
        int count,
        Map<Element, Integer> spiritRoots,
        Set<String> ownedRewardIds,
        RewardPoolCatalog catalog,
        GameRandom random
    ) {
        int effectiveRealm = explicitRealm != null ? explicitRealm : playerRealm;
        if (effectiveRealm < RealmProgression.MIN_REALM || effectiveRealm > RealmProgression.MAX_REALM) {
            throw new IllegalArgumentException("effectiveRealm must be in 1..5");
        }
        if (count < 1) {
            throw new IllegalArgumentException("count must be >= 1, got: " + count);
        }
        Objects.requireNonNull(quality, "quality must not be null");
        Objects.requireNonNull(spiritRoots, "spiritRoots must not be null");
        Objects.requireNonNull(ownedRewardIds, "ownedRewardIds must not be null");
        Objects.requireNonNull(catalog, "catalog must not be null");
        Objects.requireNonNull(random, "random must not be null");

        List<WeightedCandidate> primaryCandidates = buildPositiveCandidates(
            catalog.poolFor(effectiveRealm, quality), spiritRoots, ownedRewardIds
        );

        if (!primaryCandidates.isEmpty()) {
            List<Reward> selected = sampleWithoutReplacement(primaryCandidates, count, random);
            return new RewardOffering(effectiveRealm, quality, false, selected);
        }

        // Fall back to the injected always-valid backup pool when the primary pool has no
        // eligible rewards or all eligible rewards compute finalWeight <= 0.
        List<WeightedCandidate> backupCandidates = buildBackupCandidates(
            catalog.backupPool(), spiritRoots, ownedRewardIds
        );
        List<Reward> selected = sampleWithoutReplacement(backupCandidates, count, random);
        return new RewardOffering(effectiveRealm, quality, true, selected);
    }

    /**
     * Selects up to {@code count} distinct rewards from a specific CSV/named pool reference
     * (including {@code pool_backup.csv}, {@code pool_realm<1-5>_<tier>.csv}, and {@code pool_<name>.csv}),
     * falling back to {@code pool_backup.csv} when no unowned positive-weight candidates exist.
     */
    public RewardOffering selectRewardsFromPool(
        int playerRealm,
        String poolRef,
        int count,
        Map<Element, Integer> spiritRoots,
        Set<String> ownedRewardIds,
        RewardPoolCatalog catalog,
        GameRandom random
    ) {
        if (playerRealm < RealmProgression.MIN_REALM || playerRealm > RealmProgression.MAX_REALM) {
            throw new IllegalArgumentException("playerRealm must be in 1..5");
        }
        Objects.requireNonNull(poolRef, "poolRef must not be null");
        if (poolRef.isBlank()) {
            throw new IllegalArgumentException("poolRef must not be blank");
        }
        if (count < 1) {
            throw new IllegalArgumentException("count must be >= 1, got: " + count);
        }
        Objects.requireNonNull(spiritRoots, "spiritRoots must not be null");
        Objects.requireNonNull(ownedRewardIds, "ownedRewardIds must not be null");
        Objects.requireNonNull(catalog, "catalog must not be null");
        Objects.requireNonNull(random, "random must not be null");

        var realmKey = RewardPoolCatalog.parseRealmQualityReference(poolRef);
        int offeringRealm = realmKey.map(RewardPoolCatalog.PoolKey::realm).orElse(playerRealm);
        RewardQuality offeringQuality = realmKey.map(RewardPoolCatalog.PoolKey::quality).orElse(RewardQuality.LOW);

        if (RewardPoolCatalog.isBackupPoolReference(poolRef)) {
            List<WeightedCandidate> backupCandidates = buildBackupCandidates(
                catalog.backupPool(), spiritRoots, ownedRewardIds
            );
            List<Reward> selected = sampleWithoutReplacement(backupCandidates, count, random);
            return new RewardOffering(offeringRealm, offeringQuality, true, selected);
        }

        List<WeightedCandidate> primaryCandidates = buildPositiveCandidates(
            catalog.resolvePool(poolRef), spiritRoots, ownedRewardIds
        );
        if (!primaryCandidates.isEmpty()) {
            List<Reward> selected = sampleWithoutReplacement(primaryCandidates, count, random);
            return new RewardOffering(offeringRealm, offeringQuality, false, selected);
        }

        List<WeightedCandidate> backupCandidates = buildBackupCandidates(
            catalog.backupPool(), spiritRoots, ownedRewardIds
        );
        List<Reward> selected = sampleWithoutReplacement(backupCandidates, count, random);
        return new RewardOffering(offeringRealm, offeringQuality, true, selected);
    }

    public RewardOffering selectFromBackupPool(
        int playerRealm,
        RewardQuality offeringQuality,
        int count,
        Map<Element, Integer> spiritRoots,
        Set<String> ownedRewardIds,
        RewardPoolCatalog catalog,
        GameRandom random
    ) {
        if (playerRealm < RealmProgression.MIN_REALM || playerRealm > RealmProgression.MAX_REALM) {
            throw new IllegalArgumentException("playerRealm must be in 1..5");
        }
        Objects.requireNonNull(offeringQuality, "offeringQuality must not be null");
        if (count < 1) {
            throw new IllegalArgumentException("count must be >= 1, got: " + count);
        }
        Objects.requireNonNull(spiritRoots, "spiritRoots must not be null");
        Objects.requireNonNull(ownedRewardIds, "ownedRewardIds must not be null");
        Objects.requireNonNull(catalog, "catalog must not be null");
        Objects.requireNonNull(random, "random must not be null");

        List<WeightedCandidate> backupCandidates = buildBackupCandidates(
            catalog.backupPool(), spiritRoots, ownedRewardIds
        );
        List<Reward> selected = sampleWithoutReplacement(backupCandidates, count, random);
        return new RewardOffering(playerRealm, offeringQuality, true, selected);
    }

    private List<WeightedCandidate> buildPositiveCandidates(
        List<Reward> pool,
        Map<Element, Integer> spiritRoots,
        Set<String> ownedRewardIds
    ) {
        List<WeightedCandidate> candidates = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();
        for (Reward reward : pool) {
            if (ownedRewardIds.contains(reward.id()) || !seenIds.add(reward.id())) {
                continue;
            }
            double finalWeight = computeFinalWeight(reward, spiritRoots);
            if (finalWeight > 0.0) {
                candidates.add(new WeightedCandidate(reward, finalWeight));
            }
        }
        return candidates;
    }

    private List<WeightedCandidate> buildBackupCandidates(
        List<Reward> backupPool,
        Map<Element, Integer> spiritRoots,
        Set<String> ownedRewardIds
    ) {
        List<WeightedCandidate> positive = buildPositiveCandidates(backupPool, spiritRoots, ownedRewardIds);
        if (!positive.isEmpty()) {
            return positive;
        }
        // If backup rewards have 0 computed weights, fall back to uniform weight 1.0 among eligible backup entries.
        List<WeightedCandidate> uniform = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();
        for (Reward reward : backupPool) {
            if (ownedRewardIds.contains(reward.id()) || !seenIds.add(reward.id())) {
                continue;
            }
            uniform.add(new WeightedCandidate(reward, 1.0));
        }
        return uniform;
    }

    private static List<Reward> sampleWithoutReplacement(
        List<WeightedCandidate> candidates,
        int maxCount,
        GameRandom random
    ) {
        int count = Math.min(candidates.size(), maxCount);
        List<WeightedCandidate> remaining = new ArrayList<>(candidates);
        List<Reward> selected = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            double totalWeight = 0.0;
            for (WeightedCandidate candidate : remaining) {
                totalWeight += candidate.weight();
            }
            double roll = random.nextDouble() * totalWeight;
            double cumulative = 0.0;
            int chosenIndex = remaining.size() - 1;
            for (int j = 0; j < remaining.size(); j++) {
                cumulative += remaining.get(j).weight();
                if (roll < cumulative) {
                    chosenIndex = j;
                    break;
                }
            }
            selected.add(remaining.remove(chosenIndex).reward());
        }
        return List.copyOf(selected);
    }

    private record WeightedCandidate(Reward reward, double weight) {}
}

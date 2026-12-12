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
        int effectiveRealm = explicitRealm != null ? explicitRealm : playerRealm;
        if (effectiveRealm < RealmProgression.MIN_REALM || effectiveRealm > RealmProgression.MAX_REALM) {
            throw new IllegalArgumentException("effectiveRealm must be in 1..5");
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
            List<Reward> selected = sampleWithoutReplacement(primaryCandidates, MAX_REWARD_CHOICES, random);
            return new RewardOffering(effectiveRealm, quality, false, selected);
        }

        // Fall back to the injected always-valid backup pool when the primary pool has no
        // eligible rewards or all eligible rewards compute finalWeight <= 0.
        List<WeightedCandidate> backupCandidates = buildBackupCandidates(
            catalog.backupPool(), spiritRoots, ownedRewardIds
        );
        List<Reward> selected = sampleWithoutReplacement(backupCandidates, MAX_REWARD_CHOICES, random);
        return new RewardOffering(effectiveRealm, quality, true, selected);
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

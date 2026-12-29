package karmic.meta;

import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.TalentRarity;
import karmic.engine.GameRandom;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class TalentRoller {
    public static final int OFFER_COUNT = 3;

    private TalentRoller() {}

    public static List<Talent> rollInitial(GameRandom random, List<Talent> availableTalents) {
        return rollInitial(random, availableTalents, null);
    }

    public static List<Talent> rollInitial(
        GameRandom random,
        List<Talent> availableTalents,
        Map<TalentRarity, Integer> rarityWeights
    ) {
        Objects.requireNonNull(random, "random must not be null");
        List<Talent> pool = validatePool(availableTalents);
        validateRarityWeights(rarityWeights);
        List<Talent> remaining = new ArrayList<>(pool);
        List<Talent> rolled = new ArrayList<>(OFFER_COUNT);
        for (int i = 0; i < OFFER_COUNT; i++) {
            rolled.add(pickNext(random, remaining, rarityWeights));
        }
        return List.copyOf(rolled);
    }

    public static int rerollCost(int baseTalentRerollCost, int lockedTalentCount) {
        if (baseTalentRerollCost < 0) {
            throw new IllegalArgumentException("baseTalentRerollCost must be non-negative");
        }
        if (lockedTalentCount < 0 || lockedTalentCount >= OFFER_COUNT) {
            throw new IllegalArgumentException(
                "lockedTalentCount must be in 0.." + (OFFER_COUNT - 1)
            );
        }
        return Math.multiplyExact(baseTalentRerollCost, 1 << lockedTalentCount);
    }

    public static List<Talent> reroll(
        GameRandom random,
        List<Talent> currentOffers,
        Set<Integer> lockedSlotIndices,
        List<Talent> availableTalents
    ) {
        return reroll(random, currentOffers, lockedSlotIndices, availableTalents, null);
    }

    public static List<Talent> reroll(
        GameRandom random,
        List<Talent> currentOffers,
        Set<Integer> lockedSlotIndices,
        List<Talent> availableTalents,
        Map<TalentRarity, Integer> rarityWeights
    ) {
        Objects.requireNonNull(random, "random must not be null");
        Objects.requireNonNull(currentOffers, "currentOffers must not be null");
        Objects.requireNonNull(lockedSlotIndices, "lockedSlotIndices must not be null");
        List<Talent> pool = validatePool(availableTalents);
        validateRarityWeights(rarityWeights);

        if (currentOffers.size() != OFFER_COUNT) {
            throw new IllegalArgumentException("currentOffers must contain exactly " + OFFER_COUNT + " talents");
        }
        if (lockedSlotIndices.size() >= OFFER_COUNT) {
            throw new IllegalStateException("Cannot reroll Talents when all " + OFFER_COUNT + " talents are locked");
        }

        Set<String> lockedIds = new HashSet<>();
        for (Integer slot : lockedSlotIndices) {
            if (slot == null || slot < 0 || slot >= OFFER_COUNT) {
                throw new IllegalArgumentException("Invalid talent slot index: " + slot);
            }
            Talent locked = currentOffers.get(slot);
            if (locked == null || !lockedIds.add(locked.id())) {
                throw new IllegalArgumentException("Locked talent slots must contain distinct valid talents");
            }
        }

        List<Talent> remaining = new ArrayList<>();
        for (Talent candidate : pool) {
            if (!lockedIds.contains(candidate.id())) {
                remaining.add(candidate);
            }
        }
        int unlockedSlots = OFFER_COUNT - lockedSlotIndices.size();
        if (remaining.size() < unlockedSlots) {
            throw new IllegalStateException("Not enough distinct talents to reroll unlocked slots");
        }

        List<Talent> result = new ArrayList<>(OFFER_COUNT);
        for (int slot = 0; slot < OFFER_COUNT; slot++) {
            if (lockedSlotIndices.contains(slot)) {
                result.add(currentOffers.get(slot));
            } else {
                result.add(pickNext(random, remaining, rarityWeights));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Selects and removes the next Talent from {@code remaining}. When rarity weights are provided,
     * rolls an available rarity tier proportional to its configured weight, then selects uniformly
     * among remaining Talents in that tier. Falls back to uniform selection if no remaining Talent
     * has a positive rarity weight.
     */
    private static Talent pickNext(
        GameRandom random,
        List<Talent> remaining,
        Map<TalentRarity, Integer> rarityWeights
    ) {
        if (rarityWeights == null || rarityWeights.isEmpty()) {
            return remaining.remove(random.nextInt(remaining.size()));
        }
        EnumMap<TalentRarity, List<Integer>> indicesByRarity = new EnumMap<>(TalentRarity.class);
        for (int i = 0; i < remaining.size(); i++) {
            TalentRarity rarity = remaining.get(i).rarity();
            indicesByRarity.computeIfAbsent(rarity, k -> new ArrayList<>()).add(i);
        }

        long totalWeight = 0L;
        for (TalentRarity rarity : TalentRarity.values()) {
            if (indicesByRarity.containsKey(rarity)) {
                int weight = rarityWeights.getOrDefault(rarity, 0);
                if (weight > 0) {
                    totalWeight += weight;
                }
            }
        }

        if (totalWeight <= 0L) {
            return remaining.remove(random.nextInt(remaining.size()));
        }

        long roll = random.nextLong(totalWeight);
        long cumulative = 0L;
        TalentRarity chosenRarity = null;
        for (TalentRarity rarity : TalentRarity.values()) {
            if (!indicesByRarity.containsKey(rarity)) {
                continue;
            }
            int weight = rarityWeights.getOrDefault(rarity, 0);
            if (weight <= 0) {
                continue;
            }
            cumulative += weight;
            if (roll < cumulative) {
                chosenRarity = rarity;
                break;
            }
        }
        List<Integer> matchingIndices = indicesByRarity.get(chosenRarity);
        int chosenRemainingIndex = matchingIndices.get(random.nextInt(matchingIndices.size()));
        return remaining.remove(chosenRemainingIndex);
    }

    private static void validateRarityWeights(Map<TalentRarity, Integer> rarityWeights) {
        if (rarityWeights == null) {
            return;
        }
        for (Map.Entry<TalentRarity, Integer> entry : rarityWeights.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue() < 0) {
                throw new IllegalArgumentException("Talent rarity weights must be non-null and non-negative");
            }
        }
    }

    private static List<Talent> validatePool(List<Talent> availableTalents) {
        if (availableTalents == null) {
            throw new IllegalArgumentException("availableTalents must not be null");
        }
        Set<String> seenIds = new HashSet<>();
        List<Talent> distinct = new ArrayList<>(availableTalents.size());
        for (Talent talent : availableTalents) {
            if (talent == null || talent.id() == null || talent.id().isBlank()) {
                throw new IllegalArgumentException("Talent pool must not contain null or blank-ID talents");
            }
            if (!seenIds.add(talent.id())) {
                throw new IllegalArgumentException("Talent pool contains duplicate talent ID: " + talent.id());
            }
            distinct.add(talent);
        }
        if (distinct.size() < OFFER_COUNT) {
            throw new IllegalArgumentException(
                "Talent pool must contain at least " + OFFER_COUNT + " distinct valid talents"
            );
        }
        return distinct;
    }
}

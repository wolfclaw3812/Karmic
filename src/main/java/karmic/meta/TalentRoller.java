package karmic.meta;

import karmic.engine.EngineContracts.Talent;
import karmic.engine.GameRandom;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class TalentRoller {
    public static final int OFFER_COUNT = 3;

    private TalentRoller() {}

    public static List<Talent> rollInitial(GameRandom random, List<Talent> availableTalents) {
        Objects.requireNonNull(random, "random must not be null");
        List<Talent> pool = validatePool(availableTalents);
        List<Talent> remaining = new ArrayList<>(pool);
        List<Talent> rolled = new ArrayList<>(OFFER_COUNT);
        for (int i = 0; i < OFFER_COUNT; i++) {
            int chosenIndex = random.nextInt(remaining.size());
            rolled.add(remaining.remove(chosenIndex));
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
        Objects.requireNonNull(random, "random must not be null");
        Objects.requireNonNull(currentOffers, "currentOffers must not be null");
        Objects.requireNonNull(lockedSlotIndices, "lockedSlotIndices must not be null");
        List<Talent> pool = validatePool(availableTalents);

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
                int chosenIndex = random.nextInt(remaining.size());
                result.add(remaining.remove(chosenIndex));
            }
        }
        return List.copyOf(result);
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

package karmic.meta;

import karmic.engine.EngineContracts.Element;
import karmic.engine.GameRandom;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class SpiritRootRoller {
    private SpiritRootRoller() {}

    public static int clampSpiritRoot(int value, int maxSpiritRoot) {
        int upper = Math.min(maxSpiritRoot, PreRunConfig.ABSOLUTE_MAX_SPIRIT_ROOT);
        if (upper < 0) {
            throw new IllegalArgumentException("maxSpiritRoot must be non-negative");
        }
        return Math.max(0, Math.min(upper, value));
    }

    public static int rollSingle(GameRandom random, int minSpiritRoot, int maxSpiritRoot) {
        Objects.requireNonNull(random, "random must not be null");
        validateBounds(minSpiritRoot, maxSpiritRoot);

        int halfMax = Math.floorDiv(maxSpiritRoot, 2);
        int lowEnd = Math.min(maxSpiritRoot, halfMax);
        int lowCount = Math.max(0, lowEnd - minSpiritRoot + 1);
        int highStart = Math.max(minSpiritRoot, halfMax + 1);
        int highCount = Math.max(0, maxSpiritRoot - highStart + 1);

        int totalWeight = lowCount * 2 + highCount;
        int roll = random.nextInt(totalWeight);
        int value = roll < lowCount * 2
            ? minSpiritRoot + (roll / 2)
            : highStart + (roll - lowCount * 2);
        return clampSpiritRoot(value, maxSpiritRoot);
    }

    public static Map<Element, Integer> rollAll(GameRandom random, int minSpiritRoot, int maxSpiritRoot) {
        Objects.requireNonNull(random, "random must not be null");
        validateBounds(minSpiritRoot, maxSpiritRoot);
        EnumMap<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element element : Element.values()) {
            roots.put(element, rollSingle(random, minSpiritRoot, maxSpiritRoot));
        }
        return Collections.unmodifiableMap(roots);
    }

    public static int rerollCost(int baseRootRerollCost, int lockedRootCount) {
        if (baseRootRerollCost < 0) {
            throw new IllegalArgumentException("baseRootRerollCost must be non-negative");
        }
        if (lockedRootCount < 0 || lockedRootCount >= Element.values().length) {
            throw new IllegalArgumentException(
                "lockedRootCount must be in 0.." + (Element.values().length - 1)
            );
        }
        return (int) Math.floor(baseRootRerollCost * (1.0 + 0.5 * lockedRootCount));
    }

    public static Map<Element, Integer> reroll(
        GameRandom random,
        Map<Element, Integer> currentRoots,
        Set<Element> lockedElements,
        int minSpiritRoot,
        int maxSpiritRoot
    ) {
        Objects.requireNonNull(random, "random must not be null");
        Objects.requireNonNull(currentRoots, "currentRoots must not be null");
        Objects.requireNonNull(lockedElements, "lockedElements must not be null");
        validateBounds(minSpiritRoot, maxSpiritRoot);

        if (lockedElements.size() >= Element.values().length) {
            throw new IllegalStateException("Cannot reroll Spirit Roots when all 5 roots are locked");
        }

        EnumMap<Element, Integer> updated = new EnumMap<>(Element.class);
        for (Element element : Element.values()) {
            if (lockedElements.contains(element)) {
                Integer existing = currentRoots.get(element);
                if (existing == null) {
                    throw new IllegalArgumentException("Missing locked Spirit Root value for " + element);
                }
                updated.put(element, clampSpiritRoot(existing, maxSpiritRoot));
            } else {
                updated.put(element, rollSingle(random, minSpiritRoot, maxSpiritRoot));
            }
        }
        return Collections.unmodifiableMap(updated);
    }

    private static void validateBounds(int minSpiritRoot, int maxSpiritRoot) {
        if (minSpiritRoot < 0) {
            throw new IllegalArgumentException("minSpiritRoot must be non-negative");
        }
        if (maxSpiritRoot < minSpiritRoot || maxSpiritRoot > PreRunConfig.ABSOLUTE_MAX_SPIRIT_ROOT) {
            throw new IllegalArgumentException(
                "maxSpiritRoot must be in [minSpiritRoot, " + PreRunConfig.ABSOLUTE_MAX_SPIRIT_ROOT + "]"
            );
        }
    }
}

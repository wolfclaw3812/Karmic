package karmic.combat;

import karmic.engine.EngineContracts.Element;
import karmic.engine.GameRandom;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Manages the five elemental Qi pools (capped independently at maxQiPerElement),
 * batch-stable Spirit Weighting draws with uniform fallback, spending, and end-of-turn discard.
 */
public final class QiPool {
    private static final Element[] ELEMENTS = Element.values();

    private final int maxQiPerElement;
    private final EnumMap<Element, Integer> pools = new EnumMap<>(Element.class);

    public QiPool(int maxQiPerElement) {
        if (maxQiPerElement < 1) {
            throw new IllegalArgumentException("maxQiPerElement must be at least 1");
        }
        this.maxQiPerElement = maxQiPerElement;
        for (Element element : ELEMENTS) {
            pools.put(element, 0);
        }
    }

    public int maxQiPerElement() {
        return maxQiPerElement;
    }

    public int amount(Element element) {
        Objects.requireNonNull(element, "element must not be null");
        return pools.get(element);
    }

    public int total() {
        int sum = 0;
        for (Element element : ELEMENTS) {
            sum += pools.get(element);
        }
        return sum;
    }

    public Map<Element, Integer> snapshot() {
        return Map.copyOf(pools);
    }

    public GainResult gain(Element element, int amount) {
        Objects.requireNonNull(element, "element must not be null");
        if (amount < 0) {
            throw new IllegalArgumentException("Qi gain amount must be non-negative: " + amount);
        }
        int before = pools.get(element);
        int after = (int) Math.min((long) maxQiPerElement, (long) before + amount);
        pools.put(element, after);
        return new GainResult(element, amount, after - before, after);
    }

    /**
     * Draws {@code count} Qi units sequentially using batch-stable Spirit Weighting.
     * Weights are computed once from {@code spiritRoots + weightModifiers} (clamped to >= 0) without mutating spiritRoots.
     * If all five weights are 0, falls back to uniform 20% (1/1/1/1/1) for the batch.
     */
    public DrawResult draw(
        int count,
        Map<Element, Integer> spiritRoots,
        Map<Element, Integer> weightModifiers,
        GameRandom random
    ) {
        Objects.requireNonNull(spiritRoots, "spiritRoots must not be null");
        Objects.requireNonNull(weightModifiers, "weightModifiers must not be null");
        Objects.requireNonNull(random, "random must not be null");
        if (count < 0) {
            throw new IllegalArgumentException("Qi draw count must be non-negative: " + count);
        }
        if (count == 0) {
            return new DrawResult(List.of(), Map.of(), List.of());
        }

        long[] weights = new long[ELEMENTS.length];
        long totalWeight = 0;
        for (int i = 0; i < ELEMENTS.length; i++) {
            Element element = ELEMENTS[i];
            long w = (long) spiritRoots.getOrDefault(element, 0) + weightModifiers.getOrDefault(element, 0);
            if (w < 0) {
                w = 0;
            }
            weights[i] = w;
            totalWeight += w;
        }
        if (totalWeight == 0) {
            for (int i = 0; i < ELEMENTS.length; i++) {
                weights[i] = 1;
            }
            totalWeight = ELEMENTS.length;
        }

        List<Element> sequence = new ArrayList<>(count);
        EnumMap<Element, Integer> drawnCounts = new EnumMap<>(Element.class);
        List<GainResult> gains = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Element chosen = sampleElement(weights, totalWeight, random);
            sequence.add(chosen);
            drawnCounts.merge(chosen, 1, Integer::sum);
            gains.add(gain(chosen, 1));
        }
        return new DrawResult(List.copyOf(sequence), Map.copyOf(drawnCounts), List.copyOf(gains));
    }

    private static Element sampleElement(long[] weights, long totalWeight, GameRandom random) {
        long roll = random.nextLong(totalWeight);
        long cumulative = 0;
        for (int i = 0; i < ELEMENTS.length; i++) {
            cumulative += weights[i];
            if (roll < cumulative) {
                return ELEMENTS[i];
            }
        }
        return ELEMENTS[ELEMENTS.length - 1];
    }

    public boolean canAfford(int genericCost, Map<Element, Integer> elementalCost) {
        if (genericCost < 0) {
            throw new IllegalArgumentException("genericCost must be non-negative");
        }
        int requiredElementalTotal = 0;
        if (elementalCost != null) {
            for (Map.Entry<Element, Integer> entry : elementalCost.entrySet()) {
                int required = entry.getValue();
                if (required < 0) {
                    throw new IllegalArgumentException("Elemental cost must be non-negative");
                }
                if (pools.get(entry.getKey()) < required) {
                    return false;
                }
                requiredElementalTotal += required;
            }
        }
        return total() >= requiredElementalTotal + genericCost;
    }

    /**
     * Spends explicit elemental costs first, then generic cost from explicit payment (if provided)
     * or deterministically across elements in enum order.
     */
    public Map<Element, Integer> spend(
        int genericCost,
        Map<Element, Integer> elementalCost,
        Map<Element, Integer> explicitGenericPayment
    ) {
        if (!canAfford(genericCost, elementalCost)) {
            throw new IllegalStateException("Insufficient Qi to pay cost");
        }
        EnumMap<Element, Integer> spent = new EnumMap<>(Element.class);
        if (elementalCost != null) {
            for (Map.Entry<Element, Integer> entry : elementalCost.entrySet()) {
                int req = entry.getValue();
                if (req > 0) {
                    Element element = entry.getKey();
                    pools.put(element, pools.get(element) - req);
                    spent.merge(element, req, Integer::sum);
                }
            }
        }
        if (genericCost > 0) {
            if (explicitGenericPayment != null) {
                int providedTotal = 0;
                for (Map.Entry<Element, Integer> entry : explicitGenericPayment.entrySet()) {
                    int amt = entry.getValue();
                    if (amt < 0) {
                        throw new IllegalArgumentException("Payment amount must be non-negative");
                    }
                    if (pools.get(entry.getKey()) < amt) {
                        throw new IllegalArgumentException("Insufficient " + entry.getKey() + " Qi for payment");
                    }
                    providedTotal += amt;
                }
                if (providedTotal != genericCost) {
                    throw new IllegalArgumentException(
                        "Explicit generic Qi payment total (" + providedTotal + ") does not match cost (" + genericCost + ")"
                    );
                }
                for (Map.Entry<Element, Integer> entry : explicitGenericPayment.entrySet()) {
                    int amt = entry.getValue();
                    if (amt > 0) {
                        Element element = entry.getKey();
                        pools.put(element, pools.get(element) - amt);
                        spent.merge(element, amt, Integer::sum);
                    }
                }
            } else {
                int remaining = genericCost;
                for (Element element : ELEMENTS) {
                    if (remaining == 0) {
                        break;
                    }
                    int available = pools.get(element);
                    int take = Math.min(available, remaining);
                    if (take > 0) {
                        pools.put(element, available - take);
                        spent.merge(element, take, Integer::sum);
                        remaining -= take;
                    }
                }
            }
        }
        return Map.copyOf(spent);
    }

    /**
     * Discards all unspent Qi except for elements contained in {@code preservedElements}.
     *
     * @return map of discarded Qi amounts by element (only non-zero entries)
     */
    public Map<Element, Integer> discardExcept(Set<Element> preservedElements) {
        Objects.requireNonNull(preservedElements, "preservedElements must not be null");
        EnumMap<Element, Integer> discarded = new EnumMap<>(Element.class);
        for (Element element : ELEMENTS) {
            if (!preservedElements.contains(element)) {
                int current = pools.get(element);
                if (current > 0) {
                    pools.put(element, 0);
                    discarded.put(element, current);
                }
            }
        }
        return Map.copyOf(discarded);
    }

    public record GainResult(Element element, int attemptedAmount, int actualAdded, int newTotal) {}

    public record DrawResult(
        List<Element> drawSequence,
        Map<Element, Integer> drawnCounts,
        List<GainResult> gains
    ) {}
}

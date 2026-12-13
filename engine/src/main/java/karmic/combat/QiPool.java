package karmic.combat;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.QiCostTerm.AnyCost;
import karmic.engine.EngineContracts.QiCostTerm.ElementCost;
import karmic.engine.EngineContracts.QiCostTerm.SingleElementCost;
import karmic.engine.GameRandom;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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

    /**
     * Returns true if and only if the current Qi pools admit a valid simultaneous assignment
     * satisfying all {@link QiCostTerm} entries (respecting distinctness of multiple
     * {@code SINGLE_ELEMENT} terms and {@code excludeElements}).
     */
    public boolean canAfford(List<QiCostTerm> cost) {
        Objects.requireNonNull(cost, "cost must not be null");
        return findValidPayment(cost).isPresent();
    }

    /**
     * Finds a deterministic valid Qi payment satisfying {@code cost} from the current pools,
     * or empty if the cost is not affordable.
     */
    public Optional<Map<Element, Integer>> findValidPayment(List<QiCostTerm> cost) {
        Objects.requireNonNull(cost, "cost must not be null");
        if (cost.isEmpty()) {
            return Optional.of(Map.of());
        }
        int[] available = currentPoolArray();
        return solvePayment(cost, available);
    }

    /**
     * Returns true if the current Qi pools can simultaneously satisfy a sequence of independent
     * ability costs (such as a multi-card enemy combo), enforcing {@code SINGLE_ELEMENT}
     * distinctness within each ability while allowing reuse across separate abilities.
     */
    public boolean canAffordSequence(List<List<QiCostTerm>> stepCosts) {
        return findSequencePayments(stepCosts).isPresent();
    }

    /**
     * Computes a deterministic per-step Qi payment plan for a sequence of abilities so that
     * spending earlier steps never starves specific element requirements of later steps.
     */
    public Optional<List<Map<Element, Integer>>> findSequencePayments(List<List<QiCostTerm>> stepCosts) {
        Objects.requireNonNull(stepCosts, "stepCosts must not be null");
        if (stepCosts.isEmpty()) {
            return Optional.of(List.of());
        }
        int stepCount = stepCosts.size();
        int[] available = currentPoolArray();
        int[][] stepFixed = new int[stepCount][ELEMENTS.length];
        List<List<SingleElementCost>> stepSingles = new ArrayList<>(stepCount);
        long[] stepAny = new long[stepCount];
        long totalAny = 0;

        for (int s = 0; s < stepCount; s++) {
            List<QiCostTerm> cost = Objects.requireNonNull(stepCosts.get(s), "step cost must not be null");
            List<SingleElementCost> singles = new ArrayList<>();
            for (QiCostTerm term : cost) {
                if (term instanceof ElementCost ec) {
                    stepFixed[s][ec.element().ordinal()] += ec.amount();
                } else if (term instanceof SingleElementCost sc) {
                    singles.add(sc);
                } else if (term instanceof AnyCost ac) {
                    stepAny[s] += ac.amount();
                    totalAny += ac.amount();
                }
            }
            if (singles.size() > ELEMENTS.length) {
                return Optional.empty();
            }
            stepSingles.add(singles);
        }

        int[] remaining = available.clone();
        for (int s = 0; s < stepCount; s++) {
            for (int e = 0; e < ELEMENTS.length; e++) {
                if (remaining[e] < stepFixed[s][e]) {
                    return Optional.empty();
                }
                remaining[e] -= stepFixed[s][e];
            }
        }

        int[][] singleAssignments = new int[stepCount][];
        for (int s = 0; s < stepCount; s++) {
            singleAssignments[s] = new int[stepSingles.get(s).size()];
        }

        if (!assignSequenceSingles(stepSingles, 0, 0, remaining, new boolean[ELEMENTS.length], singleAssignments)) {
            return Optional.empty();
        }

        long totalRemaining = 0;
        for (int r : remaining) {
            totalRemaining += r;
        }
        if (totalRemaining < totalAny) {
            return Optional.empty();
        }

        List<Map<Element, Integer>> payments = new ArrayList<>(stepCount);
        for (int s = 0; s < stepCount; s++) {
            int[] spent = stepFixed[s].clone();
            List<SingleElementCost> singles = stepSingles.get(s);
            for (int i = 0; i < singles.size(); i++) {
                spent[singleAssignments[s][i]] += singles.get(i).amount();
            }
            long anyLeft = stepAny[s];
            for (int e = 0; e < ELEMENTS.length && anyLeft > 0; e++) {
                int take = (int) Math.min(remaining[e], anyLeft);
                if (take > 0) {
                    spent[e] += take;
                    remaining[e] -= take;
                    anyLeft -= take;
                }
            }
            EnumMap<Element, Integer> payment = new EnumMap<>(Element.class);
            for (int e = 0; e < ELEMENTS.length; e++) {
                if (spent[e] > 0) {
                    payment.put(ELEMENTS[e], spent[e]);
                }
            }
            payments.add(Map.copyOf(payment));
        }
        return Optional.of(List.copyOf(payments));
    }

    private static boolean assignSequenceSingles(
        List<List<SingleElementCost>> stepSingles,
        int stepIndex,
        int termIndex,
        int[] remaining,
        boolean[] usedInCurrentStep,
        int[][] assignments
    ) {
        while (stepIndex < stepSingles.size() && termIndex >= stepSingles.get(stepIndex).size()) {
            stepIndex++;
            termIndex = 0;
            usedInCurrentStep = new boolean[ELEMENTS.length];
        }
        if (stepIndex >= stepSingles.size()) {
            return true;
        }
        SingleElementCost term = stepSingles.get(stepIndex).get(termIndex);
        for (int e = 0; e < ELEMENTS.length; e++) {
            if (usedInCurrentStep[e] || term.excludeElements().contains(ELEMENTS[e])) {
                continue;
            }
            if (remaining[e] >= term.amount()) {
                remaining[e] -= term.amount();
                usedInCurrentStep[e] = true;
                assignments[stepIndex][termIndex] = e;
                if (assignSequenceSingles(stepSingles, stepIndex, termIndex + 1, remaining, usedInCurrentStep, assignments)) {
                    return true;
                }
                remaining[e] += term.amount();
                usedInCurrentStep[e] = false;
            }
        }
        return false;
    }

    /**
     * Returns true if {@code chosenPayment} does not exceed stored Qi in any pool, has the exact
     * total amount required by {@code cost}, and admits a valid simultaneous assignment for all terms.
     */
    public boolean isValidPayment(List<QiCostTerm> cost, Map<Element, Integer> chosenPayment) {
        Objects.requireNonNull(cost, "cost must not be null");
        Objects.requireNonNull(chosenPayment, "chosenPayment must not be null");
        int[] paymentArray = new int[ELEMENTS.length];
        long providedTotal = 0;
        for (Map.Entry<Element, Integer> entry : chosenPayment.entrySet()) {
            int amt = entry.getValue();
            if (amt < 0) {
                return false;
            }
            Element element = entry.getKey();
            if (pools.get(element) < amt) {
                return false;
            }
            paymentArray[element.ordinal()] = amt;
            providedTotal += amt;
        }
        long requiredTotal = 0;
        for (QiCostTerm term : cost) {
            requiredTotal += term.amount();
        }
        if (providedTotal != requiredTotal) {
            return false;
        }
        if (cost.isEmpty()) {
            return true;
        }
        return solvePayment(cost, paymentArray).isPresent();
    }

    /**
     * Spends Qi satisfying {@code cost}. If {@code chosenPayment} is provided, validates that it
     * satisfies all cost terms simultaneously and deducts that exact payment; otherwise computes
     * and deducts a deterministic valid payment.
     */
    public Map<Element, Integer> spend(List<QiCostTerm> cost, Map<Element, Integer> chosenPayment) {
        Objects.requireNonNull(cost, "cost must not be null");
        if (cost.isEmpty()) {
            if (chosenPayment != null && !isValidPayment(cost, chosenPayment)) {
                throw new IllegalArgumentException("Non-empty payment provided for 0-cost ability");
            }
            return Map.of();
        }
        Map<Element, Integer> toSpend;
        if (chosenPayment != null) {
            if (!isValidPayment(cost, chosenPayment)) {
                throw new IllegalArgumentException("Chosen Qi payment does not satisfy ability cost terms");
            }
            EnumMap<Element, Integer> normalized = new EnumMap<>(Element.class);
            for (Map.Entry<Element, Integer> entry : chosenPayment.entrySet()) {
                if (entry.getValue() > 0) {
                    normalized.put(entry.getKey(), entry.getValue());
                }
            }
            toSpend = Map.copyOf(normalized);
        } else {
            toSpend = findValidPayment(cost)
                .orElseThrow(() -> new IllegalStateException("Insufficient Qi to pay ability cost"));
        }
        for (Map.Entry<Element, Integer> entry : toSpend.entrySet()) {
            Element element = entry.getKey();
            pools.put(element, pools.get(element) - entry.getValue());
        }
        return toSpend;
    }

    private int[] currentPoolArray() {
        int[] available = new int[ELEMENTS.length];
        for (int i = 0; i < ELEMENTS.length; i++) {
            available[i] = pools.get(ELEMENTS[i]);
        }
        return available;
    }

    private static Optional<Map<Element, Integer>> solvePayment(List<QiCostTerm> cost, int[] available) {
        int[] fixed = new int[ELEMENTS.length];
        List<SingleElementCost> singleTerms = new ArrayList<>();
        long anyTotal = 0;
        long totalSingle = 0;

        for (QiCostTerm term : cost) {
            if (term instanceof ElementCost ec) {
                fixed[ec.element().ordinal()] += ec.amount();
            } else if (term instanceof SingleElementCost sc) {
                singleTerms.add(sc);
                totalSingle += sc.amount();
            } else if (term instanceof AnyCost ac) {
                anyTotal += ac.amount();
            }
        }

        if (singleTerms.size() > ELEMENTS.length) {
            return Optional.empty();
        }

        int[] remaining = new int[ELEMENTS.length];
        long totalRemaining = 0;
        for (int i = 0; i < ELEMENTS.length; i++) {
            if (available[i] < fixed[i]) {
                return Optional.empty();
            }
            remaining[i] = available[i] - fixed[i];
            totalRemaining += remaining[i];
        }

        if (totalRemaining < totalSingle + anyTotal) {
            return Optional.empty();
        }

        int[] singleAssignments = new int[singleTerms.size()];
        boolean[] usedBySingle = new boolean[ELEMENTS.length];
        if (!assignSingleTerms(singleTerms, 0, remaining, usedBySingle, singleAssignments)) {
            return Optional.empty();
        }

        // Build concrete payment map: fixed + singleAssignments + deterministic ANY allocation from remaining.
        int[] spent = fixed.clone();
        for (int i = 0; i < singleTerms.size(); i++) {
            spent[singleAssignments[i]] += singleTerms.get(i).amount();
        }
        long anyLeft = anyTotal;
        for (int i = 0; i < ELEMENTS.length && anyLeft > 0; i++) {
            int take = (int) Math.min(remaining[i], anyLeft);
            if (take > 0) {
                spent[i] += take;
                remaining[i] -= take;
                anyLeft -= take;
            }
        }
        if (anyLeft > 0) {
            return Optional.empty();
        }

        EnumMap<Element, Integer> payment = new EnumMap<>(Element.class);
        for (int i = 0; i < ELEMENTS.length; i++) {
            if (spent[i] > 0) {
                payment.put(ELEMENTS[i], spent[i]);
            }
        }
        return Optional.of(Map.copyOf(payment));
    }

    private static boolean assignSingleTerms(
        List<SingleElementCost> terms,
        int index,
        int[] remaining,
        boolean[] usedBySingle,
        int[] assignments
    ) {
        if (index == terms.size()) {
            return true;
        }
        SingleElementCost term = terms.get(index);
        for (int e = 0; e < ELEMENTS.length; e++) {
            if (usedBySingle[e] || term.excludeElements().contains(ELEMENTS[e])) {
                continue;
            }
            if (remaining[e] >= term.amount()) {
                usedBySingle[e] = true;
                remaining[e] -= term.amount();
                assignments[index] = e;
                if (assignSingleTerms(terms, index + 1, remaining, usedBySingle, assignments)) {
                    return true;
                }
                remaining[e] += term.amount();
                usedBySingle[e] = false;
            }
        }
        return false;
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

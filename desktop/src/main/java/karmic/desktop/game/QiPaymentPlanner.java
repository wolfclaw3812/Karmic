package karmic.desktop.game;

import karmic.combat.QiPool;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.QiCostTerm.AnyCost;
import karmic.engine.EngineContracts.QiCostTerm.ElementCost;
import karmic.engine.EngineContracts.QiCostTerm.SingleElementCost;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Builds the selected-Qi tray for an ability: auto-picks the most plentiful Qi for flexible
 * ({@code ANY} / {@code SINGLE_ELEMENT}) terms, and lets the player move single Qi units between the
 * stored pool and the tray, validating the result against the engine's payment rules.
 */
public final class QiPaymentPlanner {
    /** Wu Xing creation-cycle display order (metal → water → wood → fire → earth). */
    public static final List<Element> DISPLAY_ORDER = List.of(
        Element.METAL, Element.WATER, Element.WOOD, Element.FIRE, Element.EARTH
    );

    private final List<QiCostTerm> cost;
    private final Map<Element, Integer> stored;
    private final int maxQiPerElement;
    private final EnumMap<Element, Integer> selected = new EnumMap<>(Element.class);

    public QiPaymentPlanner(List<QiCostTerm> cost, Map<Element, Integer> stored, int maxQiPerElement) {
        this.cost = List.copyOf(cost);
        this.stored = Map.copyOf(stored);
        this.maxQiPerElement = maxQiPerElement;
        autoPick().ifPresent(selected::putAll);
    }

    public Map<Element, Integer> selected() {
        return Map.copyOf(selected);
    }

    public int selectedAmount(Element element) {
        return selected.getOrDefault(element, 0);
    }

    /** Qi still in the pool (stored minus selected). */
    public int remaining(Element element) {
        return stored.getOrDefault(element, 0) - selectedAmount(element);
    }

    public boolean canAdd(Element element) {
        return remaining(element) > 0 && !isValid();
    }

    public boolean add(Element element) {
        if (!canAdd(element)) {
            return false;
        }
        selected.merge(element, 1, Integer::sum);
        return true;
    }

    public boolean remove(Element element) {
        int current = selectedAmount(element);
        if (current <= 0) {
            return false;
        }
        if (current == 1) {
            selected.remove(element);
        } else {
            selected.put(element, current - 1);
        }
        return true;
    }

    public boolean isValid() {
        QiPool pool = new QiPool(Math.max(1, maxQiPerElement));
        for (Map.Entry<Element, Integer> entry : stored.entrySet()) {
            pool.gain(entry.getKey(), entry.getValue());
        }
        return pool.isValidPayment(cost, selected);
    }

    /** Auto-selection used when an ability is first chosen; empty when the cost is unaffordable. */
    Optional<Map<Element, Integer>> autoPick() {
        EnumMap<Element, Integer> left = new EnumMap<>(Element.class);
        for (Element element : Element.values()) {
            left.put(element, stored.getOrDefault(element, 0));
        }
        EnumMap<Element, Integer> payment = new EnumMap<>(Element.class);
        for (QiCostTerm term : cost) {
            if (term instanceof ElementCost fixed) {
                if (!take(left, payment, fixed.element(), fixed.amount())) {
                    return Optional.empty();
                }
            }
        }
        Set<Element> usedBySingle = EnumSet.noneOf(Element.class);
        for (QiCostTerm term : cost) {
            if (term instanceof SingleElementCost single) {
                Element best = null;
                for (Element element : DISPLAY_ORDER) {
                    if (usedBySingle.contains(element) || single.excludeElements().contains(element)) {
                        continue;
                    }
                    if (left.get(element) >= single.amount() && (best == null || left.get(element) > left.get(best))) {
                        best = element;
                    }
                }
                if (best == null) {
                    return Optional.empty();
                }
                usedBySingle.add(best);
                take(left, payment, best, single.amount());
            }
        }
        for (QiCostTerm term : cost) {
            if (term instanceof AnyCost any) {
                for (int i = 0; i < any.amount(); i++) {
                    Element best = null;
                    for (Element element : DISPLAY_ORDER) {
                        if (left.get(element) > 0 && (best == null || left.get(element) > left.get(best))) {
                            best = element;
                        }
                    }
                    if (best == null) {
                        return Optional.empty();
                    }
                    take(left, payment, best, 1);
                }
            }
        }
        return Optional.of(Map.copyOf(payment));
    }

    private static boolean take(
        Map<Element, Integer> left, Map<Element, Integer> payment, Element element, int amount
    ) {
        if (left.get(element) < amount) {
            return false;
        }
        left.put(element, left.get(element) - amount);
        payment.merge(element, amount, Integer::sum);
        return true;
    }
}

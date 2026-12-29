package karmic.meta;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.UpgradeAndModifierDefinition;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Built-in pre-run upgrade effects applied to {@link RunInitializationContext}
 * before Floor 1, Node 1.
 */
public final class PreRunUpgradeEffects {
    public static final String ADD_MAX_HP = "add_max_hp";
    public static final String ADD_SPEED = "add_speed";
    public static final String ADD_SPIRIT_ROOT = "add_spirit_root";
    public static final String ADD_ALL_SPIRIT_ROOTS = "add_all_spirit_roots";
    public static final String ADD_HIGHEST_SPIRIT_ROOT = "add_highest_spirit_root";
    public static final String ADD_CULTIVATION_POINTS = "add_cultivation_points";
    public static final String ADD_ACTIVE_ABILITY = "add_active_ability";
    public static final String ADD_PASSIVE_ABILITY = "add_passive_ability";
    public static final String REDUCE_ROOT_REROLL_BASE_COST = "reduce_root_reroll_base_cost";
    public static final String REDUCE_TALENT_REROLL_BASE_COST = "reduce_talent_reroll_base_cost";
    public static final String KARMA_REWARD_PERCENT = "karma_reward_percent";

    private PreRunUpgradeEffects() {}

    public static List<UpgradeAndModifierDefinition> all() {
        return List.of(
            effect(ADD_MAX_HP, (context, params) -> context.addMaxHp(requireInt(ADD_MAX_HP, params, "amount"))),
            effect(ADD_SPEED, (context, params) -> context.addSpeed(requireDouble(ADD_SPEED, params, "amount"))),
            effect(ADD_SPIRIT_ROOT, (context, params) -> {
                Element element = requireElement(ADD_SPIRIT_ROOT, params, "element");
                int amount = requireInt(ADD_SPIRIT_ROOT, params, "amount");
                context.addSpiritRoot(element, amount);
            }),
            effect(ADD_ALL_SPIRIT_ROOTS, (context, params) -> {
                int amount = requireInt(ADD_ALL_SPIRIT_ROOTS, params, "amount");
                for (Element element : Element.values()) {
                    context.addSpiritRoot(element, amount);
                }
            }),
            effect(ADD_HIGHEST_SPIRIT_ROOT, (context, params) -> {
                int amount = requireInt(ADD_HIGHEST_SPIRIT_ROOT, params, "amount");
                context.addSpiritRoot(highestSpiritRoot(context.spiritRoots()), amount);
            }),
            effect(ADD_CULTIVATION_POINTS, (context, params) ->
                context.addCultivationPoints(requireInt(ADD_CULTIVATION_POINTS, params, "amount"))
            ),
            effect(ADD_ACTIVE_ABILITY, (context, params) ->
                context.addActiveAbility(requireString(ADD_ACTIVE_ABILITY, params, "abilityId"))
            ),
            effect(ADD_PASSIVE_ABILITY, (context, params) ->
                context.addPassiveAbility(requireString(ADD_PASSIVE_ABILITY, params, "abilityId"))
            ),
            effect(REDUCE_ROOT_REROLL_BASE_COST, (context, params) ->
                requireInt(REDUCE_ROOT_REROLL_BASE_COST, params, "amount")
            ),
            effect(REDUCE_TALENT_REROLL_BASE_COST, (context, params) ->
                requireInt(REDUCE_TALENT_REROLL_BASE_COST, params, "amount")
            ),
            effect(KARMA_REWARD_PERCENT, (context, params) ->
                requireNonNegativeDouble(KARMA_REWARD_PERCENT, params, "percent")
            )
        );
    }

    /**
     * Computes the effective base Spirit Root reroll cost after applying all owned
     * {@link #REDUCE_ROOT_REROLL_BASE_COST} upgrades, clamped at 0.
     */
    public static int effectiveBaseRootRerollCost(int baseRootRerollCost, MetaProgressionState meta) {
        return effectiveReducedBaseCost(baseRootRerollCost, REDUCE_ROOT_REROLL_BASE_COST, "baseRootRerollCost", meta);
    }

    /**
     * Computes the effective base Talent reroll cost after applying all owned
     * {@link #REDUCE_TALENT_REROLL_BASE_COST} upgrades, clamped at 0.
     */
    public static int effectiveBaseTalentRerollCost(int baseTalentRerollCost, MetaProgressionState meta) {
        return effectiveReducedBaseCost(baseTalentRerollCost, REDUCE_TALENT_REROLL_BASE_COST, "baseTalentRerollCost", meta);
    }

    private static int effectiveReducedBaseCost(
        int baseCost,
        String effectId,
        String paramName,
        MetaProgressionState meta
    ) {
        if (baseCost < 0) {
            throw new IllegalArgumentException(paramName + " must be non-negative");
        }
        int reduction = 0;
        if (meta != null) {
            for (PermanentUpgradeNode upgrade : meta.activeOwnedUpgradesInOrder()) {
                for (UpgradeEffectInvocation invocation : upgrade.effects()) {
                    if (effectId.equals(invocation.effectId())) {
                        reduction += requireInt(effectId, invocation.params(), "amount");
                    }
                }
            }
        }
        return Math.max(0, baseCost - reduction);
    }

    /**
     * Computes the multiplicative Karma & Destiny Point multiplier from all active
     * difficulty modifiers carrying {@link #KARMA_REWARD_PERCENT} effects.
     * Multiple active modifiers stack multiplicatively (e.g., 1.2x, 1.44x, 1.728x).
     */
    public static double difficultyModifierKarmaMultiplier(
        Set<String> activeDifficultyModifierIds,
        UpgradeTree upgradeTree
    ) {
        if (activeDifficultyModifierIds == null || activeDifficultyModifierIds.isEmpty() || upgradeTree == null) {
            return 1.0;
        }
        double multiplier = 1.0;
        for (DifficultyModifierNode modifier : upgradeTree.difficultyModifiers()) {
            if (!activeDifficultyModifierIds.contains(modifier.id())) {
                continue;
            }
            for (UpgradeEffectInvocation invocation : modifier.effects()) {
                if (KARMA_REWARD_PERCENT.equals(invocation.effectId())) {
                    double percent = requireNonNegativeDouble(KARMA_REWARD_PERCENT, invocation.params(), "percent");
                    multiplier *= (1.0 + percent);
                }
            }
        }
        return multiplier;
    }

    private static double requireNonNegativeDouble(String effectId, Map<String, Object> params, String key) {
        double value = requireDouble(effectId, params, key);
        if (value < 0.0) {
            throw new IllegalArgumentException(
                "Upgrade effect '" + effectId + "' requires non-negative parameter '" + key + "'"
            );
        }
        return value;
    }

    /**
     * Returns the element with the highest Spirit Root value, breaking ties by
     * choosing the first element in {@link Element#values()} order.
     */
    public static Element highestSpiritRoot(Map<Element, Integer> spiritRoots) {
        Element best = Element.values()[0];
        int bestValue = spiritRoots == null ? 0 : spiritRoots.getOrDefault(best, 0);
        for (Element element : Element.values()) {
            int value = spiritRoots == null ? 0 : spiritRoots.getOrDefault(element, 0);
            if (value > bestValue) {
                bestValue = value;
                best = element;
            }
        }
        return best;
    }

    @FunctionalInterface
    private interface ParameterizedEffect {
        void apply(RunInitializationContext context, Map<String, Object> params);
    }

    private static ExecutableUpgradeEffect effect(String id, ParameterizedEffect handler) {
        return new ExecutableUpgradeEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void apply(RunInitializationContext context) {
                handler.apply(context, Map.of());
            }

            @Override
            public void apply(RunInitializationContext context, Map<String, Object> params) {
                handler.apply(context, params == null ? Map.of() : params);
            }
        };
    }

    private static int requireInt(String effectId, Map<String, Object> params, String key) {
        Object raw = params.get(key);
        if (raw instanceof Integer value) {
            return value;
        }
        if (raw instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue())) {
            double val = number.doubleValue();
            if (val >= Integer.MIN_VALUE && val <= Integer.MAX_VALUE) {
                return (int) val;
            }
        }
        throw new IllegalArgumentException(
            "Upgrade effect '" + effectId + "' requires integer parameter '" + key + "'"
        );
    }

    private static double requireDouble(String effectId, Map<String, Object> params, String key) {
        Object raw = params.get(key);
        if (raw instanceof Number number && Double.isFinite(number.doubleValue())) {
            return number.doubleValue();
        }
        throw new IllegalArgumentException(
            "Upgrade effect '" + effectId + "' requires finite numeric parameter '" + key + "'"
        );
    }

    private static String requireString(String effectId, Map<String, Object> params, String key) {
        Object raw = params.get(key);
        if (raw instanceof String value && !value.isBlank()) {
            return value.trim();
        }
        throw new IllegalArgumentException(
            "Upgrade effect '" + effectId + "' requires non-blank string parameter '" + key + "'"
        );
    }

    private static Element requireElement(String effectId, Map<String, Object> params, String key) {
        String raw = requireString(effectId, params, key);
        try {
            return Element.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                "Upgrade effect '" + effectId + "' has invalid element '" + raw + "'"
            );
        }
    }
}

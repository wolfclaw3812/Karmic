package karmic.meta;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.RunStartEffectDefinition;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Built-in parameterized pre-run Talent effects applied to {@link RunInitializationContext}
 * during Step 2 of {@link PreRunInitializer}.
 */
public final class BuiltInRunStartEffects {
    public static final String ADD_MAX_HP = "add_max_hp";
    public static final String ADD_SPEED = "add_speed";
    public static final String ADD_SPIRIT_ROOT = "add_spirit_root";
    public static final String ADD_ALL_SPIRIT_ROOTS = "add_all_spirit_roots";
    public static final String ADD_HIGHEST_SPIRIT_ROOT = "add_highest_spirit_root";
    public static final String ADD_LOWEST_SPIRIT_ROOT = "add_lowest_spirit_root";
    public static final String ADD_CULTIVATION_POINTS = "add_cultivation_points";
    public static final String ADD_PASSIVE_SLOTS = "add_passive_slots";
    public static final String ADD_PASSIVE_ABILITY = "add_passive_ability";
    public static final String GRANT_ABILITY_REWARD = "grant_ability_reward";

    private BuiltInRunStartEffects() {}

    public static List<RunStartEffectDefinition> all() {
        return List.of(
            effect(
                ADD_MAX_HP,
                params -> validateNonZeroIntParam(params, "amount", Set.of("amount")),
                (context, params) -> context.addMaxHp(requireNonZeroInt(ADD_MAX_HP, params, "amount"))
            ),
            effect(
                ADD_SPEED,
                params -> validateNonZeroNumberParam(params, "amount", Set.of("amount")),
                (context, params) -> context.addSpeed(requireNonZeroDouble(ADD_SPEED, params, "amount"))
            ),
            effect(
                ADD_SPIRIT_ROOT,
                params -> {
                    String extra = checkAllowedKeys(params, Set.of("element", "amount"));
                    if (extra != null) {
                        return extra;
                    }
                    String elemIssue = validateElementParam(params, "element");
                    if (elemIssue != null) {
                        return elemIssue;
                    }
                    return validateNonZeroIntParam(params, "amount", Set.of("element", "amount"));
                },
                (context, params) -> {
                    Element element = requireElement(ADD_SPIRIT_ROOT, params, "element");
                    int amount = requireNonZeroInt(ADD_SPIRIT_ROOT, params, "amount");
                    context.addSpiritRoot(element, amount);
                }
            ),
            effect(
                ADD_ALL_SPIRIT_ROOTS,
                params -> validateNonZeroIntParam(params, "amount", Set.of("amount")),
                (context, params) -> {
                    int amount = requireNonZeroInt(ADD_ALL_SPIRIT_ROOTS, params, "amount");
                    for (Element element : Element.values()) {
                        context.addSpiritRoot(element, amount);
                    }
                }
            ),
            effect(
                ADD_HIGHEST_SPIRIT_ROOT,
                params -> validateNonZeroIntParam(params, "amount", Set.of("amount")),
                (context, params) -> {
                    int amount = requireNonZeroInt(ADD_HIGHEST_SPIRIT_ROOT, params, "amount");
                    context.addSpiritRoot(PreRunUpgradeEffects.highestSpiritRoot(context.spiritRoots()), amount);
                }
            ),
            effect(
                ADD_LOWEST_SPIRIT_ROOT,
                params -> validateNonZeroIntParam(params, "amount", Set.of("amount")),
                (context, params) -> {
                    int amount = requireNonZeroInt(ADD_LOWEST_SPIRIT_ROOT, params, "amount");
                    context.addSpiritRoot(lowestSpiritRoot(context.spiritRoots()), amount);
                }
            ),
            effect(
                ADD_CULTIVATION_POINTS,
                params -> validatePositiveIntParam(params, "amount", Set.of("amount")),
                (context, params) ->
                    context.addCultivationPoints(requirePositiveInt(ADD_CULTIVATION_POINTS, params, "amount"))
            ),
            effect(
                ADD_PASSIVE_SLOTS,
                params -> validatePositiveIntParam(params, "amount", Set.of("amount")),
                (context, params) ->
                    context.addPassiveSlots(requirePositiveInt(ADD_PASSIVE_SLOTS, params, "amount"))
            ),
            effect(
                ADD_PASSIVE_ABILITY,
                params -> validateNonBlankStringParam(params, "abilityId", Set.of("abilityId")),
                (context, params) -> {
                    String abilityId = requireString(ADD_PASSIVE_ABILITY, params, "abilityId");
                    if (context.passiveAbilityIds().contains(abilityId)) {
                        return;
                    }
                    if (context.passiveAbilityIds().size() < context.realm().passiveSlots()) {
                        context.addPassiveAbility(abilityId);
                    } else {
                        context.queueStartingReward(abilityId);
                    }
                }
            ),
            effect(
                GRANT_ABILITY_REWARD,
                params -> validateNonBlankStringParam(params, "abilityId", Set.of("abilityId")),
                (context, params) ->
                    context.queueStartingReward(requireString(GRANT_ABILITY_REWARD, params, "abilityId"))
            )
        );
    }

    /**
     * Returns the element with the lowest Spirit Root value, breaking ties by
     * choosing the first element in {@link Element#values()} order.
     */
    public static Element lowestSpiritRoot(Map<Element, Integer> spiritRoots) {
        Element lowest = Element.values()[0];
        int lowestValue = spiritRoots == null ? 0 : spiritRoots.getOrDefault(lowest, 0);
        for (Element element : Element.values()) {
            int value = spiritRoots == null ? 0 : spiritRoots.getOrDefault(element, 0);
            if (value < lowestValue) {
                lowestValue = value;
                lowest = element;
            }
        }
        return lowest;
    }

    @FunctionalInterface
    private interface ParameterizedEffect {
        void apply(RunInitializationContext context, Map<String, Object> params);
    }

    private static ExecutableRunStartEffect effect(
        String id,
        Function<Map<String, Object>, String> validator,
        ParameterizedEffect handler
    ) {
        return new ExecutableRunStartEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String validateParams(Map<String, Object> params) {
                return validator.apply(params == null ? Map.of() : params);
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

    private static String checkAllowedKeys(Map<String, Object> params, Set<String> allowedKeys) {
        for (String key : params.keySet()) {
            if (!allowedKeys.contains(key)) {
                return "unexpected parameter '" + key + "'";
            }
        }
        return null;
    }

    private static String validateNonZeroIntParam(
        Map<String, Object> params,
        String key,
        Set<String> allowedKeys
    ) {
        String extra = checkAllowedKeys(params, allowedKeys);
        if (extra != null) {
            return extra;
        }
        Integer value = extractExactInt(params.get(key));
        if (value == null || value == 0) {
            return "parameter '" + key + "' must be a non-zero integer";
        }
        return null;
    }

    private static String validatePositiveIntParam(
        Map<String, Object> params,
        String key,
        Set<String> allowedKeys
    ) {
        String extra = checkAllowedKeys(params, allowedKeys);
        if (extra != null) {
            return extra;
        }
        Integer value = extractExactInt(params.get(key));
        if (value == null || value < 1) {
            return "parameter '" + key + "' must be an integer >= 1";
        }
        return null;
    }

    private static String validateNonZeroNumberParam(
        Map<String, Object> params,
        String key,
        Set<String> allowedKeys
    ) {
        String extra = checkAllowedKeys(params, allowedKeys);
        if (extra != null) {
            return extra;
        }
        Object raw = params.get(key);
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue()) || number.doubleValue() == 0.0) {
            return "parameter '" + key + "' must be a non-zero finite number";
        }
        return null;
    }

    private static String validateNonBlankStringParam(
        Map<String, Object> params,
        String key,
        Set<String> allowedKeys
    ) {
        String extra = checkAllowedKeys(params, allowedKeys);
        if (extra != null) {
            return extra;
        }
        Object raw = params.get(key);
        if (!(raw instanceof String text) || text.isBlank()) {
            return "parameter '" + key + "' must be a non-blank string";
        }
        return null;
    }

    private static String validateElementParam(Map<String, Object> params, String key) {
        Object raw = params.get(key);
        if (!(raw instanceof String text) || text.isBlank()) {
            return "parameter '" + key + "' must be one of metal, wood, water, fire, earth";
        }
        try {
            Element.valueOf(text.trim().toUpperCase(Locale.ROOT));
            return null;
        } catch (IllegalArgumentException ex) {
            return "parameter '" + key + "' has invalid element '" + text + "'";
        }
    }

    private static Integer extractExactInt(Object raw) {
        if (raw instanceof Integer value) {
            return value;
        }
        if (raw instanceof Number number && Double.isFinite(number.doubleValue())
            && number.doubleValue() == Math.rint(number.doubleValue())) {
            double val = number.doubleValue();
            if (val >= Integer.MIN_VALUE && val <= Integer.MAX_VALUE) {
                return (int) val;
            }
        }
        return null;
    }

    private static int requireNonZeroInt(String effectId, Map<String, Object> params, String key) {
        Integer value = extractExactInt(params.get(key));
        if (value == null || value == 0) {
            throw new IllegalArgumentException(
                "RunStartEffect '" + effectId + "' requires non-zero integer parameter '" + key + "'"
            );
        }
        return value;
    }

    private static int requirePositiveInt(String effectId, Map<String, Object> params, String key) {
        Integer value = extractExactInt(params.get(key));
        if (value == null || value < 1) {
            throw new IllegalArgumentException(
                "RunStartEffect '" + effectId + "' requires integer >= 1 parameter '" + key + "'"
            );
        }
        return value;
    }

    private static double requireNonZeroDouble(String effectId, Map<String, Object> params, String key) {
        Object raw = params.get(key);
        if (raw instanceof Number number && Double.isFinite(number.doubleValue()) && number.doubleValue() != 0.0) {
            return number.doubleValue();
        }
        throw new IllegalArgumentException(
            "RunStartEffect '" + effectId + "' requires non-zero finite numeric parameter '" + key + "'"
        );
    }

    private static String requireString(String effectId, Map<String, Object> params, String key) {
        Object raw = params.get(key);
        if (raw instanceof String value && !value.isBlank()) {
            return value.trim();
        }
        throw new IllegalArgumentException(
            "RunStartEffect '" + effectId + "' requires non-blank string parameter '" + key + "'"
        );
    }

    private static Element requireElement(String effectId, Map<String, Object> params, String key) {
        String raw = requireString(effectId, params, key);
        try {
            return Element.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                "RunStartEffect '" + effectId + "' has invalid element '" + raw + "'"
            );
        }
    }
}

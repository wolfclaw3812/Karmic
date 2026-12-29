package karmic.engine;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class EngineContracts {
    private EngineContracts() {}

    public enum Element {
        METAL, WOOD, WATER, FIRE, EARTH
    }

    public sealed interface QiCostTerm {
        int amount();

        record ElementCost(Element element, int amount) implements QiCostTerm {
            public ElementCost {
                java.util.Objects.requireNonNull(element, "element must not be null");
                if (amount < 1) {
                    throw new IllegalArgumentException("Qi cost amount must be >= 1");
                }
            }
        }

        record SingleElementCost(int amount, Set<Element> excludeElements) implements QiCostTerm {
            public SingleElementCost {
                if (amount < 1) {
                    throw new IllegalArgumentException("Qi cost amount must be >= 1");
                }
                excludeElements = excludeElements == null ? Set.of() : Set.copyOf(excludeElements);
            }

            public SingleElementCost(int amount) {
                this(amount, Set.of());
            }
        }

        record AnyCost(int amount) implements QiCostTerm {
            public AnyCost {
                if (amount < 1) {
                    throw new IllegalArgumentException("Qi cost amount must be >= 1");
                }
            }
        }

        static ElementCost element(Element element, int amount) {
            return new ElementCost(element, amount);
        }

        static SingleElementCost singleElement(int amount) {
            return new SingleElementCost(amount, Set.of());
        }

        static SingleElementCost singleElement(int amount, Set<Element> excludeElements) {
            return new SingleElementCost(amount, excludeElements);
        }

        static AnyCost any(int amount) {
            return new AnyCost(amount);
        }
    }

    public enum TargetingRule {
        SELF, TARGET_ENEMY, TARGET_ALLY, ALL_ENEMIES, ALL_ALLIES
    }

    public enum EffectTargeting {
        SELF, ALL_ENEMIES, ALL_ALLIES
    }

    public enum AbilityType {
        ACTIVE, PASSIVE
    }

    public enum UseCondition {
        ONCE_PER_TURN("once_per_turn"),
        ONCE_PER_COMBAT("once_per_combat"),
        FIRST_ACTION_ONLY("first_action_only");

        private final String jsonKey;

        UseCondition(String jsonKey) {
            this.jsonKey = jsonKey;
        }

        public String jsonKey() {
            return jsonKey;
        }

        public static UseCondition fromJson(String raw) {
            if (raw == null) {
                return null;
            }
            for (UseCondition value : values()) {
                if (value.jsonKey.equals(raw)) {
                    return value;
                }
            }
            return null;
        }
    }

    public enum StatusPolarity {
        POSITIVE, NEGATIVE
    }

    public enum NodeCategory {
        COMBAT, BOUNTY, ENCOUNTER, RECOVERY, BOSS;

        public boolean isCombat() {
            return this == COMBAT || this == BOSS;
        }
    }

    public record Participant(
        int entityId,
        String id,
        double speed,
        double accumulatedSpeed,
        int currentHp,
        int maxHp
    ) {}

    public record RunStartEffectInvocation(String effectId, Map<String, Object> params) {
        public RunStartEffectInvocation {
            if (effectId == null || effectId.isBlank()) {
                throw new IllegalArgumentException("effectId must not be blank");
            }
            params = params == null ? Map.of() : Map.copyOf(params);
        }

        public RunStartEffectInvocation(String effectId) {
            this(effectId, Map.of());
        }

        public static RunStartEffectInvocation of(String effectId) {
            return new RunStartEffectInvocation(effectId);
        }

        public static RunStartEffectInvocation of(String effectId, Map<String, Object> params) {
            return new RunStartEffectInvocation(effectId, params);
        }
    }

    public enum TalentRarity {
        COMMON("common"),
        UNCOMMON("uncommon"),
        RARE("rare"),
        LEGENDARY("legendary");

        private final String jsonKey;

        TalentRarity(String jsonKey) {
            this.jsonKey = jsonKey;
        }

        public String jsonKey() {
            return jsonKey;
        }

        public static TalentRarity fromJson(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            String normalized = raw.trim().toLowerCase(java.util.Locale.ROOT);
            for (TalentRarity rarity : values()) {
                if (rarity.jsonKey.equals(normalized)) {
                    return rarity;
                }
            }
            return null;
        }
    }

    public record Talent(
        String id,
        String name,
        TalentRarity rarity,
        List<RunStartEffectInvocation> effects,
        String descriptionOverride
    ) {
        public Talent {
            rarity = rarity == null ? TalentRarity.COMMON : rarity;
            effects = List.copyOf(effects);
            descriptionOverride = descriptionOverride == null || descriptionOverride.isBlank()
                ? null
                : descriptionOverride.trim();
        }

        public Talent(
            String id,
            String name,
            List<RunStartEffectInvocation> effects,
            String descriptionOverride
        ) {
            this(id, name, TalentRarity.COMMON, effects, descriptionOverride);
        }

        public Talent(String id, String name, List<String> effectIds) {
            this(
                id,
                name,
                TalentRarity.COMMON,
                effectIds == null
                    ? List.of()
                    : effectIds.stream().map(RunStartEffectInvocation::of).toList(),
                null
            );
        }

        public List<String> effectIds() {
            return effects.stream().map(RunStartEffectInvocation::effectId).toList();
        }
    }

    public static final String HYBRID_LINGERING_EFFECT_ID = "hybrid_lingering";

    public enum ConditionCombinator {
        OR, AND
    }

    public interface CombatantConditionView {
        int currentHp();

        int maxHp();

        int block();

        int healthHealedThisTurn();

        int statusStacks(String statusId);

        int statusTypeCount(StatusPolarity polarity);

        int lingeringStacks(String lingeringId);
    }

    public record ConditionEvaluationContext(
        String previousActiveAbilityId,
        Ability triggerOrActiveAbility,
        CombatantConditionView self,
        CombatantConditionView target
    ) {
        public ConditionEvaluationContext(String previousActiveAbilityId) {
            this(previousActiveAbilityId, null, null, null);
        }
    }

    public interface BonusCondition {
        String type();

        boolean evaluate(ConditionEvaluationContext context);
    }

    public enum PreviousAbilityConditionType {
        ID_EQUALS, ID_CONTAINS, ID_NOT_EQUALS, ID_NOT_CONTAINS
    }

    public record PreviousAbilityCondition(PreviousAbilityConditionType conditionType, String value)
        implements BonusCondition {
        public PreviousAbilityCondition {
            java.util.Objects.requireNonNull(conditionType, "condition type must not be null");
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("condition value must not be blank");
            }
        }

        @Override
        public String type() {
            return conditionType.name();
        }

        public boolean matches(String previousId) {
            if (previousId == null) {
                return false;
            }
            return switch (conditionType) {
                case ID_EQUALS -> previousId.equals(value);
                case ID_CONTAINS -> previousId.contains(value);
                case ID_NOT_EQUALS -> !previousId.equals(value);
                case ID_NOT_CONTAINS -> !previousId.contains(value);
            };
        }

        @Override
        public boolean evaluate(ConditionEvaluationContext context) {
            return context != null && matches(context.previousActiveAbilityId());
        }
    }

    public record AbilityElementCondition(Element element) implements BonusCondition {
        public AbilityElementCondition {
            java.util.Objects.requireNonNull(element, "element must not be null");
        }

        @Override
        public String type() {
            return "ABILITY_ELEMENT_IS";
        }

        @Override
        public boolean evaluate(ConditionEvaluationContext context) {
            if (context == null || context.triggerOrActiveAbility() == null) {
                return false;
            }
            for (QiCostTerm term : context.triggerOrActiveAbility().cost()) {
                if (term instanceof QiCostTerm.ElementCost elemCost && elemCost.element() == element) {
                    return true;
                }
            }
            return false;
        }
    }

    public record HealedThisTurnCondition(int amount) implements BonusCondition {
        public HealedThisTurnCondition {
            if (amount < 1) {
                throw new IllegalArgumentException("amount must be >= 1");
            }
        }

        @Override
        public String type() {
            return "HEALED_THIS_TURN_AT_LEAST";
        }

        @Override
        public boolean evaluate(ConditionEvaluationContext context) {
            return context != null && context.self() != null && context.self().healthHealedThisTurn() >= amount;
        }
    }

    public record TargetNegativeStatusTypesCondition(int minTypes) implements BonusCondition {
        public TargetNegativeStatusTypesCondition {
            if (minTypes < 1) {
                throw new IllegalArgumentException("minTypes must be >= 1");
            }
        }

        @Override
        public String type() {
            return "TARGET_HAS_NEGATIVE_STATUS";
        }

        @Override
        public boolean evaluate(ConditionEvaluationContext context) {
            return context != null
                && context.target() != null
                && context.target().statusTypeCount(StatusPolarity.NEGATIVE) >= minTypes;
        }
    }

    public record ParticipantHasStatusCondition(boolean checkTarget, String statusId, int minStacks)
        implements BonusCondition {
        public ParticipantHasStatusCondition {
            if (statusId == null || statusId.isBlank()) {
                throw new IllegalArgumentException("statusId must not be blank");
            }
            if (minStacks < 1) {
                throw new IllegalArgumentException("minStacks must be >= 1");
            }
        }

        @Override
        public String type() {
            return checkTarget ? "TARGET_HAS_STATUS" : "SELF_HAS_STATUS";
        }

        @Override
        public boolean evaluate(ConditionEvaluationContext context) {
            if (context == null) {
                return false;
            }
            CombatantConditionView view = checkTarget ? context.target() : context.self();
            return view != null && view.statusStacks(statusId) >= minStacks;
        }
    }

    public record SelfHasLingeringCondition(String lingeringId, int minStacks) implements BonusCondition {
        public SelfHasLingeringCondition {
            if (lingeringId == null || lingeringId.isBlank()) {
                throw new IllegalArgumentException("lingeringId must not be blank");
            }
            if (minStacks < 1) {
                throw new IllegalArgumentException("minStacks must be >= 1");
            }
        }

        @Override
        public String type() {
            return "SELF_HAS_LINGERING";
        }

        @Override
        public boolean evaluate(ConditionEvaluationContext context) {
            return context != null && context.self() != null && context.self().lingeringStacks(lingeringId) >= minStacks;
        }
    }

    public record SelfMoreBlockThanTargetCondition() implements BonusCondition {
        @Override
        public String type() {
            return "SELF_HAS_MORE_BLOCK_THAN_TARGET";
        }

        @Override
        public boolean evaluate(ConditionEvaluationContext context) {
            return context != null
                && context.self() != null
                && context.target() != null
                && context.self().block() > context.target().block();
        }
    }

    public record ParticipantHpPercentCondition(boolean checkTarget, boolean above, double percent)
        implements BonusCondition {
        public ParticipantHpPercentCondition {
            if (!Double.isFinite(percent) || percent < 0.0 || percent > 100.0) {
                throw new IllegalArgumentException("percent must be finite and in [0, 100]");
            }
        }

        @Override
        public String type() {
            if (checkTarget) {
                return above ? "TARGET_HP_PERCENT_ABOVE" : "TARGET_HP_PERCENT_BELOW";
            }
            return above ? "SELF_HP_PERCENT_ABOVE" : "SELF_HP_PERCENT_BELOW";
        }

        @Override
        public boolean evaluate(ConditionEvaluationContext context) {
            if (context == null) {
                return false;
            }
            CombatantConditionView view = checkTarget ? context.target() : context.self();
            if (view == null || view.maxHp() <= 0) {
                return false;
            }
            double currentPct = (100.0 * view.currentHp()) / view.maxHp();
            return above ? currentPct > percent : currentPct < percent;
        }
    }

    public record BonusConditionGroup(
        ConditionCombinator combinator,
        List<BonusCondition> conditions
    ) {
        public BonusConditionGroup {
            combinator = combinator == null ? ConditionCombinator.OR : combinator;
            conditions = conditions == null ? List.of() : List.copyOf(conditions);
        }

        public static BonusConditionGroup empty() {
            return new BonusConditionGroup(ConditionCombinator.OR, List.of());
        }

        public boolean isEmpty() {
            return conditions.isEmpty();
        }

        public boolean evaluate(ConditionEvaluationContext context) {
            if (conditions.isEmpty()) {
                return true;
            }
            return switch (combinator) {
                case OR -> conditions.stream().anyMatch(condition -> condition.evaluate(context));
                case AND -> conditions.stream().allMatch(condition -> condition.evaluate(context));
            };
        }
    }

    public enum HybridScalingMode {
        FIXED, PER_STACK
    }

    public enum HybridStackLossKind {
        NONE, ON_TRIGGER, TURN_START, TURN_END, ON_EVENT
    }

    public enum HybridChildTargeting {
        SELF, ALL_ENEMIES, ALL_ALLIES, RANDOM_ENEMY, EVENT_SOURCE, EVENT_TARGET
    }

    public record HybridStackLossRule(
        HybridStackLossKind kind,
        Integer amount,
        boolean removeAll,
        String event
    ) {
        public HybridStackLossRule {
            java.util.Objects.requireNonNull(kind, "stack loss kind must not be null");
            if (kind == HybridStackLossKind.NONE) {
                if (removeAll || amount != null || event != null) {
                    throw new IllegalArgumentException("NONE stack loss rule must not specify amount, removeAll, or event");
                }
            } else {
                if (removeAll) {
                    if (amount != null) {
                        throw new IllegalArgumentException("stack loss rule cannot specify both removeAll and amount");
                    }
                } else if (amount == null || amount < 1) {
                    throw new IllegalArgumentException("stack loss amount must be >= 1 when removeAll is false");
                }
                if (kind == HybridStackLossKind.ON_EVENT) {
                    if (event == null || event.isBlank()) {
                        throw new IllegalArgumentException("ON_EVENT stack loss rule requires a non-blank event");
                    }
                } else if (event != null) {
                    throw new IllegalArgumentException("only ON_EVENT stack loss rules may specify an event");
                }
            }
        }

        public static HybridStackLossRule none() {
            return new HybridStackLossRule(HybridStackLossKind.NONE, null, false, null);
        }

        public static HybridStackLossRule onTrigger(int amount) {
            return new HybridStackLossRule(HybridStackLossKind.ON_TRIGGER, amount, false, null);
        }

        public static HybridStackLossRule onTriggerAll() {
            return new HybridStackLossRule(HybridStackLossKind.ON_TRIGGER, null, true, null);
        }

        public static HybridStackLossRule turnStart(int amount) {
            return new HybridStackLossRule(HybridStackLossKind.TURN_START, amount, false, null);
        }

        public static HybridStackLossRule turnEnd(int amount) {
            return new HybridStackLossRule(HybridStackLossKind.TURN_END, amount, false, null);
        }

        public static HybridStackLossRule onEvent(String event, int amount) {
            return new HybridStackLossRule(HybridStackLossKind.ON_EVENT, amount, false, event);
        }
    }

    public record HybridChildEffect(
        String effectId,
        Map<String, Object> params,
        HybridChildTargeting targeting,
        BonusConditionGroup bonusConditions
    ) {
        public HybridChildEffect {
            if (effectId == null || effectId.isBlank()) {
                throw new IllegalArgumentException("child effectId must not be blank");
            }
            if (HYBRID_LINGERING_EFFECT_ID.equals(effectId)) {
                throw new IllegalArgumentException("hybrid lingering effects cannot be nested inside child effects");
            }
            params = params == null ? Map.of() : Map.copyOf(params);
            targeting = targeting == null ? HybridChildTargeting.SELF : targeting;
            bonusConditions = (bonusConditions == null || bonusConditions.isEmpty()) ? null : bonusConditions;
        }

        public HybridChildEffect(String effectId, Map<String, Object> params, HybridChildTargeting targeting) {
            this(effectId, params, targeting, null);
        }
    }

    public record HybridLingeringKey(
        String triggerEvent,
        HybridScalingMode scaling,
        HybridStackLossRule stackLoss,
        List<HybridChildEffect> effects
    ) {}

    public record HybridLingeringDefinition(
        String triggerEvent,
        int stacks,
        HybridScalingMode scaling,
        HybridStackLossRule stackLoss,
        List<HybridChildEffect> effects
    ) {
        public HybridLingeringDefinition {
            if (triggerEvent == null || triggerEvent.isBlank()) {
                throw new IllegalArgumentException("hybrid triggerEvent must not be blank");
            }
            if (stacks < 1) {
                throw new IllegalArgumentException("hybrid stacks must be >= 1");
            }
            scaling = scaling == null ? HybridScalingMode.FIXED : scaling;
            stackLoss = stackLoss == null ? HybridStackLossRule.none() : stackLoss;
            effects = effects == null ? List.of() : List.copyOf(effects);
            if (effects.isEmpty()) {
                throw new IllegalArgumentException("hybrid lingering effect must contain at least one child effect");
            }
        }

        public HybridLingeringKey mergeKey() {
            return new HybridLingeringKey(triggerEvent, scaling, stackLoss, effects);
        }
    }

    public record EffectInvocation(
        String effectId,
        Map<String, Object> params,
        EffectTargeting targeting,
        BonusConditionGroup bonusConditions,
        HybridLingeringDefinition hybridLingering
    ) {
        public EffectInvocation {
            if (effectId == null || effectId.isBlank()) {
                throw new IllegalArgumentException("effectId must not be blank");
            }
            params = params == null ? Map.of() : Map.copyOf(params);
            bonusConditions = (bonusConditions == null || bonusConditions.isEmpty()) ? null : bonusConditions;
            if (HYBRID_LINGERING_EFFECT_ID.equals(effectId) && hybridLingering == null) {
                throw new IllegalArgumentException("hybrid_lingering invocation requires a HybridLingeringDefinition");
            }
            if (!HYBRID_LINGERING_EFFECT_ID.equals(effectId) && hybridLingering != null) {
                throw new IllegalArgumentException("hybridLingering is only valid for hybrid_lingering invocations");
            }
        }

        public EffectInvocation(String effectId, Map<String, Object> params) {
            this(effectId, params, null, null, null);
        }

        public EffectInvocation(String effectId, Map<String, Object> params, EffectTargeting targeting) {
            this(effectId, params, targeting, null, null);
        }

        public EffectInvocation(
            String effectId,
            Map<String, Object> params,
            EffectTargeting targeting,
            BonusConditionGroup bonusConditions
        ) {
            this(effectId, params, targeting, bonusConditions, null);
        }

        public static EffectInvocation of(String effectId) {
            return new EffectInvocation(effectId, Map.of());
        }

        public static EffectInvocation of(String effectId, Map<String, Object> params) {
            return new EffectInvocation(effectId, params);
        }

        public static EffectInvocation hybrid(
            HybridLingeringDefinition hybrid,
            EffectTargeting targeting,
            BonusConditionGroup bonusConditions
        ) {
            return new EffectInvocation(HYBRID_LINGERING_EFFECT_ID, Map.of(), targeting, bonusConditions, hybrid);
        }

        public boolean hasBonusConditions() {
            return bonusConditions != null && !bonusConditions.isEmpty();
        }
    }

    public enum SpiritCategory {
        SUBLIMITY, ADAMANCE, TRANSCENDANCE;

        public static SpiritCategory fromJson(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            for (SpiritCategory value : values()) {
                if (value.name().equalsIgnoreCase(raw.trim())) {
                    return value;
                }
            }
            return null;
        }
    }

    public enum SpiritGrowthMode {
        GLOBAL, INDIVIDUAL_PERCENT
    }

    public enum SpiritGrowthEvent {
        ON_NODE_COMPLETED,
        ON_COMBAT_COMPLETED,
        ON_FLOOR_COMPLETED,
        ON_ENEMY_DEFEATED_BY_ABILITY,
        ON_COMBAT_ENDED_ABOVE_HP_PERCENT
    }

    public record SpiritPercentTrigger(
        SpiritGrowthEvent event,
        double percentBonus,
        Double threshold
    ) {
        public SpiritPercentTrigger {
            java.util.Objects.requireNonNull(event, "event must not be null");
            if (!Double.isFinite(percentBonus) || percentBonus <= 0.0) {
                throw new IllegalArgumentException("percentBonus must be finite and > 0");
            }
            if (event == SpiritGrowthEvent.ON_COMBAT_ENDED_ABOVE_HP_PERCENT) {
                if (threshold == null || !Double.isFinite(threshold) || threshold <= 0.0 || threshold > 100.0) {
                    throw new IllegalArgumentException(
                        "ON_COMBAT_ENDED_ABOVE_HP_PERCENT requires threshold in (0, 100]"
                    );
                }
            }
        }
    }

    public record SpiritGrowthSpec(
        SpiritGrowthMode mode,
        SpiritCategory category,
        SpiritGrowthEvent trigger,
        Integer amount,
        List<SpiritPercentTrigger> triggers
    ) {
        public SpiritGrowthSpec {
            java.util.Objects.requireNonNull(mode, "mode must not be null");
            triggers = triggers == null ? List.of() : List.copyOf(triggers);
            if (mode == SpiritGrowthMode.GLOBAL) {
                java.util.Objects.requireNonNull(category, "GLOBAL runGrowth requires category");
                java.util.Objects.requireNonNull(trigger, "GLOBAL runGrowth requires trigger");
                if (trigger != SpiritGrowthEvent.ON_NODE_COMPLETED
                    && trigger != SpiritGrowthEvent.ON_COMBAT_COMPLETED
                    && trigger != SpiritGrowthEvent.ON_FLOOR_COMPLETED) {
                    throw new IllegalArgumentException("GLOBAL runGrowth trigger must be a node, combat, or floor completion");
                }
                if (amount == null || amount < 1) {
                    throw new IllegalArgumentException("GLOBAL runGrowth amount must be >= 1");
                }
            } else {
                if (triggers.isEmpty()) {
                    throw new IllegalArgumentException("INDIVIDUAL_PERCENT runGrowth requires non-empty triggers");
                }
            }
        }

        public static SpiritGrowthSpec global(SpiritCategory category, SpiritGrowthEvent trigger, int amount) {
            return new SpiritGrowthSpec(SpiritGrowthMode.GLOBAL, category, trigger, amount, List.of());
        }

        public static SpiritGrowthSpec individualPercent(List<SpiritPercentTrigger> triggers) {
            return new SpiritGrowthSpec(SpiritGrowthMode.INDIVIDUAL_PERCENT, null, null, null, triggers);
        }
    }

    public record Ability(
        String id,
        String name,
        AbilityType type,
        List<QiCostTerm> cost,
        Set<TargetingRule> targetingRules,
        List<EffectInvocation> effects,
        String icon,
        Integer realm,
        Set<UseCondition> useConditions,
        SpiritGrowthSpec runGrowth
    ) {
        public Ability {
            cost = cost == null ? List.of() : List.copyOf(cost);
            targetingRules = (targetingRules == null || targetingRules.isEmpty())
                ? Set.of(TargetingRule.SELF)
                : Set.copyOf(targetingRules);
            effects = effects == null ? List.of() : List.copyOf(effects);
            useConditions = useConditions == null ? Set.of() : Set.copyOf(useConditions);
            if (icon != null && icon.isBlank()) {
                throw new IllegalArgumentException("icon must not be blank when provided");
            }
            if (type == AbilityType.PASSIVE && effects.stream().anyMatch(EffectInvocation::hasBonusConditions)) {
                throw new IllegalArgumentException("PASSIVE abilities cannot have top-level bonus conditions");
            }
            if (type == AbilityType.PASSIVE && !useConditions.isEmpty()) {
                throw new IllegalArgumentException("PASSIVE abilities cannot have use_conditions");
            }
        }

        public Ability(
            String id,
            String name,
            AbilityType type,
            List<QiCostTerm> cost,
            Set<TargetingRule> targetingRules,
            List<EffectInvocation> effects,
            String icon,
            Integer realm,
            Set<UseCondition> useConditions
        ) {
            this(id, name, type, cost, targetingRules, effects, icon, realm, useConditions, null);
        }

        public Ability(
            String id,
            String name,
            AbilityType type,
            List<QiCostTerm> cost,
            Set<TargetingRule> targetingRules,
            List<EffectInvocation> effects,
            String icon,
            Integer realm
        ) {
            this(id, name, type, cost, targetingRules, effects, icon, realm, Set.of());
        }

        public Ability(
            String id,
            String name,
            AbilityType type,
            List<QiCostTerm> cost,
            Set<TargetingRule> targetingRules,
            List<EffectInvocation> effects,
            String icon
        ) {
            this(id, name, type, cost, targetingRules, effects, icon, null, Set.of());
        }

        public Ability(
            String id,
            String name,
            AbilityType type,
            List<QiCostTerm> cost,
            Set<TargetingRule> targetingRules,
            List<EffectInvocation> effects
        ) {
            this(id, name, type, cost, targetingRules, effects, null, null, Set.of());
        }

        public List<String> effectIds() {
            return effects.stream().map(EffectInvocation::effectId).toList();
        }

        public static Ability withEffectIds(
            String id,
            String name,
            AbilityType type,
            List<QiCostTerm> cost,
            Set<TargetingRule> targetingRules,
            List<String> effectIds
        ) {
            List<EffectInvocation> invocations = effectIds == null
                ? List.of()
                : effectIds.stream().map(EffectInvocation::of).toList();
            return new Ability(id, name, type, cost, targetingRules, invocations);
        }
    }

    public record Status(
        String id,
        StatusPolarity polarity,
        int stacks,
        int potency,
        int remainingTurns
    ) {}

    public record LingeringEffect(
        String instanceId,
        String effectId,
        String triggerEvent,
        int stacks,
        Integer remainingCharges,
        Integer remainingTurns,
        List<String> effectIds
    ) {
        public LingeringEffect {
            effectIds = List.copyOf(effectIds);
        }
    }

    public record Node(String id, int floor, int column, NodeCategory category) {}

    public record Reward(
        String id,
        double baseDropRate,
        Map<Element, Double> elementModifiers
    ) {
        public Reward {
            elementModifiers = Map.copyOf(elementModifiers);
        }
    }

    public enum NonAbilityRewardEffectType {
        ADD_CULTIVATION("add_cultivation"),
        INCREASE_MAX_HP("increase_max_hp"),
        HEAL_HP("heal_hp"),
        HEAL_HP_PERCENT("heal_hp_percent");

        private final String jsonKey;

        NonAbilityRewardEffectType(String jsonKey) {
            this.jsonKey = jsonKey;
        }

        public String jsonKey() {
            return jsonKey;
        }

        public static NonAbilityRewardEffectType fromJsonKey(String value) {
            if (value == null) {
                return null;
            }
            String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
            for (NonAbilityRewardEffectType type : values()) {
                if (type.jsonKey.equals(normalized) || type.name().equalsIgnoreCase(normalized)) {
                    return type;
                }
            }
            return null;
        }
    }

    public record NonAbilityRewardEffect(
        NonAbilityRewardEffectType type,
        Integer amount,
        Double fraction
    ) {
        public NonAbilityRewardEffect {
            java.util.Objects.requireNonNull(type, "type must not be null");
            if (type == NonAbilityRewardEffectType.HEAL_HP_PERCENT) {
                if (fraction == null || !Double.isFinite(fraction) || fraction <= 0.0 || fraction > 1.0) {
                    throw new IllegalArgumentException("heal_hp_percent requires finite fraction in (0, 1]");
                }
            } else {
                if (amount == null || amount < 1) {
                    throw new IllegalArgumentException(type.jsonKey() + " requires integer amount >= 1");
                }
            }
        }

        public static NonAbilityRewardEffect addCultivation(int amount) {
            return new NonAbilityRewardEffect(NonAbilityRewardEffectType.ADD_CULTIVATION, amount, null);
        }

        public static NonAbilityRewardEffect increaseMaxHp(int amount) {
            return new NonAbilityRewardEffect(NonAbilityRewardEffectType.INCREASE_MAX_HP, amount, null);
        }

        public static NonAbilityRewardEffect healHp(int amount) {
            return new NonAbilityRewardEffect(NonAbilityRewardEffectType.HEAL_HP, amount, null);
        }

        public static NonAbilityRewardEffect healHpPercent(double fraction) {
            return new NonAbilityRewardEffect(NonAbilityRewardEffectType.HEAL_HP_PERCENT, null, fraction);
        }
    }

    public record NonAbilityReward(
        String id,
        String name,
        String description,
        List<NonAbilityRewardEffect> effects
    ) {
        public NonAbilityReward {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("id must not be blank");
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name must not be blank");
            }
            description = description == null ? "" : description;
            effects = effects == null ? List.of() : List.copyOf(effects);
            if (effects.isEmpty()) {
                throw new IllegalArgumentException("non-ability reward must have at least one effect");
            }
        }
    }

    public record Realm(int level, int activeSlots, int passiveSlots) {}

    public interface EffectDefinition {
        String id();
    }

    public interface AbilityEffectDefinition extends EffectDefinition {}

    public interface ImmediateEffectDefinition extends AbilityEffectDefinition {}

    public interface LingeringEffectDefinition extends AbilityEffectDefinition {}

    public interface StatusEffectDefinition extends EffectDefinition {}

    public interface RunStartEffectDefinition extends EffectDefinition {
        default String validateParams(Map<String, Object> params) {
            return null;
        }
    }

    public interface UpgradeAndModifierDefinition extends EffectDefinition {}
}

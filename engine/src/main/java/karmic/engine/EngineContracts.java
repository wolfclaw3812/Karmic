package karmic.engine;

import java.util.List;
import java.util.Map;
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

    public enum StatusPolarity {
        POSITIVE, NEGATIVE
    }

    public enum NodeCategory {
        COMBAT, BOUNTY, ENCOUNTER, RECOVERY
    }

    public record Participant(
        int entityId,
        String id,
        double speed,
        double accumulatedSpeed,
        int currentHp,
        int maxHp
    ) {}

    public record Talent(
        String id,
        String name,
        List<String> effectIds
    ) {
        public Talent {
            effectIds = List.copyOf(effectIds);
        }
    }

    public static final String HYBRID_LINGERING_EFFECT_ID = "hybrid_lingering";

    public enum ConditionCombinator {
        OR, AND
    }

    public record ConditionEvaluationContext(String previousActiveAbilityId) {}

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

    public record Ability(
        String id,
        String name,
        AbilityType type,
        List<QiCostTerm> cost,
        Set<TargetingRule> targetingRules,
        List<EffectInvocation> effects,
        String icon,
        Integer realm
    ) {
        public Ability {
            cost = cost == null ? List.of() : List.copyOf(cost);
            targetingRules = (targetingRules == null || targetingRules.isEmpty())
                ? Set.of(TargetingRule.SELF)
                : Set.copyOf(targetingRules);
            effects = effects == null ? List.of() : List.copyOf(effects);
            if (icon != null && icon.isBlank()) {
                throw new IllegalArgumentException("icon must not be blank when provided");
            }
            if (type == AbilityType.PASSIVE && effects.stream().anyMatch(EffectInvocation::hasBonusConditions)) {
                throw new IllegalArgumentException("PASSIVE abilities cannot have top-level bonus conditions");
            }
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
            this(id, name, type, cost, targetingRules, effects, icon, null);
        }

        public Ability(
            String id,
            String name,
            AbilityType type,
            List<QiCostTerm> cost,
            Set<TargetingRule> targetingRules,
            List<EffectInvocation> effects
        ) {
            this(id, name, type, cost, targetingRules, effects, null, null);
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

    public record Realm(int level, int activeSlots, int passiveSlots) {}

    public interface EffectDefinition {
        String id();
    }

    public interface AbilityEffectDefinition extends EffectDefinition {}

    public interface ImmediateEffectDefinition extends AbilityEffectDefinition {}

    public interface LingeringEffectDefinition extends AbilityEffectDefinition {}

    public interface StatusEffectDefinition extends EffectDefinition {}

    public interface RunStartEffectDefinition extends EffectDefinition {}

    public interface UpgradeAndModifierDefinition extends EffectDefinition {}
}

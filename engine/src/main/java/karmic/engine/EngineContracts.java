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

    public record EffectInvocation(
        String effectId,
        Map<String, Object> params
    ) {
        public EffectInvocation {
            if (effectId == null || effectId.isBlank()) {
                throw new IllegalArgumentException("effectId must not be blank");
            }
            params = params == null ? Map.of() : Map.copyOf(params);
        }

        public static EffectInvocation of(String effectId) {
            return new EffectInvocation(effectId, Map.of());
        }

        public static EffectInvocation of(String effectId, Map<String, Object> params) {
            return new EffectInvocation(effectId, params);
        }
    }

    public enum PreviousAbilityConditionType {
        ID_EQUALS, ID_CONTAINS
    }

    public record PreviousAbilityCondition(PreviousAbilityConditionType type, String value) {
        public PreviousAbilityCondition {
            java.util.Objects.requireNonNull(type, "condition type must not be null");
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("condition value must not be blank");
            }
        }

        public boolean matches(String previousId) {
            if (previousId == null) {
                return false;
            }
            return switch (type) {
                case ID_EQUALS -> previousId.equals(value);
                case ID_CONTAINS -> previousId.contains(value);
            };
        }
    }

    public record BonusEffects(
        String previousAbilityId,
        List<PreviousAbilityCondition> conditions,
        List<EffectInvocation> effects
    ) {
        public BonusEffects {
            if (previousAbilityId != null && previousAbilityId.isBlank()) {
                throw new IllegalArgumentException("previousAbilityId must not be blank when provided");
            }
            conditions = List.copyOf(conditions);
            if (previousAbilityId == null && conditions.isEmpty()) {
                throw new IllegalArgumentException("at least one previous ability condition is required");
            }
            effects = List.copyOf(effects);
            if (effects.isEmpty()) {
                throw new IllegalArgumentException("bonus effects must not be empty");
            }
        }

        public BonusEffects(String previousAbilityId, List<EffectInvocation> effects) {
            this(previousAbilityId, List.of(), effects);
        }

        public boolean matchesPreviousAbility(String previousId) {
            return previousId != null && (previousId.equals(previousAbilityId)
                || conditions.stream().anyMatch(condition -> condition.matches(previousId)));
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
        BonusEffects bonusEffects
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
            if (type == AbilityType.PASSIVE && bonusEffects != null) {
                throw new IllegalArgumentException("PASSIVE abilities cannot have bonus effects");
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
            this(id, name, type, cost, targetingRules, effects, null);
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

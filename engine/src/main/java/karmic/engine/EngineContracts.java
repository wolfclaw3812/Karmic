package karmic.engine;

import java.util.List;
import java.util.Map;
import java.util.Set;

public final class EngineContracts {
    private EngineContracts() {}

    public enum Element {
        METAL, WOOD, WATER, FIRE, EARTH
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

    public record Ability(
        String id,
        String name,
        AbilityType type,
        int cost,
        Set<TargetingRule> targetingRules,
        List<String> effectIds
    ) {
        public Ability {
            targetingRules = Set.copyOf(targetingRules);
            effectIds = List.copyOf(effectIds);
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

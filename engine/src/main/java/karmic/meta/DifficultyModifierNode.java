package karmic.meta;

import java.util.List;

/**
 * Optional 0-cost Difficulty Modifier unlocked permanently once all Destiny Point
 * upgrade tree nodes have been purchased (spec 4.2.3).
 */
public record DifficultyModifierNode(
    String id,
    String name,
    String description,
    int cost,
    List<UpgradeEffectInvocation> effects
) {
    public DifficultyModifierNode {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Difficulty modifier ID must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Difficulty modifier name must not be blank");
        }
        description = description == null ? "" : description;
        if (cost != 0) {
            throw new IllegalArgumentException("Difficulty modifier cost must be 0");
        }
        effects = validateEffects(effects);
    }

    public DifficultyModifierNode(String id, String name, String description, List<UpgradeEffectInvocation> effects) {
        this(id, name, description, 0, effects);
    }

    public List<String> effectIds() {
        return effects.stream().map(UpgradeEffectInvocation::effectId).toList();
    }

    private static List<UpgradeEffectInvocation> validateEffects(List<UpgradeEffectInvocation> invocations) {
        if (invocations == null) {
            return List.of();
        }
        for (UpgradeEffectInvocation invocation : invocations) {
            if (invocation == null) {
                throw new IllegalArgumentException("effects must not contain null entries");
            }
        }
        return List.copyOf(invocations);
    }
}

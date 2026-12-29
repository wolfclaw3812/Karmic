package karmic.meta;

import java.util.ArrayList;
import java.util.List;

public record PermanentUpgradeNode(
    String id,
    String name,
    String description,
    int cost,
    List<String> prerequisiteIds,
    List<UpgradeEffectInvocation> effects
) {
    public PermanentUpgradeNode {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Upgrade ID must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Upgrade name must not be blank");
        }
        description = description == null ? "" : description;
        if (cost < 0) {
            throw new IllegalArgumentException("Upgrade cost must be non-negative");
        }
        prerequisiteIds = validateIdList(prerequisiteIds, "prerequisiteIds");
        effects = validateEffects(effects);
    }

    public PermanentUpgradeNode(
        String id,
        String name,
        int cost,
        List<String> prerequisiteIds,
        List<String> effectIds
    ) {
        this(id, name, "", cost, prerequisiteIds, toInvocations(effectIds));
    }

    public List<String> effectIds() {
        return effects.stream().map(UpgradeEffectInvocation::effectId).toList();
    }

    private static List<String> validateIdList(List<String> ids, String fieldName) {
        if (ids == null) {
            return List.of();
        }
        for (String entry : ids) {
            if (entry == null || entry.isBlank()) {
                throw new IllegalArgumentException(fieldName + " must not contain blank IDs");
            }
        }
        return List.copyOf(ids);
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

    private static List<UpgradeEffectInvocation> toInvocations(List<String> effectIds) {
        if (effectIds == null) {
            return List.of();
        }
        List<UpgradeEffectInvocation> invocations = new ArrayList<>(effectIds.size());
        for (String effectId : effectIds) {
            if (effectId == null || effectId.isBlank()) {
                throw new IllegalArgumentException("effectIds must not contain blank IDs");
            }
            invocations.add(new UpgradeEffectInvocation(effectId));
        }
        return List.copyOf(invocations);
    }
}

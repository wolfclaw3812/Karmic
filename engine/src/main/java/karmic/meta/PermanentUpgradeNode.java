package karmic.meta;

import java.util.List;

public record PermanentUpgradeNode(
    String id,
    String name,
    int cost,
    List<String> prerequisiteIds,
    List<String> effectIds
) {
    public PermanentUpgradeNode {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Upgrade ID must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Upgrade name must not be blank");
        }
        if (cost < 0) {
            throw new IllegalArgumentException("Upgrade cost must be non-negative");
        }
        prerequisiteIds = validateIdList(prerequisiteIds, "prerequisiteIds");
        effectIds = validateIdList(effectIds, "effectIds");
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
}

package karmic.run;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * One entry in a run's chronological event timeline (nodes entered, abilities gained or overwritten,
 * rewards claimed or declined, and Breakthroughs), persisted with in-progress and completed runs.
 */
public record RunEvent(
    Type type,
    int floor,
    String nodeId,
    String nodeCategory,
    String rewardId,
    String replacedAbilityId,
    List<String> rewardIds,
    Integer realm
) {
    public enum Type {
        NODE_ENTERED,
        ABILITY_GAINED,
        REWARD_CLAIMED,
        REWARDS_DECLINED,
        BREAKTHROUGH
    }

    public RunEvent {
        Objects.requireNonNull(type, "type must not be null");
        if (floor < 1) {
            throw new IllegalArgumentException("floor must be >= 1");
        }
        rewardIds = rewardIds == null ? List.of() : List.copyOf(rewardIds);
    }

    public static RunEvent nodeEntered(int floor, String nodeId, String nodeCategory) {
        return new RunEvent(
            Type.NODE_ENTERED, floor, requireText(nodeId, "nodeId"), nodeCategory, null, null, List.of(), null
        );
    }

    public static RunEvent abilityGained(int floor, String abilityId, String replacedAbilityId) {
        return new RunEvent(
            Type.ABILITY_GAINED, floor, null, null, requireText(abilityId, "abilityId"), replacedAbilityId, List.of(), null
        );
    }

    public static RunEvent rewardClaimed(int floor, String rewardId) {
        return new RunEvent(
            Type.REWARD_CLAIMED, floor, null, null, requireText(rewardId, "rewardId"), null, List.of(), null
        );
    }

    public static RunEvent rewardsDeclined(int floor, List<String> rewardIds) {
        return new RunEvent(Type.REWARDS_DECLINED, floor, null, null, null, null, rewardIds, null);
    }

    public static RunEvent breakthrough(int floor, int realm) {
        return new RunEvent(Type.BREAKTHROUGH, floor, null, null, null, null, List.of(), realm);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", type.name());
        map.put("floor", floor);
        if (nodeId != null) {
            map.put("nodeId", nodeId);
        }
        if (nodeCategory != null) {
            map.put("nodeCategory", nodeCategory);
        }
        if (rewardId != null) {
            map.put("rewardId", rewardId);
        }
        if (replacedAbilityId != null) {
            map.put("replacedAbilityId", replacedAbilityId);
        }
        if (!rewardIds.isEmpty()) {
            map.put("rewardIds", rewardIds);
        }
        if (realm != null) {
            map.put("realm", realm);
        }
        return map;
    }

    public static List<Map<String, Object>> toMaps(List<RunEvent> events) {
        List<Map<String, Object>> maps = new ArrayList<>(events.size());
        for (RunEvent event : events) {
            maps.add(event.toMap());
        }
        return List.copyOf(maps);
    }

    /**
     * Parses a persisted timeline; returns an empty list when {@code raw} is absent (older saves).
     */
    public static List<RunEvent> fromMaps(Object raw, String location) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new RunRestoreException(location, "Expected JSON array of run events");
        }
        List<RunEvent> events = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            String itemLocation = location + "[" + i + "]";
            if (!(list.get(i) instanceof Map<?, ?> map)) {
                throw new RunRestoreException(itemLocation, "Expected JSON object run event");
            }
            try {
                Type type = Type.valueOf(String.valueOf(map.get("type")).toUpperCase(Locale.ROOT));
                Object rawFloor = map.get("floor");
                if (!(rawFloor instanceof Number floorNumber)) {
                    throw new RunRestoreException(itemLocation + ".floor", "Expected integer floor");
                }
                List<String> rewardIds = new ArrayList<>();
                if (map.get("rewardIds") instanceof List<?> ids) {
                    for (Object id : ids) {
                        rewardIds.add(String.valueOf(id));
                    }
                }
                Integer realm = map.get("realm") instanceof Number number ? number.intValue() : null;
                events.add(new RunEvent(
                    type,
                    floorNumber.intValue(),
                    optionalText(map.get("nodeId")),
                    optionalText(map.get("nodeCategory")),
                    optionalText(map.get("rewardId")),
                    optionalText(map.get("replacedAbilityId")),
                    rewardIds,
                    realm
                ));
            } catch (IllegalArgumentException exception) {
                throw new RunRestoreException(itemLocation, "Invalid run event: " + exception.getMessage(), exception);
            }
        }
        return List.copyOf(events);
    }

    private static String optionalText(Object raw) {
        return raw instanceof String text && !text.isBlank() ? text : null;
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}

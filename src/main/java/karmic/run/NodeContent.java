package karmic.run;

import karmic.engine.EngineContracts.NodeCategory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public record NodeContent(
    String nodeId,
    int floor,
    NodeCategory category,
    String contentId,
    Map<String, Object> details
) {
    public NodeContent {
        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("nodeId must not be blank");
        }
        if (floor < 1) {
            throw new IllegalArgumentException("floor must be at least 1");
        }
        Objects.requireNonNull(category, "category must not be null");
        if (contentId == null || contentId.isBlank()) {
            throw new IllegalArgumentException("contentId must not be blank");
        }
        details = details == null
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }
}

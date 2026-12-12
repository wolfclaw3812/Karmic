package karmic.meta;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CompletedRunRecord(
    String runId,
    long seed,
    List<String> abilities,
    List<String> talents,
    int finalHp,
    int maxHp,
    List<String> nodesEntered,
    RunOutcome outcome,
    long completedAtEpochMillis,
    boolean favorited,
    Map<String, Object> extraDetails
) {
    public CompletedRunRecord {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId must not be blank");
        }
        if (maxHp < 1) {
            throw new IllegalArgumentException("maxHp must be at least 1");
        }
        if (finalHp < 0 || finalHp > maxHp) {
            throw new IllegalArgumentException("finalHp must be in 0..maxHp");
        }
        Objects.requireNonNull(outcome, "outcome must not be null");
        abilities = abilities == null ? List.of() : List.copyOf(abilities);
        talents = talents == null ? List.of() : List.copyOf(talents);
        nodesEntered = nodesEntered == null ? List.of() : List.copyOf(nodesEntered);
        extraDetails = extraDetails == null
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(extraDetails));
    }

    public CompletedRunRecord withFavorited(boolean favorited) {
        return new CompletedRunRecord(
            runId,
            seed,
            abilities,
            talents,
            finalHp,
            maxHp,
            nodesEntered,
            outcome,
            completedAtEpochMillis,
            favorited,
            extraDetails
        );
    }
}

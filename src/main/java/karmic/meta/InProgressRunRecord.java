package karmic.meta;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import karmic.engine.EngineContracts.Element;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InProgressRunRecord(
    String runId,
    long seed,
    int currentFloor,
    int currentColumn,
    String currentNodeId,
    int realm,
    int currentHp,
    int maxHp,
    double speed,
    Map<Element, Integer> spiritRoots,
    int cultivationPoints,
    int karmaEarnedInRun,
    List<String> activeTalentIds,
    List<String> activeUpgradeIds,
    List<String> activeDifficultyModifierIds,
    List<String> activeAbilityIds,
    List<String> passiveAbilityIds,
    List<String> nodesEntered,
    Map<String, Object> extraState
) {
    public InProgressRunRecord {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId must not be blank");
        }
        if (currentFloor < 1) {
            throw new IllegalArgumentException("currentFloor must be at least 1");
        }
        if (realm < 1 || realm > 5) {
            throw new IllegalArgumentException("realm must be in 1..5");
        }
        if (maxHp < 1) {
            throw new IllegalArgumentException("maxHp must be at least 1");
        }
        if (currentHp < 0 || currentHp > maxHp) {
            throw new IllegalArgumentException("currentHp must be in 0..maxHp");
        }
        if (!Double.isFinite(speed) || speed < 0) {
            throw new IllegalArgumentException("speed must be finite and non-negative");
        }
        if (cultivationPoints < 0) {
            throw new IllegalArgumentException("cultivationPoints must be non-negative");
        }
        if (karmaEarnedInRun < 0) {
            throw new IllegalArgumentException("karmaEarnedInRun must be non-negative");
        }
        spiritRoots = spiritRoots == null ? Map.of() : Map.copyOf(spiritRoots);
        activeTalentIds = activeTalentIds == null ? List.of() : List.copyOf(activeTalentIds);
        activeUpgradeIds = activeUpgradeIds == null ? List.of() : List.copyOf(activeUpgradeIds);
        activeDifficultyModifierIds = activeDifficultyModifierIds == null
            ? List.of()
            : List.copyOf(activeDifficultyModifierIds);
        activeAbilityIds = activeAbilityIds == null ? List.of() : List.copyOf(activeAbilityIds);
        passiveAbilityIds = passiveAbilityIds == null ? List.of() : List.copyOf(passiveAbilityIds);
        nodesEntered = nodesEntered == null ? List.of() : List.copyOf(nodesEntered);
        extraState = extraState == null
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(extraState));
    }
}

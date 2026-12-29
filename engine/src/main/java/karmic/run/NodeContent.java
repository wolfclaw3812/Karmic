package karmic.run;

import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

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

    public static NodeContent forNonCombatEncounter(
        String nodeId,
        int floor,
        NonCombatEncounterDefinition encounter
    ) {
        Objects.requireNonNull(encounter, "encounter must not be null");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("encounterId", encounter.id());
        details.put("encounterName", encounter.name());
        details.put("encounter", encounter);
        return new NodeContent(
            nodeId,
            floor,
            NodeCategory.ENCOUNTER,
            "encounter-floor-" + floor + "-id-" + encounter.id(),
            details
        );
    }

    public static NodeContent forEnemyEncounter(
        String nodeId,
        int floor,
        EnemyEncounterDefinition encounter
    ) {
        return forEnemyEncounter(nodeId, floor, NodeCategory.COMBAT, encounter);
    }

    public static NodeContent forEnemyEncounter(
        String nodeId,
        int floor,
        NodeCategory category,
        EnemyEncounterDefinition encounter
    ) {
        Objects.requireNonNull(category, "category must not be null");
        if (!category.isCombat()) {
            throw new IllegalArgumentException("Enemy encounter content requires a combat category, got: " + category);
        }
        Objects.requireNonNull(encounter, "encounter must not be null");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("enemyEncounterId", encounter.id());
        details.put("enemyEncounterName", encounter.name());
        details.put("enemyEncounter", encounter);
        String prefix = category == NodeCategory.BOSS ? "boss-encounter-floor-" : "enemy-encounter-floor-";
        return new NodeContent(
            nodeId,
            floor,
            category,
            prefix + floor + "-id-" + encounter.id(),
            details
        );
    }

    public static NodeContent unavailableCombat(
        String nodeId,
        int floor,
        String reason
    ) {
        return unavailableCombat(nodeId, floor, NodeCategory.COMBAT, reason);
    }

    public static NodeContent unavailableCombat(
        String nodeId,
        int floor,
        NodeCategory category,
        String reason
    ) {
        Objects.requireNonNull(category, "category must not be null");
        if (!category.isCombat()) {
            throw new IllegalArgumentException("Unavailable combat content requires a combat category, got: " + category);
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
        return new NodeContent(
            nodeId,
            floor,
            category,
            "combat-unavailable-floor-" + floor,
            Map.of("combatUnavailableReason", reason)
        );
    }

    public Optional<Integer> encounterId() {
        Object raw = details.get("encounterId");
        return raw instanceof Integer id ? Optional.of(id) : Optional.empty();
    }

    public Optional<Integer> enemyEncounterId() {
        Object raw = details.get("enemyEncounterId");
        return raw instanceof Integer id ? Optional.of(id) : Optional.empty();
    }

    public Optional<NonCombatEncounterDefinition> nonCombatEncounter() {
        Object raw = details.get("encounter");
        return raw instanceof NonCombatEncounterDefinition def ? Optional.of(def) : Optional.empty();
    }

    public Optional<EnemyEncounterDefinition> enemyEncounter() {
        Object raw = details.get("enemyEncounter");
        return raw instanceof EnemyEncounterDefinition def ? Optional.of(def) : Optional.empty();
    }

    public Optional<String> combatUnavailableReason() {
        Object raw = details.get("combatUnavailableReason");
        return raw instanceof String reason ? Optional.of(reason) : Optional.empty();
    }

    public boolean isCombatUnavailable() {
        return combatUnavailableReason().isPresent();
    }
}

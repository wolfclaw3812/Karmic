package karmic.run;

import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterPoolLoader;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Generates exact node contents when a Floor is generated.
 * Generated contents remain hidden until the player enters the node.
 */
@FunctionalInterface
public interface NodeContentGenerator {
    NodeContent generate(int floor, FloorMapGenerator.Node node, GameRandom random);

    /** Placeholder generator retained for non-combat content not yet wired to a data pool. */
    static NodeContentGenerator deferredPlaceholder() {
        return (floor, node, random) -> new NodeContent(
            node.id(),
            floor,
            node.category(),
            node.category().name().toLowerCase() + "-placeholder-" + node.id(),
            Map.of("deferred", true)
        );
    }

    static NodeContentGenerator weightedCombatEncounters(
        Map<Integer, List<EnemyEncounterDefinition>> floorPools
    ) {
        return weightedCombatEncounters(floorPools, Map.of());
    }

    static NodeContentGenerator weightedCombatEncounters(
        Map<Integer, List<EnemyEncounterDefinition>> floorPools,
        Map<Integer, List<EnemyEncounterDefinition>> bossFloorPools
    ) {
        Objects.requireNonNull(floorPools, "floorPools must not be null");
        Objects.requireNonNull(bossFloorPools, "bossFloorPools must not be null");
        NodeContentGenerator fallback = deferredPlaceholder();
        return (floor, node, random) -> {
            if (node.category() == null || !node.category().isCombat()) {
                return fallback.generate(floor, node, random);
            }
            if (node.category() == NodeCategory.BOSS) {
                List<EnemyEncounterDefinition> bossPool = bossFloorPools.getOrDefault(floor, List.of());
                List<EnemyEncounterDefinition> effectivePool =
                    EnemyEncounterPoolLoader.countSelectableEncounters(bossPool) > 0
                        ? bossPool
                        : floorPools.getOrDefault(floor, List.of());
                return EnemyEncounterPoolLoader.selectWeighted(effectivePool, random)
                    .map(encounter -> NodeContent.forEnemyEncounter(node.id(), floor, NodeCategory.BOSS, encounter))
                    .orElseGet(() -> NodeContent.unavailableCombat(
                        node.id(),
                        floor,
                        NodeCategory.BOSS,
                        "No positive-weight boss or fallback enemy encounter is available for floor " + floor
                            + " (boss node " + node.id() + ")"
                    ));
            }
            List<EnemyEncounterDefinition> pool = floorPools.getOrDefault(floor, List.of());
            return EnemyEncounterPoolLoader.selectWeighted(pool, random)
                .map(encounter -> NodeContent.forEnemyEncounter(node.id(), floor, NodeCategory.COMBAT, encounter))
                .orElseGet(() -> NodeContent.unavailableCombat(
                    node.id(),
                    floor,
                    NodeCategory.COMBAT,
                    "No positive-weight enemy encounter is available for floor " + floor
                        + " (combat node " + node.id() + ")"
                ));
        };
    }
}

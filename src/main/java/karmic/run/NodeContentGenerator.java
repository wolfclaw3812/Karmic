package karmic.run;

import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;

import java.util.Map;

/**
 * Generates exact node contents when a Floor is generated.
 * Generated contents remain hidden until the player enters the node.
 */
@FunctionalInterface
public interface NodeContentGenerator {
    NodeContent generate(int floor, FloorMapGenerator.Node node, GameRandom random);

    /**
     * Placeholder generator used while per-Floor enemy and non-combat encounter pools remain deferred.
     */
    static NodeContentGenerator deferredPlaceholder() {
        return (floor, node, random) -> new NodeContent(
            node.id(),
            floor,
            node.category(),
            node.category().name().toLowerCase() + "-placeholder-" + node.id(),
            Map.of("deferred", true)
        );
    }
}

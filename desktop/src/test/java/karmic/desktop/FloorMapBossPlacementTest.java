package karmic.desktop;

import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class FloorMapBossPlacementTest {
    private static final FloorMapGenerator.MapConfig MAP_CONFIG = new FloorMapGenerator.MapConfig(4, 4, 2, 3, 1, 2);

    private static List<FloorMapGenerator.FloorMap> maps;

    @BeforeAll
    static void generateStandardRun() {
        maps = new FloorMapGenerator().generateRunMaps(
            FloorMapGenerator.STANDARD_TOTAL_FLOORS,
            new GameRandom(42L),
            MAP_CONFIG,
            FloorMapGenerator.defaultCategoryWeights()
        );
    }

    @Test
    void generatesOneMapPerFloor() {
        assertEquals(FloorMapGenerator.STANDARD_TOTAL_FLOORS, maps.size());
    }

    @Test
    void floorEndNodeIsAlwaysBoss() {
        for (FloorMapGenerator.FloorMap map : maps) {
            assertEquals(NodeCategory.BOSS, map.end().category());
        }
    }

    @Test
    void regularColumnNodesNeverRollBoss() {
        for (FloorMapGenerator.FloorMap map : maps) {
            for (List<FloorMapGenerator.Node> column : map.columns()) {
                for (FloorMapGenerator.Node node : column) {
                    assertNotEquals(NodeCategory.BOSS, node.category());
                }
            }
        }
    }

    @Test
    void rejectsBossWeightForRegularColumns() {
        Map<NodeCategory, Integer> weights = new EnumMap<>(FloorMapGenerator.defaultCategoryWeights());
        weights.put(NodeCategory.BOSS, 10);

        assertThrows(
            IllegalArgumentException.class,
            () -> new FloorMapGenerator().generate(1, new GameRandom(1L), MAP_CONFIG, weights)
        );
    }
}

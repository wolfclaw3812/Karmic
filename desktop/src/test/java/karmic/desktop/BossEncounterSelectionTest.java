package karmic.desktop;

import karmic.data.EngineDataBootstrap;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.run.NodeContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static karmic.desktop.LiveDataFixture.encounter;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which floor-1 pool a BOSS node draws from depending on which pools are authored. */
final class BossEncounterSelectionTest {
    private static final int REGULAR_ENCOUNTER_ID = 10;
    private static final int BOSS_ENCOUNTER_ID = 99;
    private static final FloorMapGenerator.Node REGULAR_NODE =
        new FloorMapGenerator.Node("f1-c1", 1, 0, NodeCategory.COMBAT);
    private static final FloorMapGenerator.Node BOSS_NODE =
        new FloorMapGenerator.Node("floor-1-end", 2, 0, NodeCategory.BOSS);

    @TempDir
    Path tempRoot;

    @BeforeEach
    void copyLiveData() throws IOException {
        LiveDataFixture.copyLiveProjectData(tempRoot);
    }

    @Test
    void loadsAuthoredBossPool() throws IOException {
        EngineDataBootstrap bootstrap = bootstrap(true, true);

        assertEquals(1, bootstrap.validBossEncounterPools().get(1).size());
    }

    @Test
    void regularCombatNodeUsesRegularPoolEvenWhenBossPoolIsAuthored() throws IOException {
        NodeContent content = generate(bootstrap(true, true), REGULAR_NODE);

        assertEquals(NodeCategory.COMBAT, content.category());
        assertEquals(REGULAR_ENCOUNTER_ID, content.enemyEncounter().orElseThrow().id());
    }

    @Test
    void bossNodeUsesBossPoolWhenAuthored() throws IOException {
        NodeContent content = generate(bootstrap(true, true), BOSS_NODE);

        assertEquals(NodeCategory.BOSS, content.category());
        assertEquals(BOSS_ENCOUNTER_ID, content.enemyEncounter().orElseThrow().id());
    }

    @Test
    void bossNodeFallsBackToRegularPoolWhenBossPoolIsEmpty() throws IOException {
        EngineDataBootstrap bootstrap = bootstrap(true, false);
        NodeContent content = generate(bootstrap, BOSS_NODE);

        assertTrue(bootstrap.isFloorBossCombatAvailable(1));
        assertEquals(NodeCategory.BOSS, content.category());
        assertEquals(REGULAR_ENCOUNTER_ID, content.enemyEncounter().orElseThrow().id());
    }

    @Test
    void bossNodeIsUnavailableWhenBothPoolsAreEmpty() throws IOException {
        EngineDataBootstrap bootstrap = bootstrap(false, false);
        NodeContent content = generate(bootstrap, BOSS_NODE);

        assertFalse(bootstrap.isFloorBossCombatAvailable(1));
        assertEquals(NodeCategory.BOSS, content.category());
        assertTrue(content.isCombatUnavailable());
    }

    private EngineDataBootstrap bootstrap(boolean regularAuthored, boolean bossAuthored) throws IOException {
        if (regularAuthored) {
            LiveDataFixture.writeEnemyPool(tempRoot, 1, encounter(REGULAR_ENCOUNTER_ID, "Regular Guard", 5, 3));
        } else {
            LiveDataFixture.writeEnemyPool(tempRoot, 1);
        }
        if (bossAuthored) {
            LiveDataFixture.writeBossPool(tempRoot, 1, encounter(BOSS_ENCOUNTER_ID, "Floor 1 Boss", 5, 2));
        } else {
            LiveDataFixture.writeBossPool(tempRoot, 1);
        }
        return EngineDataBootstrap.start(tempRoot);
    }

    private static NodeContent generate(EngineDataBootstrap bootstrap, FloorMapGenerator.Node node) {
        return bootstrap.nodeContentGenerator().generate(1, node, new GameRandom(7L));
    }
}

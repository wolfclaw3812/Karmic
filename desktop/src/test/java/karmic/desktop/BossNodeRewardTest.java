package karmic.desktop;

import karmic.combat.CombatSession;
import karmic.data.EngineDataBootstrap;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.meta.MetaProgressionState;
import karmic.run.CombatResolution;
import karmic.run.RewardQuality;
import karmic.run.RunConfig;
import karmic.run.RunPhase;
import karmic.run.RunSession;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static karmic.desktop.LiveDataFixture.encounter;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Floor-1 run on a minimal map: one regular combat node, then the BOSS floor-end node. */
final class BossNodeRewardTest {
    private static final int REGULAR_ENCOUNTER_ID = 10;
    private static final int BOSS_ENCOUNTER_ID = 99;
    private static final String BOSS_NODE_ID = "floor-1-end";

    @TempDir
    static Path tempRoot;

    private static EngineDataBootstrap bootstrap;
    private static RunConfig shortConfig;

    private MetaProgressionState meta;
    private RunSession run;

    @BeforeAll
    static void bootstrapWithRegularAndBossPools() throws IOException {
        LiveDataFixture.copyLiveProjectData(tempRoot);
        LiveDataFixture.writeEnemyPool(tempRoot, 1, encounter(REGULAR_ENCOUNTER_ID, "Regular Guard", 5, 3));
        LiveDataFixture.writeBossPool(tempRoot, 1, encounter(BOSS_ENCOUNTER_ID, "Floor 1 Boss", 5, 2));
        bootstrap = EngineDataBootstrap.start(tempRoot);
        shortConfig = LiveDataFixture.withMapConfig(
            LiveDataFixture.singleCategoryConfig(bootstrap.runConfig(), NodeCategory.COMBAT),
            LiveDataFixture.minimalMap()
        );
    }

    @BeforeEach
    void startRun() {
        meta = new MetaProgressionState(bootstrap.upgradeTree());
        run = LiveDataFixture.createRun(
            bootstrap, "boss-node-test", 1234L, meta, shortConfig, LiveDataFixture.NO_SPIRIT_ROOTS
        );
    }

    @Test
    void regularCombatVictoryOffersMediumReward() {
        String regularNodeId = run.availableNextNodeIds().getFirst();
        run.enterNode(regularNodeId);
        assertEquals(REGULAR_ENCOUNTER_ID, run.revealedEnemyEncounter(regularNodeId).orElseThrow().id());

        run.resolveCombat(CombatResolution.victory(run.currentHp()));

        assertEquals(RewardQuality.MEDIUM, run.pendingRewardOffering().orElseThrow().quality());
    }

    @Test
    void floorEndNodeFollowsRegularNodeAndIsBoss() {
        clearRegularNode();

        assertEquals(BOSS_NODE_ID, run.availableNextNodeIds().getFirst());
        assertEquals(NodeCategory.BOSS, run.currentFloorMap().findNode(BOSS_NODE_ID).orElseThrow().category());
    }

    @Test
    void enteringBossNodeRevealsBossPoolEncounter() {
        clearRegularNode();
        run.enterNode(BOSS_NODE_ID);

        assertEquals(BOSS_ENCOUNTER_ID, run.revealedEnemyEncounter(BOSS_NODE_ID).orElseThrow().id());
    }

    @Test
    void restoredBossNodeStartsBossEncounterCombat() throws IOException {
        RunSession restored = enterBossNodeAndRestore();

        CombatSession bossCombat = bootstrap.startCombatForCurrentNode(restored, "Hero");

        assertEquals(BOSS_ENCOUNTER_ID, bossCombat.snapshot().encounterId());
    }

    @Test
    void bossVictoryAfterRestoreOffersExceptionalReward() throws IOException {
        RunSession restored = enterBossNodeAndRestore();
        bootstrap.startCombatForCurrentNode(restored, "Hero");

        restored.resolveCombat(CombatResolution.victory(restored.currentHp()));

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, restored.phase());
        assertEquals(RewardQuality.EXCEPTIONAL, restored.pendingRewardOffering().orElseThrow().quality());
    }

    @Test
    void decliningBossRewardAdvancesToNextFloor() throws IOException {
        RunSession restored = enterBossNodeAndRestore();
        bootstrap.startCombatForCurrentNode(restored, "Hero");
        restored.resolveCombat(CombatResolution.victory(restored.currentHp()));

        restored.declineRewards();

        assertEquals(2, restored.currentFloor());
        assertEquals(RunPhase.BETWEEN_NODES, restored.phase());
    }

    private void clearRegularNode() {
        run.enterNode(run.availableNextNodeIds().getFirst());
        run.resolveCombat(CombatResolution.victory(run.currentHp()));
        run.declineRewards();
    }

    private RunSession enterBossNodeAndRestore() throws IOException {
        clearRegularNode();
        run.enterNode(BOSS_NODE_ID);
        return LiveDataFixture.saveAndRestore(
            tempRoot.resolve("saves").resolve("boss-checkpoint.json"), bootstrap, run, meta, shortConfig
        );
    }
}

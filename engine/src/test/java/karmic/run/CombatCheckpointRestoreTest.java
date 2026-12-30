package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunHistory;
import karmic.meta.UpgradeTree;
import karmic.run.RunPersistenceTestSupport.Continued;
import karmic.run.RunSaveCoordinator.RunDependencies;
import karmic.meta.SaveDataStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.run.RunPersistenceTestSupport.buildAbilityCatalog;
import static karmic.run.RunPersistenceTestSupport.buildRewardPools;
import static karmic.run.RunPersistenceTestSupport.newSimpleSession;
import static karmic.run.RunPersistenceTestSupport.saveAndContinue;
import static karmic.run.RunPersistenceTestSupport.twoColumnConfig;
import static org.junit.jupiter.api.Assertions.*;

/** Mid-combat and mid-reward-modal checkpoints restore exactly (Slay-the-Spire style). */
final class CombatCheckpointRestoreTest {

    private static final RunConfig CONFIG = twoColumnConfig(2, NodeCategory.COMBAT, 2, List.of(20, 60, 120, 200));

    @TempDir
    Path tempDir;

    private final RunSaveCoordinator coordinator = new RunSaveCoordinator(new SaveDataStore());
    private final RunHistory history = new RunHistory();
    private RunDependencies deps;
    private Path saveFile;
    private MetaProgressionState meta;
    private RunSession combatRun;
    private String combatNodeId;
    private long preCombatRngState;

    @BeforeEach
    void enterCombatNode() {
        Map<String, Ability> abilityCatalog = buildAbilityCatalog();
        RewardPoolCatalog rewardPools = buildRewardPools();
        deps = RunDependencies.minimal(CONFIG, rewardPools, abilityCatalog);
        saveFile = tempDir.resolve("combat-ckpt.json");
        meta = new MetaProgressionState(UpgradeTree.empty());
        combatRun = newSimpleSession("combat-ckpt", 501L, CONFIG, meta, rewardPools, abilityCatalog, null);
        combatNodeId = combatRun.availableNextNodeIds().getFirst();
        combatRun.enterNode(combatNodeId);
        preCombatRngState = combatRun.random().state();
    }

    /** Checkpoints at combat start, then advances RNG mid-fight before "quitting" without saving. */
    private Continued quitMidCombatAndContinue() throws IOException {
        coordinator.saveCheckpoint(saveFile, combatRun, meta, history);
        for (int i = 0; i < 25; i++) {
            combatRun.random().nextInt(100);
        }
        var loaded = coordinator.store().load(saveFile).orElseThrow();
        MetaProgressionState restoredMeta = loaded.toMetaProgressionState(UpgradeTree.empty());
        RunSession restored = assertInstanceOf(
            RunSaveCoordinator.ContinueRunResult.Restored.class,
            coordinator.tryContinueRun(saveFile, loaded, restoredMeta, deps)
        ).session();
        return new Continued(restored, restoredMeta);
    }

    private Continued winAndRestoreAtRewardModal() throws IOException {
        Continued resumedCombat = quitMidCombatAndContinue();
        resumedCombat.session().resolveCombat(CombatResolution.victory(85, Set.of("grow_strike")));
        return saveAndContinue(coordinator, saveFile, resumedCombat.session(), resumedCombat.meta(), history, deps);
    }

    private Continued restoreAtStandaloneRewardModal() throws IOException {
        Continued atReward = winAndRestoreAtRewardModal();
        RunSession session = atReward.session();
        session.claimReward(session.pendingRewardOffering().orElseThrow().choices().getFirst().id());
        session.offerStandaloneRewards(RewardQuality.LOW);
        return saveAndContinue(coordinator, saveFile, session, atReward.meta(), history, deps);
    }

    @Test
    void midCombatRestoreResumesResolvingTheSameNode() throws IOException {
        RunSession resumed = quitMidCombatAndContinue().session();

        assertEquals(RunPhase.RESOLVING_NODE, resumed.phase());
        assertEquals(combatNodeId, resumed.currentNodeId());
    }

    @Test
    void midCombatRestoreRewindsRngToCheckpointState() throws IOException {
        RunSession resumed = quitMidCombatAndContinue().session();

        assertEquals(preCombatRngState, resumed.random().state());
    }

    @Test
    void rewardModalRestorePreservesNodeCompletingOffering() throws IOException {
        Continued resumedCombat = quitMidCombatAndContinue();
        resumedCombat.session().resolveCombat(CombatResolution.victory(85, Set.of("grow_strike")));
        RewardSelector.RewardOffering expectedOffering = resumedCombat.session().pendingRewardOffering().orElseThrow();

        RunSession atReward = saveAndContinue(
            coordinator, saveFile, resumedCombat.session(), resumedCombat.meta(), history, deps
        ).session();

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, atReward.phase());
        assertTrue(atReward.pendingRewardCompletesNode());
        assertEquals(expectedOffering, atReward.pendingRewardOffering().orElseThrow());
    }

    @Test
    void claimingRestoredRewardReturnsBetweenNodes() throws IOException {
        RunSession atReward = winAndRestoreAtRewardModal().session();

        atReward.claimReward(atReward.pendingRewardOffering().orElseThrow().choices().getFirst().id());

        assertEquals(RunPhase.BETWEEN_NODES, atReward.phase());
    }

    @Test
    void standaloneRewardRestoreKeepsItNonNodeCompleting() throws IOException {
        RunSession standalone = restoreAtStandaloneRewardModal().session();

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, standalone.phase());
        assertFalse(standalone.pendingRewardCompletesNode());
    }

    @Test
    void decliningRestoredStandaloneRewardDoesNotRetriggerNodeCompletion() throws IOException {
        RunSession standalone = restoreAtStandaloneRewardModal().session();
        int sublimityBeforeDecline = standalone.spiritStacks(SpiritCategory.SUBLIMITY);

        standalone.declineRewards();

        assertEquals(RunPhase.BETWEEN_NODES, standalone.phase());
        assertEquals(sublimityBeforeDecline, standalone.spiritStacks(SpiritCategory.SUBLIMITY),
            "Declining a standalone reward must NOT trigger ON_NODE_COMPLETED a second time");
    }
}

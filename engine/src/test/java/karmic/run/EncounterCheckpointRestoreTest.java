package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Reward;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunHistory;
import karmic.meta.SaveDataStore;
import karmic.meta.UpgradeTree;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import karmic.run.RunPersistenceTestSupport.Continued;
import karmic.run.RunSaveCoordinator.RunDependencies;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static karmic.run.RunPersistenceTestSupport.buildAbilityCatalog;
import static karmic.run.RunPersistenceTestSupport.buildEncounterPools;
import static karmic.run.RunPersistenceTestSupport.buildRewardPools;
import static karmic.run.RunPersistenceTestSupport.newSimpleSession;
import static karmic.run.RunPersistenceTestSupport.saveAndContinue;
import static karmic.run.RunPersistenceTestSupport.twoColumnConfig;
import static org.junit.jupiter.api.Assertions.*;

/** Lazily drawn ENCOUNTER nodes and encounter-triggered combat handoffs survive checkpoints. */
final class EncounterCheckpointRestoreTest {

    private static final RunConfig CONFIG = twoColumnConfig(2, NodeCategory.ENCOUNTER, 2, List.of(20, 60, 120, 200));
    private static final Reward CUSTOM_REWARD = new Reward("card_water_1", 10.0, Map.of(Element.WATER, 0.5));
    private static final int TRIGGERED_ENEMY_ENCOUNTER_ID = 77;

    @TempDir
    Path tempDir;

    private final RunSaveCoordinator coordinator = new RunSaveCoordinator(new SaveDataStore());
    private final RunHistory history = new RunHistory();
    private RunDependencies deps;
    private Path saveFile;
    private MetaProgressionState meta;
    private RunSession encounterRun;
    private String encounterNodeId;

    @BeforeEach
    void enterEncounterNode() {
        Map<String, Ability> abilityCatalog = buildAbilityCatalog();
        RewardPoolCatalog rewardPools = buildRewardPools();
        Map<Integer, List<NonCombatEncounterDefinition>> encounterPools = buildEncounterPools(2);
        deps = RunDependencies.withEncounterPools(CONFIG, rewardPools, abilityCatalog, encounterPools);
        saveFile = tempDir.resolve("enc-ckpt.json");
        meta = new MetaProgressionState(UpgradeTree.empty());
        encounterRun = newSimpleSession("enc-ckpt", 808L, CONFIG, meta, rewardPools, abilityCatalog, encounterPools);
        encounterNodeId = encounterRun.availableNextNodeIds().getFirst();
        encounterRun.enterNode(encounterNodeId);
    }

    private Continued restoreAtDecisionPrompt() throws IOException {
        return saveAndContinue(coordinator, saveFile, encounterRun, meta, history, deps);
    }

    private static void triggerEnemyEncounterWithBonusReward(RunSession session) {
        session.resolveEncounter(EncounterResolution.triggerEnemyEncounter(
            TRIGGERED_ENEMY_ENCOUNTER_ID,
            -5,
            Map.of(Element.WATER, 4),
            6,
            List.of(CUSTOM_REWARD)
        ));
    }

    private RunSession restoreMidCombatHandoff() throws IOException {
        Continued atPrompt = restoreAtDecisionPrompt();
        triggerEnemyEncounterWithBonusReward(atPrompt.session());
        return saveAndContinue(coordinator, saveFile, atPrompt.session(), atPrompt.meta(), history, deps).session();
    }

    @Test
    void decisionPromptRestorePreservesDrawnEncounter() throws IOException {
        NonCombatEncounterDefinition drawn = encounterRun.revealedEncounter(encounterNodeId).orElseThrow();

        RunSession restored = restoreAtDecisionPrompt().session();

        assertEquals(drawn, restored.revealedEncounter(encounterNodeId).orElseThrow());
    }

    @Test
    void triggeringEnemyEncounterStagesPendingFightOnRestoredRun() throws IOException {
        RunSession restored = restoreAtDecisionPrompt().session();

        triggerEnemyEncounterWithBonusReward(restored);

        assertEquals(RunPhase.RESOLVING_NODE, restored.phase());
        assertEquals(TRIGGERED_ENEMY_ENCOUNTER_ID, restored.pendingTriggeredEnemyEncounterId().orElseThrow());
    }

    @Test
    void handoffRestorePreservesPendingFightAndBonusRewards() throws IOException {
        RunSession handoff = restoreMidCombatHandoff();

        assertEquals(TRIGGERED_ENEMY_ENCOUNTER_ID, handoff.pendingTriggeredEnemyEncounterId().orElseThrow());
        assertEquals(List.of(CUSTOM_REWARD), handoff.pendingTriggeredEncounterRewards());
    }

    @Test
    void winningRestoredHandoffOffersMediumCombatRewardFirst() throws IOException {
        RunSession handoff = restoreMidCombatHandoff();

        handoff.resolveCombat(CombatResolution.victory(80));

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, handoff.phase());
        assertEquals(RewardQuality.MEDIUM, handoff.pendingRewardOffering().orElseThrow().quality());
    }

    @Test
    void bonusRewardsAreOfferedAfterMediumRewardThenNodeCompletes() throws IOException {
        RunSession handoff = restoreMidCombatHandoff();
        handoff.resolveCombat(CombatResolution.victory(80));

        handoff.declineRewards();
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, handoff.phase());
        assertEquals(List.of(CUSTOM_REWARD), handoff.pendingRewardOffering().orElseThrow().choices());

        handoff.declineRewards();
        assertEquals(RunPhase.BETWEEN_NODES, handoff.phase());
    }
}

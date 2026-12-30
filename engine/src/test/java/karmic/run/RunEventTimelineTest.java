package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Reward;
import karmic.meta.CompletedRunRecord;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunHistory;
import karmic.meta.SaveDataStore;
import karmic.meta.UpgradeTree;
import karmic.run.RunSaveCoordinator.RunDependencies;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static karmic.run.RunPersistenceTestSupport.buildAbilityCatalog;
import static karmic.run.RunPersistenceTestSupport.buildRewardPools;
import static karmic.run.RunPersistenceTestSupport.newSimpleSession;
import static karmic.run.RunPersistenceTestSupport.saveAndContinue;
import static karmic.run.RunPersistenceTestSupport.twoColumnConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Run event timeline: node entries, ability overwrites, and declines, through save/restore and export. */
final class RunEventTimelineTest {

    private static final RunConfig CONFIG = twoColumnConfig(2, NodeCategory.COMBAT, 2, List.of(20, 60, 120, 200));

    @TempDir
    Path tempDir;

    private final Map<String, Ability> abilityCatalog = buildAbilityCatalog();
    private final RewardPoolCatalog rewardPools = buildRewardPools();
    private MetaProgressionState meta;
    private RunSession run;
    private List<RunEvent> expectedEvents;

    /** Wins node 1 and claims an ability into slot 0, then wins node 2 and declines its offer. */
    @BeforeEach
    void playTwoCombatNodes() {
        meta = new MetaProgressionState(UpgradeTree.empty());
        run = newSimpleSession("timeline", 777L, CONFIG, meta, rewardPools, abilityCatalog, null);

        String firstNode = run.availableNextNodeIds().getFirst();
        run.enterNode(firstNode);
        run.resolveCombat(CombatResolution.victory(85));
        Reward picked = run.pendingRewardOffering().orElseThrow().choices().stream()
            .filter(choice -> abilityCatalog.containsKey(choice.id()))
            .findFirst()
            .orElseThrow();
        Ability pickedAbility = abilityCatalog.get(picked.id());
        String replacedId = (pickedAbility.type() == AbilityType.ACTIVE
            ? run.abilityLoadout().activeAbilities()
            : run.abilityLoadout().passiveAbilities()).getFirst().id();
        run.claimReward(picked.id(), 0);

        String secondNode = run.availableNextNodeIds().getFirst();
        run.enterNode(secondNode);
        run.resolveCombat(CombatResolution.victory(85));
        List<String> declinedIds = run.pendingRewardOffering().orElseThrow().choices().stream()
            .map(Reward::id)
            .toList();
        run.declineRewards();

        expectedEvents = List.of(
            RunEvent.nodeEntered(1, firstNode, "COMBAT"),
            RunEvent.abilityGained(1, picked.id(), replacedId),
            RunEvent.nodeEntered(1, secondNode, "COMBAT"),
            RunEvent.rewardsDeclined(1, declinedIds)
        );
    }

    private RunSession saveAndRestore() throws IOException {
        return saveAndContinue(
            new RunSaveCoordinator(new SaveDataStore()),
            tempDir.resolve("timeline.json"),
            run,
            meta,
            new RunHistory(),
            RunDependencies.minimal(CONFIG, rewardPools, abilityCatalog)
        ).session();
    }

    @Test
    void recordsNodeEntriesOverwritesAndDeclinesInOrder() {
        assertEquals(expectedEvents, run.runEvents());
    }

    @Test
    void timelineSurvivesSaveRestore() throws IOException {
        assertEquals(expectedEvents, saveAndRestore().runEvents());
    }

    @Test
    void timelineIsExportedInCompletedRunRecord() throws IOException {
        RunSession restored = saveAndRestore();

        restored.abandonRun();
        CompletedRunRecord completed = restored.toCompletedRunRecord(1L);

        assertEquals(expectedEvents, RunEvent.fromMaps(completed.extraDetails().get("runEvents"), "runEvents"));
    }
}

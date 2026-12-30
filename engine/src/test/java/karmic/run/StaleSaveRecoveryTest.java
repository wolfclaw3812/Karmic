package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.WarningLog;
import karmic.meta.MetaProgressionState;
import karmic.meta.PermanentUpgradeNode;
import karmic.meta.RunHistory;
import karmic.meta.SaveDataSnapshot;
import karmic.meta.SaveDataStore;
import karmic.meta.UpgradeTree;
import karmic.run.RunSaveCoordinator.ContinueRunResult;
import karmic.run.RunSaveCoordinator.RunDependencies;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static karmic.run.RunPersistenceTestSupport.buildAbilityCatalog;
import static karmic.run.RunPersistenceTestSupport.buildRewardPools;
import static karmic.run.RunPersistenceTestSupport.newSimpleSession;
import static karmic.run.RunPersistenceTestSupport.twoColumnConfig;
import static org.junit.jupiter.api.Assertions.*;

/** A save whose equipped card ("grow_strike") no longer exists in the ability catalog is stale. */
final class StaleSaveRecoveryTest {

    private static final RunConfig CONFIG = twoColumnConfig(7, NodeCategory.COMBAT, 3, List.of(30, 80, 150, 240));

    @TempDir
    Path tempDir;

    private final UpgradeTree tree = new UpgradeTree(List.of(
        new PermanentUpgradeNode("u1", "Upgrade 1", 10, List.of(), List.of())
    ));
    private Path saveFile;
    private Path warningFile;
    private RunSaveCoordinator coordinator;
    private RunDependencies driftedDeps;
    private SaveDataSnapshot loaded;
    private MetaProgressionState restoredMeta;
    private RunHistory restoredHistory;

    @BeforeEach
    void saveRunThenDropEquippedCardFromCatalog() throws IOException {
        MetaProgressionState meta = new MetaProgressionState(tree);
        meta.earnKarma(40); // 40 Karma, 40 Destiny

        Map<String, Ability> fullAbilities = buildAbilityCatalog();
        RewardPoolCatalog rewardPools = buildRewardPools();
        RunSession activeRun = newSimpleSession("stale-test", 909L, CONFIG, meta, rewardPools, fullAbilities, null);
        activeRun.enterNode(activeRun.availableNextNodeIds().getFirst());
        activeRun.resolveCombat(CombatResolution.victory(80));
        activeRun.declineRewards(); // Earns 3 Karma -> 43 Karma / 43 Destiny

        saveFile = tempDir.resolve("saves").resolve("profile.json");
        warningFile = tempDir.resolve("logs").resolve("warnings.log");
        coordinator = new RunSaveCoordinator(new SaveDataStore(), new WarningLog(warningFile));
        coordinator.saveCheckpoint(saveFile, activeRun, meta, new RunHistory());

        // Simulate data/abilities.json removing an equipped card.
        Map<String, Ability> driftedAbilities = new LinkedHashMap<>(fullAbilities);
        driftedAbilities.remove("grow_strike");
        driftedDeps = RunDependencies.minimal(CONFIG, rewardPools, driftedAbilities);

        loaded = coordinator.store().load(saveFile).orElseThrow();
        restoredMeta = loaded.toMetaProgressionState(tree);
        restoredHistory = loaded.toRunHistory();
    }

    @Test
    void reloadedMetaStillReportsRunInProgress() {
        assertTrue(restoredMeta.isInRun());
    }

    @Test
    void restoreOrThrowRaisesTypedExceptionNamingLocationAndMissingCard() {
        RunRestoreException ex = assertThrows(
            RunRestoreException.class,
            () -> coordinator.restoreOrThrow("profile.json", loaded.inProgressRun(), restoredMeta, driftedDeps)
        );

        assertEquals("abilityLoadout", ex.location());
        assertTrue(ex.getMessage().contains("grow_strike"));
    }

    @Test
    void tryContinueRunSurfacesStaleRunForTitleScreen() throws IOException {
        ContinueRunResult attempt = coordinator.tryContinueRun(saveFile, loaded, restoredMeta, driftedDeps);

        ContinueRunResult.StaleRun stale = assertInstanceOf(ContinueRunResult.StaleRun.class, attempt);
        assertEquals("stale-test", stale.staleRecord().runId());
        assertEquals("abilityLoadout", stale.error().location());
    }

    @Test
    void staleRestoreIsRecordedInWarningLogWithSourceAndLocation() throws IOException {
        coordinator.tryContinueRun(saveFile, loaded, restoredMeta, driftedDeps);

        String warnings = Files.readString(warningFile);
        assertTrue(warnings.contains("profile.json:abilityLoadout:"), "WarningLog must record source and location");
        assertTrue(warnings.contains("grow_strike"));
    }

    @Test
    void clearingStaleRunEndsRunWithoutUnearnedKarmaOrHistory() throws IOException {
        SaveDataSnapshot cleared = coordinator.clearStaleRun(saveFile, restoredMeta, restoredHistory);

        assertFalse(restoredMeta.isInRun());
        assertNull(cleared.inProgressRun());
        assertEquals(43, restoredMeta.karmaPoints());
        assertEquals(43, restoredMeta.destinyPoints());
        assertTrue(restoredHistory.recentNonFavoritedRuns().isEmpty());
    }

    @Test
    void clearingStaleRunUnlocksMetaProgression() throws IOException {
        coordinator.clearStaleRun(saveFile, restoredMeta, restoredHistory);

        assertTrue(restoredMeta.canPurchaseUpgrade("u1"));
    }

    @Test
    void clearedSaveIsNoLongerContinuableAfterReload() throws IOException {
        coordinator.clearStaleRun(saveFile, restoredMeta, restoredHistory);

        assertFalse(RunSaveCoordinator.hasContinuableRun(coordinator.store().load(saveFile).orElseThrow()));
    }
}

package karmic.meta;

import karmic.engine.EngineContracts.Element;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavePersistenceAndHistoryTest {
    private static final UpgradeTree TREE = new UpgradeTree(List.of(
        new PermanentUpgradeNode("u1", "Upgrade 1", 10, List.of(), List.of()),
        new PermanentUpgradeNode("u2", "Upgrade 2", 20, List.of("u1"), List.of())
    ));

    @TempDir
    Path tempDir;

    // --- Save round-trip ---

    @Test
    void savedKarmaAndDestinyPointsAreRestored() throws IOException {
        MetaProgressionState restoredMeta = saveAndLoad().loaded().toMetaProgressionState(TREE);
        assertEquals(85, restoredMeta.karmaPoints());
        assertEquals(70, restoredMeta.destinyPoints());
    }

    @Test
    void savedOwnedUpgradesAndModifierUnlockAreRestored() throws IOException {
        MetaProgressionState restoredMeta = saveAndLoad().loaded().toMetaProgressionState(TREE);
        assertEquals(Set.of("u1", "u2"), restoredMeta.ownedUpgradeIds());
        assertTrue(restoredMeta.difficultyModifiersUnlocked());
    }

    @Test
    void savedActiveDifficultyModifiersAreRestored() throws IOException {
        MetaProgressionState restoredMeta = saveAndLoad().loaded().toMetaProgressionState(TREE);
        assertEquals(Set.of("mod_alpha", "mod_beta"), restoredMeta.activeDifficultyModifierIds());
    }

    @Test
    void saveWithInProgressRunRestoresInRunFlag() throws IOException {
        assertTrue(saveAndLoad().loaded().toMetaProgressionState(TREE).isInRun());
    }

    @Test
    void savedInProgressRunRecordIsRestoredExactly() throws IOException {
        SavedProfile profile = saveAndLoad();
        assertNotNull(profile.loaded().inProgressRun());
        assertEquals(profile.inProgress(), profile.loaded().inProgressRun());
    }

    @Test
    void savedFavoritedRunsAreRestored() throws IOException {
        RunHistory restoredHistory = saveAndLoad().loaded().toRunHistory();
        assertEquals(1, restoredHistory.favoritedRuns().size());
        assertEquals("fav-1", restoredHistory.favoritedRuns().getFirst().runId());
    }

    @Test
    void savedRecentRunsAreRestoredWithEnteredNodes() throws IOException {
        RunHistory restoredHistory = saveAndLoad().loaded().toRunHistory();
        assertEquals(1, restoredHistory.recentNonFavoritedRuns().size());
        assertEquals("recent-1", restoredHistory.recentNonFavoritedRuns().getFirst().runId());
        assertEquals(List.of("Start", "Elite"), restoredHistory.recentNonFavoritedRuns().getFirst().nodesEntered());
    }

    private record SavedProfile(InProgressRunRecord inProgress, SaveDataSnapshot loaded) {}

    private SavedProfile saveAndLoad() throws IOException {
        MetaProgressionState meta = new MetaProgressionState(TREE);
        meta.earnKarma(100);
        meta.spendKarma(15);
        meta.purchaseUpgrade("u1");
        meta.purchaseUpgrade("u2");
        meta.activateDifficultyModifier("mod_alpha");
        meta.activateDifficultyModifier("mod_beta");

        InProgressRunRecord inProgress = new InProgressRunRecord(
            "run-active",
            987654L,
            3,
            5,
            "f3_c5_n2",
            2,
            145,
            200,
            50.0,
            Map.of(
                Element.METAL, 10,
                Element.WOOD, 20,
                Element.WATER, 30,
                Element.FIRE, 40,
                Element.EARTH, 50
            ),
            75,
            12,
            List.of("t1", "t2", "t3"),
            List.of("u1", "u2"),
            List.of("mod_alpha", "mod_beta"),
            List.of("strike", "defend"),
            List.of("iron_skin"),
            List.of("Floor 1 Start", "Combat 1", "Bounty 2"),
            Map.of("customFlag", true)
        );

        RunHistory history = new RunHistory();
        history.recordCompletedRun(new CompletedRunRecord(
            "fav-1",
            111L,
            List.of("strike"),
            List.of("t1", "t2", "t3"),
            80,
            100,
            List.of("Start", "Boss"),
            RunOutcome.VICTORY,
            1_000L,
            true,
            Map.of()
        ));
        history.recordCompletedRun(new CompletedRunRecord(
            "recent-1",
            222L,
            List.of("defend"),
            List.of("t1", "t4", "t5"),
            0,
            100,
            List.of("Start", "Elite"),
            RunOutcome.DEFEAT,
            2_000L,
            false,
            Map.of()
        ));

        SaveDataStore store = new SaveDataStore();
        Path saveFile = tempDir.resolve("saves").resolve("profile.json");
        store.save(saveFile, SaveDataSnapshot.fromState(meta, inProgress, history));
        return new SavedProfile(inProgress, store.load(saveFile).orElseThrow());
    }

    // --- Run history retention ---

    /** 5 favorited runs followed by 115 non-favorited runs (run-1 .. run-115). */
    private static RunHistory historyWithOverflowingRecentRuns() {
        RunHistory history = new RunHistory();
        for (int i = 1; i <= 5; i++) {
            history.recordCompletedRun(runRecord("fav-" + i, i, true));
        }
        for (int i = 1; i <= 115; i++) {
            history.recordCompletedRun(runRecord("run-" + i, 1000L + i, false));
        }
        return history;
    }

    @Test
    void historyRetainsOnlyMostRecent100NonFavoritedRuns() {
        RunHistory history = historyWithOverflowingRecentRuns();
        assertEquals(100, history.recentNonFavoritedRuns().size());
        assertEquals("run-16", history.recentNonFavoritedRuns().getFirst().runId());
        assertEquals("run-115", history.recentNonFavoritedRuns().getLast().runId());
        assertFalse(history.findById("run-15").isPresent());
    }

    @Test
    void favoritedRunsAreKeptSeparatelyFromRecentLimit() {
        RunHistory history = historyWithOverflowingRecentRuns();
        assertEquals(5, history.favoritedRuns().size());
        assertTrue(history.findById("fav-1").isPresent());
    }

    @Test
    void favoritingRecentRunMovesItOutOfRecentPool() {
        RunHistory history = historyWithOverflowingRecentRuns();
        history.favoriteRun("run-16");
        assertEquals(99, history.recentNonFavoritedRuns().size());
        assertEquals(6, history.favoritedRuns().size());
    }

    @Test
    void trimmingRecentRunsNeverEvictsFavoritedRuns() {
        RunHistory history = historyWithOverflowingRecentRuns();
        history.favoriteRun("run-16");
        history.recordCompletedRun(runRecord("run-116", 2000L, false));
        history.recordCompletedRun(runRecord("run-117", 2001L, false));
        assertEquals(100, history.recentNonFavoritedRuns().size());
        assertTrue(history.findById("run-16").orElseThrow().favorited());
        assertFalse(history.findById("run-17").isPresent());
    }

    @Test
    void unfavoritingOldRunReinsertsChronologicallyAndEvictsOldest() {
        RunHistory history = historyWithOverflowingRecentRuns();
        history.unfavoriteRun("fav-1");
        assertEquals(100, history.recentNonFavoritedRuns().size());
        assertEquals(4, history.favoritedRuns().size());
        assertFalse(history.findById("fav-1").isPresent());
    }

    private static CompletedRunRecord runRecord(String id, long timestamp, boolean favorited) {
        return new CompletedRunRecord(
            id,
            timestamp,
            List.of("ability_1"),
            List.of("t1", "t2", "t3"),
            50,
            100,
            List.of("Node A", "Node B"),
            RunOutcome.VICTORY,
            timestamp,
            favorited,
            Map.of()
        );
    }
}

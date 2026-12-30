package karmic.run;

import karmic.engine.EngineContracts.NodeCategory;
import karmic.map.FloorMapGenerator;
import karmic.meta.CompletedRunRecord;
import karmic.meta.InProgressRunRecord;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunOutcome;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static karmic.run.RunLoopTestSupport.createSession;
import static karmic.run.RunLoopTestSupport.onlyCategory;
import static org.junit.jupiter.api.Assertions.*;

/** A 7-floor run of 2 Recovery nodes + 1 Boss end node per floor, played to Victory. */
final class FullSevenFloorRunTest {

    private MetaProgressionState meta;
    private RunSession session;
    private final List<Integer> floorsAtStartOfEachIteration = new ArrayList<>();
    private final List<InProgressRunRecord> floorTransitionSnapshots = new ArrayList<>();

    @BeforeEach
    void playToVictory() {
        RunConfig config = new RunConfig(
            7,
            new FloorMapGenerator.MapConfig(2, 2, 1, 2, 1, 1),
            onlyCategory(NodeCategory.RECOVERY),
            10,
            2,
            150,
            25,
            List.of(100, 200, 300, 400)
        );
        meta = new MetaProgressionState(new UpgradeTree(List.of()));
        session = createSession(777L, config, meta, 100, 100);

        for (int floor = 1; floor <= 7; floor++) {
            floorsAtStartOfEachIteration.add(session.currentFloor());
            while (session.phase() == RunPhase.BETWEEN_NODES && session.currentFloor() == floor) {
                String nextId = session.availableNextNodeIds().get(0);
                boolean isEnd = session.currentFloorMap().isEndNode(nextId);
                session.enterNode(nextId);
                if (isEnd) {
                    session.resolveCombat(CombatResolution.victory(session.currentHp()));
                    session.declineRewards();
                }
            }
            if (floor < 7) {
                floorTransitionSnapshots.add(session.toInProgressRunRecord());
            }
        }
    }

    @Test
    void floorsAreVisitedInOrder() {
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7), floorsAtStartOfEachIteration);
    }

    @Test
    void runCompletesWithVictoryAndLeavesRun() {
        assertEquals(RunPhase.COMPLETED, session.phase());
        assertEquals(RunOutcome.VICTORY, session.outcome().orElseThrow());
        assertFalse(meta.isInRun());
    }

    @Test
    void inProgressSnapshotAfterEachFloorPointsAtNextFloor() {
        assertEquals(6, floorTransitionSnapshots.size());
        for (int i = 0; i < floorTransitionSnapshots.size(); i++) {
            InProgressRunRecord snapshot = floorTransitionSnapshots.get(i);
            assertEquals(i + 2, snapshot.currentFloor());
            assertFalse(snapshot.nodesEntered().isEmpty());
        }
    }

    @Test
    void entersThreeNodesPerFloorAndAccumulatesCultivation() {
        // 7 floors * 3 nodes/floor = 21 nodes -> 210 cultivation.
        assertEquals(21, session.nodesEntered().size());
        assertEquals(210, session.cultivationPoints());
    }

    @Test
    void victoryAwardsNodeVictoryAndCubeRootCultivationKarma() {
        // floor(cbrt(210)) = 5 (5^3=125, 6^3=216).
        assertEquals(5, session.cultivationConversionKarmaAwarded());
        int expectedKarma = 21 * 2 + 150 + 5;
        assertEquals(expectedKarma, meta.karmaPoints());
        assertEquals(expectedKarma, meta.destinyPoints());
    }

    @Test
    void exportsCompletedRunRecord() {
        CompletedRunRecord completed = session.toCompletedRunRecord(1_700_000_000_000L);

        assertEquals(RunOutcome.VICTORY, completed.outcome());
        assertEquals(777L, completed.seed());
        assertEquals(21, completed.nodesEntered().size());
    }
}

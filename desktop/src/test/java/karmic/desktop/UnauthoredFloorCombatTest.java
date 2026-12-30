package karmic.desktop;

import karmic.combat.CombatSession;
import karmic.data.EngineDataBootstrap;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.map.FloorMapGenerator;
import karmic.meta.MetaProgressionState;
import karmic.run.CombatResolution;
import karmic.run.NodeContent;
import karmic.run.NodeContentGenerator;
import karmic.run.RunConfig;
import karmic.run.RunPhase;
import karmic.run.RunSaveCoordinator.ContinueRunResult;
import karmic.run.RunSession;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static karmic.desktop.LiveDataFixture.encounter;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Floor 1 has an authored enemy pool while every later floor's pool is explicitly empty (fixture-controlled,
 * independent of how far the live data has been authored). Combat on an unauthored floor must fail explicitly
 * on entry without corrupting run state.
 */
final class UnauthoredFloorCombatTest {
    private static final int FLOOR_ONE_ENCOUNTER_ID = 1;

    @TempDir
    static Path tempRoot;

    private static EngineDataBootstrap bootstrap;
    private static RunConfig combatOnlyConfig;

    private RunSession run;

    private record FloorOneVisit(
        boolean availableBeforeEntry,
        boolean revealedBeforeEntry,
        int rolledEncounterId,
        int revealedEncounterId,
        int combatEncounterId
    ) {}

    @BeforeAll
    static void bootstrapWithOnlyFloorOneAuthored() throws IOException {
        LiveDataFixture.copyLiveProjectData(tempRoot);
        LiveDataFixture.writeEnemyPool(tempRoot, 1, encounter(FLOOR_ONE_ENCOUNTER_ID, "Floor One Duel", 1, 3));
        for (int floor = 2; floor <= FloorMapGenerator.STANDARD_TOTAL_FLOORS; floor++) {
            LiveDataFixture.writeEnemyPool(tempRoot, floor);
            LiveDataFixture.writeBossPool(tempRoot, floor);
        }
        bootstrap = EngineDataBootstrap.start(tempRoot);
        combatOnlyConfig = LiveDataFixture.withMapConfig(
            LiveDataFixture.withWeights(bootstrap.runConfig(), Map.of(
                NodeCategory.COMBAT, 100,
                NodeCategory.BOUNTY, 0,
                NodeCategory.ENCOUNTER, 0,
                NodeCategory.RECOVERY, 0
            )),
            LiveDataFixture.minimalMap()
        );
    }

    @BeforeEach
    void startCombatOnlyRun() {
        run = LiveDataFixture.createRun(bootstrap, "floor1-to-floor2-gate", 303L, combatOnlyConfig);
    }

    @Test
    void floorOneCombatNodesAreAvailableAndRevealTheirEncounterOnlyOnEntry() {
        List<FloorOneVisit> visits = clearFloorOne();

        assertFalse(visits.isEmpty());
        for (FloorOneVisit visit : visits) {
            assertTrue(visit.availableBeforeEntry());
            assertFalse(visit.revealedBeforeEntry());
            assertEquals(visit.rolledEncounterId(), visit.revealedEncounterId());
        }
    }

    @Test
    void floorOneCombatSessionsUseTheRolledEncounter() {
        for (FloorOneVisit visit : clearFloorOne()) {
            assertEquals(FLOOR_ONE_ENCOUNTER_ID, visit.rolledEncounterId());
            assertEquals(visit.rolledEncounterId(), visit.combatEncounterId());
        }
    }

    @Test
    void clearingFloorOneLeavesRunBetweenNodesOnFloorTwo() {
        clearFloorOne();

        assertEquals(2, run.currentFloor());
        assertEquals(RunPhase.BETWEEN_NODES, run.phase());
    }

    @Test
    void unauthoredFloorCombatNodeIsReportedUnavailable() {
        clearFloorOne();

        assertFalse(run.isCombatNodeAvailable(run.availableNextNodeIds().getFirst()));
    }

    @Test
    void enteringUnauthoredFloorCombatNodeFailsWithFloorAndNodeContext() {
        clearFloorOne();
        String floorTwoNodeId = run.availableNextNodeIds().getFirst();

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> run.enterNode(floorTwoNodeId));

        assertTrue(error.getMessage().contains("floor 2"), error.getMessage());
        assertTrue(error.getMessage().contains(floorTwoNodeId), error.getMessage());
    }

    @Test
    void failedEntryLeavesRunStateUnchanged() {
        clearFloorOne();
        String floorTwoNodeId = run.availableNextNodeIds().getFirst();
        String nodeBefore = run.currentNodeId();
        List<String> enteredBefore = List.copyOf(run.nodesEntered());

        assertThrows(IllegalStateException.class, () -> run.enterNode(floorTwoNodeId));

        assertEquals(RunPhase.BETWEEN_NODES, run.phase());
        assertEquals(nodeBefore, run.currentNodeId());
        assertEquals(enteredBefore, run.nodesEntered());
    }

    @Test
    void savedRunIsStaleWhenCombatPoolsAreEmptiedBeforeContinuing() throws IOException {
        clearFloorOne();

        ContinueRunResult result = LiveDataFixture.saveAndContinue(
            tempRoot.resolve("saves").resolve("stale-check.json"),
            bootstrap,
            run,
            new MetaProgressionState(bootstrap.upgradeTree()),
            LiveDataFixture.runDependencies(
                bootstrap, combatOnlyConfig, NodeContentGenerator.weightedCombatEncounters(Map.of())
            )
        );

        assertInstanceOf(ContinueRunResult.StaleRun.class, result);
    }

    private List<FloorOneVisit> clearFloorOne() {
        List<FloorOneVisit> visits = new ArrayList<>();
        while (run.currentFloor() == 1) {
            String nodeId = run.availableNextNodeIds().getFirst();
            boolean available = run.isCombatNodeAvailable(nodeId);
            boolean revealedBefore = run.revealedEnemyEncounter(nodeId).isPresent();
            NodeContent content = run.enterNode(nodeId);
            int revealed = run.revealedEnemyEncounter(nodeId).orElseThrow().id();
            CombatSession combat = bootstrap.startCombatForCurrentNode(run, "Hero");
            visits.add(new FloorOneVisit(
                available, revealedBefore, content.enemyEncounterId().orElseThrow(), revealed,
                combat.snapshot().encounterId()
            ));
            run.resolveCombat(CombatResolution.victory(run.currentHp()));
            if (run.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
                run.declineRewards();
            }
        }
        return visits;
    }
}

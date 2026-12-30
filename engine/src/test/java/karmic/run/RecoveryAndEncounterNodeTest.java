package karmic.run;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunOutcome;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static karmic.run.RunLoopTestSupport.createSession;
import static karmic.run.RunLoopTestSupport.singleCategoryConfig;
import static org.junit.jupiter.api.Assertions.*;

final class RecoveryAndEncounterNodeTest {

    @Test
    void recoveryNodeHealsHalfMaxHpAwardsCultivationAndCompletes() {
        RunConfig config = singleCategoryConfig(NodeCategory.RECOVERY, 20, 5, 100, 25, List.of(100, 200, 300, 400));
        RunSession session = createSession(11L, config, new MetaProgressionState(new UpgradeTree(List.of())), 101, 10);

        session.enterNode(session.availableNextNodeIds().get(0));

        // floor(101 * 0.5) = 50 -> 10 + 50 = 60.
        assertEquals(60, session.currentHp());
        assertEquals(RunPhase.BETWEEN_NODES, session.phase());
        assertEquals(20, session.cultivationPoints());
    }

    @Nested
    final class EncounterNodes {

        private MetaProgressionState meta;
        private RunSession session;

        /** First encounter completes non-lethally: -10 HP, +2000 Fire root, +27 cultivation, +5 karma. */
        @BeforeEach
        void completeFirstEncounter() {
            RunConfig config = singleCategoryConfig(NodeCategory.ENCOUNTER, 27, 5, 100, 25, List.of(100, 200, 300, 400));
            meta = new MetaProgressionState(new UpgradeTree(List.of()));
            session = createSession(12L, config, meta, 100, 80);
            session.enterNode(session.availableNextNodeIds().get(0));
            session.resolveEncounter(EncounterResolution.completedWithDeltas(-10, Map.of(Element.FIRE, 2000), 0));
        }

        private void enterSecondEncounterAndInstantlyLose() {
            session.enterNode(session.availableNextNodeIds().get(0));
            session.resolveEncounter(EncounterResolution.instantDefeatOutcome());
        }

        @Test
        void completedEncounterAppliesHpDeltaAndAwardsCultivation() {
            assertEquals(70, session.currentHp());
            assertEquals(27, session.cultivationPoints());
        }

        @Test
        void encounterSpiritRootDeltaClampsAtMaximum() {
            assertEquals(1024, session.spiritRoots().get(Element.FIRE), "Spirit Root must clamp to 1024");
        }

        @Test
        void instantDefeatEndsRunAtZeroHp() {
            enterSecondEncounterAndInstantlyLose();

            assertEquals(RunPhase.COMPLETED, session.phase());
            assertEquals(RunOutcome.DEFEAT, session.outcome().orElseThrow());
            assertEquals(0, session.currentHp());
            assertFalse(meta.isInRun());
        }

        @Test
        void instantDefeatAwardsDefeatKarmaPlusCubeRootCultivationKarma() {
            enterSecondEncounterAndInstantlyLose();

            // +5 node karma (first encounter), +25 defeat karma, cbrt(27) = 3 conversion karma.
            assertEquals(3, session.cultivationConversionKarmaAwarded());
            assertEquals(5 + 25 + 3, meta.karmaPoints());
            assertEquals(5 + 25 + 3, meta.destinyPoints());
        }
    }
}

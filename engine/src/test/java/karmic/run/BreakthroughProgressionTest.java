package karmic.run;

import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.GameRandom;
import karmic.meta.MetaProgressionState;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.run.RunLoopTestSupport.active;
import static karmic.run.RunLoopTestSupport.createSession;
import static karmic.run.RunLoopTestSupport.initialState;
import static karmic.run.RunLoopTestSupport.rewards;
import static karmic.run.RunLoopTestSupport.singleCategoryConfig;
import static org.junit.jupiter.api.Assertions.*;

final class BreakthroughProgressionTest {

    @Nested
    final class SequentialBreakthroughs {

        private RunSession session;
        private final List<RewardQuality> offerQualities = new ArrayList<>();
        private int breakthroughCount;

        @BeforeEach
        void breakThroughAsFarAsPossible() {
            RunConfig config = singleCategoryConfig(NodeCategory.BOUNTY, 10, 5, 100, 20, List.of(100, 200, 300, 400));
            session = createSession(99L, config, new MetaProgressionState(new UpgradeTree(List.of())), 50, 10);
            session.addCultivationPoints(450);
            while (session.canBreakthrough()) {
                session.breakthrough();
                breakthroughCount++;
                if (session.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
                    offerQualities.add(session.pendingRewardOffering().orElseThrow().quality());
                    session.declineRewards();
                }
            }
        }

        @Test
        void advancesThroughAllFourRealmThresholds() {
            assertEquals(4, breakthroughCount);
            assertEquals(5, session.realm().level());
        }

        @Test
        void breakthroughRewardOffersAreExceptionalQuality() {
            assertTrue(offerQualities.stream().allMatch(q -> q == RewardQuality.EXCEPTIONAL));
        }

        @Test
        void eachBreakthroughDoublesMaxHp() {
            assertEquals(800, session.maxHp()); // 50 -> 100 -> 200 -> 400 -> 800
        }

        @Test
        void realm5UnlocksEightActiveAndFourPassiveSlots() {
            assertEquals(8, session.abilityLoadout().activeCapacity());
            assertEquals(4, session.abilityLoadout().passiveCapacity());
        }

        @Test
        void cultivationIsNotSpentByBreakthroughs() {
            assertEquals(450, session.cultivationPoints());
        }

        @Test
        void subsequentBountyNodeDrawsFromRealm5LowPool() {
            session.enterNode(session.availableNextNodeIds().get(0));

            RewardSelector.RewardOffering offering = session.pendingRewardOffering().orElseThrow();
            assertEquals(5, offering.realm());
            assertEquals(RewardQuality.LOW, offering.quality());
            assertTrue(offering.choices().stream().allMatch(r -> r.id().startsWith("r5_low_")));
        }
    }

    @Nested
    final class StandaloneBreakthroughRewards {

        private RunSession session;
        private int floorBefore;
        private int columnBefore;
        private String nodeBefore;

        @BeforeEach
        void firstBreakthrough() {
            RunConfig config = singleCategoryConfig(NodeCategory.RECOVERY, 10, 5, 100, 20, List.of(100, 200, 300, 400));
            RewardPoolCatalog catalog = RewardPoolCatalog.builder()
                .putPool(2, RewardQuality.EXCEPTIONAL, rewards("ex2_1", "ex2_2"))
                .putPool(3, RewardQuality.EXCEPTIONAL, rewards("ex3_1", "ex3_2"))
                .build();
            session = new RunSession(
                "run-breakthrough-reward",
                initialState(123L, 50, 50, Set.of()),
                new MetaProgressionState(new UpgradeTree(List.of())),
                new GameRandom(123L),
                config,
                catalog,
                Map.of(
                    "a1", active("a1"),
                    "a2", active("a2"),
                    "ex2_1", active("ex2_1"),
                    "ex2_2", active("ex2_2"),
                    "ex3_1", active("ex3_1"),
                    "ex3_2", active("ex3_2")
                )
            );
            floorBefore = session.currentFloor();
            columnBefore = session.currentColumn();
            nodeBefore = session.currentNodeId();

            // Enough cultivation for two breakthroughs (Realm 1 -> 2 -> 3), performed one at a time.
            session.addCultivationPoints(250);
            session.breakthrough();
        }

        private void assertMapPositionUnchanged() {
            assertEquals(floorBefore, session.currentFloor());
            assertEquals(columnBefore, session.currentColumn());
            assertEquals(nodeBefore, session.currentNodeId());
        }

        private void claimFirstOffer() {
            session.claimReward(session.pendingRewardOffering().orElseThrow().choices().get(0).id());
        }

        @Test
        void breakthroughOffersExceptionalRewardsFromTheNewRealm() {
            assertEquals(2, session.realm().level());
            assertEquals(RunPhase.AWAITING_REWARD_CLAIM, session.phase());
            RewardSelector.RewardOffering offering = session.pendingRewardOffering().orElseThrow();
            assertEquals(2, offering.realm());
            assertEquals(RewardQuality.EXCEPTIONAL, offering.quality());
        }

        @Test
        void pendingBreakthroughRewardGatesNextBreakthrough() {
            assertFalse(session.canBreakthrough());
            assertThrows(IllegalStateException.class, session::breakthrough);
        }

        @Test
        void claimingStandaloneRewardReturnsBetweenNodesWithoutAdvancingMap() {
            Reward chosen = session.pendingRewardOffering().orElseThrow().choices().get(0);

            session.claimReward(chosen.id());

            assertEquals(RunPhase.BETWEEN_NODES, session.phase());
            assertTrue(session.pendingRewardOffering().isEmpty());
            assertTrue(session.abilityLoadout().ownedAbilityIds().contains(chosen.id()));
            assertMapPositionUnchanged();
        }

        @Test
        void nextBreakthroughIsAvailableAfterClaimAndOffersNextRealmRewards() {
            claimFirstOffer();
            assertTrue(session.canBreakthrough());

            session.breakthrough();

            assertEquals(3, session.realm().level());
            assertEquals(RunPhase.AWAITING_REWARD_CLAIM, session.phase());
            RewardSelector.RewardOffering offering = session.pendingRewardOffering().orElseThrow();
            assertEquals(3, offering.realm());
            assertEquals(RewardQuality.EXCEPTIONAL, offering.quality());
        }

        @Test
        void decliningStandaloneRewardReturnsBetweenNodesWithoutAdvancingMap() {
            claimFirstOffer();
            session.breakthrough();

            session.declineRewards();

            assertEquals(RunPhase.BETWEEN_NODES, session.phase());
            assertTrue(session.pendingRewardOffering().isEmpty());
            assertMapPositionUnchanged();
        }

        @Test
        void emptyStandalonePoolLeavesSessionBetweenNodes() {
            session.declineRewards();

            session.offerStandaloneRewards(RewardQuality.HIGH);

            assertEquals(RunPhase.BETWEEN_NODES, session.phase());
            assertTrue(session.pendingRewardOffering().isEmpty());
        }
    }
}

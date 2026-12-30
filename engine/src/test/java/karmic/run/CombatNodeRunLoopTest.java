package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Reward;
import karmic.meta.MetaProgressionState;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static karmic.run.RunLoopTestSupport.createSession;
import static karmic.run.RunLoopTestSupport.singleCategoryConfig;
import static org.junit.jupiter.api.Assertions.*;

/** Combat node action gating, currency ordering, reward claim, and the first Breakthrough. */
final class CombatNodeRunLoopTest {

    // Cultivation per node (100) is enough for the Realm 2 breakthrough right after the node pays out.
    private static final RunConfig CONFIG = singleCategoryConfig(
        NodeCategory.COMBAT, 100, 15, 200, 30, List.of(100, 300, 600, 1000)
    );

    private MetaProgressionState meta;
    private RunSession session;
    private String combatNodeId;

    @BeforeEach
    void startRun() {
        meta = new MetaProgressionState(new UpgradeTree(List.of()));
        session = createSession(42L, CONFIG, meta, 100, 1);
    }

    private void enterCombat() {
        combatNodeId = session.availableNextNodeIds().get(0);
        session.enterNode(combatNodeId);
    }

    private void enterAndWinCombat() {
        enterCombat();
        session.resolveCombat(CombatResolution.victory(1));
    }

    private Reward winAndClaimFirstOffer() {
        enterAndWinCombat();
        Reward chosen = session.pendingRewardOffering().orElseThrow().choices().get(0);
        // Realm 1 has 2/2 active slots full, so overwrite slot 0.
        session.claimReward(chosen.id(), 0);
        return chosen;
    }

    @Test
    void startingRunMarksMetaInRunAndAllowsManagementBetweenNodes() {
        assertTrue(meta.isInRun());
        assertEquals(RunPhase.BETWEEN_NODES, session.phase());
        assertTrue(session.canManage());
    }

    @Test
    void managementAndBreakthroughAreBlockedWhileResolvingCombat() {
        enterCombat();

        assertEquals(RunPhase.RESOLVING_NODE, session.phase());
        assertFalse(session.canManage());
        assertThrows(IllegalStateException.class, session::breakthrough);
    }

    @Test
    void reorderingAbilitiesIsAllowedMidNode() {
        enterCombat();

        session.reorderAbility(AbilityType.ACTIVE, 0, 1);

        assertEquals(List.of("a2", "a1"), session.abilityLoadout().activeAbilities().stream().map(Ability::id).toList());
    }

    @Test
    void victoryAwardsNodeCurrenciesBeforeRewardClaim() {
        enterAndWinCombat();

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, session.phase());
        assertEquals(100, session.cultivationPoints());
        assertEquals(15, meta.karmaPoints());
        assertEquals(15, meta.destinyPoints(), "Destiny Points must be granted 1:1 with Karma Points");
    }

    @Test
    void victoryOffersThreeMediumQualityRewards() {
        enterAndWinCombat();

        RewardSelector.RewardOffering offering = session.pendingRewardOffering().orElseThrow();
        assertEquals(RewardQuality.MEDIUM, offering.quality());
        assertEquals(3, offering.choices().size());
    }

    @Test
    void managementAndNodeEntryAreBlockedWhileAwaitingRewardClaim() {
        enterAndWinCombat();
        String nextNode = session.currentFloorMap().outgoingNodeIds(combatNodeId).get(0);

        assertFalse(session.canManage());
        assertThrows(IllegalStateException.class, session::breakthrough);
        assertThrows(IllegalStateException.class, () -> session.enterNode(nextNode));
    }

    @Test
    void claimingRewardUnlocksManagementAndEquipsChosenReward() {
        Reward chosen = winAndClaimFirstOffer();

        assertEquals(RunPhase.BETWEEN_NODES, session.phase());
        assertTrue(session.canManage());
        assertTrue(session.abilityLoadout().owns(chosen.id()));
    }

    @Test
    void claimingRewardPermanentlyDiscardsUnchosenOffers() {
        winAndClaimFirstOffer();

        assertEquals(2, session.discardedRewardIds().size(), "Unaccepted offers must be permanently discarded");
    }

    @Test
    void breakthroughDoublesMaxHpHealsByTheGainAndUnlocksRealm2Slots() {
        winAndClaimFirstOffer();

        session.breakthrough();

        // Realm 1 with 100 max HP, 1 current HP -> Realm 2, 200 max HP, 101 current HP, 4/1 slots.
        assertEquals(2, session.realm().level());
        assertEquals(200, session.maxHp());
        assertEquals(101, session.currentHp());
        assertEquals(4, session.abilityLoadout().activeCapacity());
        assertEquals(1, session.abilityLoadout().passiveCapacity());
    }

    @Test
    void breakthroughDoesNotSpendCumulativeCultivation() {
        winAndClaimFirstOffer();

        session.breakthrough();

        assertEquals(100, session.cultivationPoints(), "Cumulative Cultivation Points must never reset on Breakthrough");
    }

    @Test
    void breakthroughEffectsRunAfterRealmHpAndSlotUpdates() {
        winAndClaimFirstOffer();
        List<String> effectLog = new ArrayList<>();
        session.addBreakthroughEffect((s, prev, next) -> {
            assertEquals(1, prev);
            assertEquals(2, next);
            assertEquals(2, s.realm().level(), "Breakthrough effect must run AFTER Realm update");
            assertEquals(200, s.maxHp(), "Breakthrough effect must run AFTER maxHP update");
            assertEquals(101, s.currentHp(), "Breakthrough effect must run AFTER currentHP heal");
            assertEquals(4, s.abilityLoadout().activeCapacity(), "Breakthrough effect must run AFTER slot update");
            assertEquals(1, s.abilityLoadout().passiveCapacity());
            effectLog.add("bt-" + prev + "-to-" + next);
        });

        session.breakthrough();

        assertEquals(List.of("bt-1-to-2"), effectLog);
    }
}

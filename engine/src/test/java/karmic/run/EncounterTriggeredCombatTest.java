package karmic.run;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Reward;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunOutcome;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static karmic.run.EncounterTestSupport.ZERO_MODS;
import static karmic.run.EncounterTestSupport.encounterOnlySession;
import static org.junit.jupiter.api.Assertions.*;

/** An ENCOUNTER node whose resolution triggers enemy encounter #7. */
final class EncounterTriggeredCombatTest {

    private MetaProgressionState meta;
    private RunSession session;

    @BeforeEach
    void enterEncounterNode() {
        meta = new MetaProgressionState(new UpgradeTree(List.of()));
        session = encounterOnlySession(11L, meta);
        session.enterNode(session.availableNextNodeIds().get(0));
    }

    /** -10 HP, +2 Fire root, +5 bonus cultivation, then fight #7. */
    private void triggerFightWithDeltas() {
        session.resolveEncounter(EncounterResolution.triggerEnemyEncounter(
            7, -10, Map.of(Element.FIRE, 2), 5, List.of()
        ));
    }

    @Test
    void combatCannotBeResolvedBeforeEncounterTriggersIt() {
        assertThrows(IllegalStateException.class, () -> session.resolveCombat(CombatResolution.victory(80)));
    }

    @Test
    void triggeringStagesPendingFightWhileStillResolvingNode() {
        triggerFightWithDeltas();

        assertEquals(RunPhase.RESOLVING_NODE, session.phase());
        assertEquals(Optional.of(7), session.pendingTriggeredEnemyEncounterId());
    }

    @Test
    void encounterDeltasApplyImmediatelyButNodeKarmaWaitsForCombat() {
        triggerFightWithDeltas();

        assertEquals(90, session.currentHp());
        assertEquals(12, session.spiritRoots().get(Element.FIRE));
        assertEquals(5, session.cultivationPoints());
        assertEquals(0, meta.karmaPoints());
    }

    @Test
    void encounterCannotBeResolvedAgainOnceFightIsPending() {
        triggerFightWithDeltas();

        assertThrows(IllegalStateException.class, () -> session.resolveEncounter(EncounterResolution.completed()));
    }

    @Test
    void victoryClearsPendingFightAndAwardsNodeCurrencies() {
        triggerFightWithDeltas();

        session.resolveCombat(CombatResolution.victory(75));

        assertTrue(session.pendingTriggeredEnemyEncounterId().isEmpty());
        assertEquals(75, session.currentHp());
        assertEquals(15, session.cultivationPoints());
        assertEquals(10, meta.karmaPoints());
    }

    @Test
    void victoryOffersMediumRewardsAndDecliningCompletesNode() {
        triggerFightWithDeltas();
        session.resolveCombat(CombatResolution.victory(75));

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, session.phase());
        assertEquals(RewardQuality.MEDIUM, session.pendingRewardOffering().orElseThrow().quality());

        session.declineRewards();
        assertEquals(RunPhase.BETWEEN_NODES, session.phase());
    }

    @Test
    void bonusRewardsAreOfferedAfterTheMediumCombatReward() {
        Reward customReward = new Reward("custom_reward", 10.0, ZERO_MODS);
        session.resolveEncounter(EncounterResolution.triggerEnemyEncounter(7, 0, Map.of(), 0, List.of(customReward)));
        session.resolveCombat(CombatResolution.victory(95));
        assertEquals(RewardQuality.MEDIUM, session.pendingRewardOffering().orElseThrow().quality());
        assertEquals("m1", session.pendingRewardOffering().orElseThrow().choices().get(0).id());

        session.claimReward("m1");

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, session.phase());
        assertEquals(List.of(customReward), session.pendingRewardOffering().orElseThrow().choices());
        session.declineRewards();
        assertEquals(RunPhase.BETWEEN_NODES, session.phase());
    }

    @Test
    void defeatInTriggeredFightEndsRun() {
        session.resolveEncounter(EncounterResolution.triggerEnemyEncounter(7));

        session.resolveCombat(CombatResolution.defeat());

        assertEquals(RunPhase.COMPLETED, session.phase());
        assertEquals(RunOutcome.DEFEAT, session.outcome().orElseThrow());
        assertEquals(0, session.currentHp());
        assertTrue(session.pendingTriggeredEnemyEncounterId().isEmpty());
    }
}

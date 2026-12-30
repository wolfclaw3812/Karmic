package karmic.run;

import karmic.engine.EngineContracts.NodeCategory;
import karmic.meta.MetaProgressionState;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static karmic.run.RunLoopTestSupport.createSession;
import static karmic.run.RunLoopTestSupport.singleCategoryConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class CombatMaxHpDeltaTest {

    private RunSession session;

    /** First combat is won at 105 HP with a permanent +10 max HP delta. */
    @BeforeEach
    void winFirstCombatWithPermanentMaxHpGain() {
        RunConfig config = singleCategoryConfig(NodeCategory.COMBAT, 10, 5, 20, 0, List.of(100, 300, 600, 1000));
        session = createSession(99L, config, new MetaProgressionState(new UpgradeTree(List.of())), 100, 1);
        session.enterNode(session.availableNextNodeIds().getFirst());
        session.resolveCombat(CombatResolution.victory(105, Set.of(), 10));
    }

    @Test
    void permanentMaxHpDeltaRaisesRunMaxHpWithoutExtraHealing() {
        assertEquals(110, session.maxHp());
        assertEquals(105, session.currentHp());
    }

    @Test
    void temporaryCombatMaxHpDoesNotPersistAndClampsResultingHp() {
        session.declineRewards();
        session.enterNode(session.availableNextNodeIds().getFirst());

        session.resolveCombat(CombatResolution.victory(120));

        assertEquals(110, session.maxHp(), "Permanent max HP gain must persist; temporary gain must not");
        assertEquals(110, session.currentHp());
    }
}

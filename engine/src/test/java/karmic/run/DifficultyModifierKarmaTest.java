package karmic.run;

import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.GameRandom;
import karmic.meta.DifficultyModifierNode;
import karmic.meta.MetaProgressionState;
import karmic.meta.PreRunUpgradeEffects;
import karmic.meta.UpgradeEffectInvocation;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.run.RunLoopTestSupport.active;
import static karmic.run.RunLoopTestSupport.initialState;
import static karmic.run.RunLoopTestSupport.singleCategoryConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Difficulty modifiers multiply run-end Karma (and Destiny) multiplicatively.
 * Each case ends the run with an instant defeat at node 1, so base Karma = defeat Karma only.
 */
final class DifficultyModifierKarmaTest {

    private static final List<DifficultyModifierNode> MODS = List.of(
        karmaBonusModifier("difficulty_1", "Tribulation I"),
        karmaBonusModifier("difficulty_2", "Tribulation II"),
        karmaBonusModifier("difficulty_3", "Tribulation III")
    );

    @Test
    void noActiveModifiersAwardsBaseKarmaOnly() {
        assertDifficultyKarmaScaling(Set.of(), 10, 0, 10);
    }

    @Test
    void oneTwentyPercentModifierAddsFlooredBonus() {
        assertDifficultyKarmaScaling(Set.of("difficulty_1"), 10, 2, 12);
    }

    @Test
    void twoModifiersMultiplyTogether() {
        // floor(10 * 1.2 * 1.2) = floor(14.4) = 14
        assertDifficultyKarmaScaling(Set.of("difficulty_1", "difficulty_2"), 10, 4, 14);
    }

    @Test
    void threeModifiersMultiplyTogether() {
        // floor(10 * 1.2^3) = floor(17.28) = 17
        assertDifficultyKarmaScaling(Set.of("difficulty_1", "difficulty_2", "difficulty_3"), 10, 7, 17);
    }

    @Test
    void exactBoundaryProductHasNoFloatingPointDrift() {
        // floor(5 * 1.2) = 6 (+1 bonus, no floating-point subtraction drift).
        assertDifficultyKarmaScaling(Set.of("difficulty_1"), 5, 1, 6);
    }

    private static DifficultyModifierNode karmaBonusModifier(String id, String name) {
        return new DifficultyModifierNode(
            id, name, "", 0,
            List.of(new UpgradeEffectInvocation(PreRunUpgradeEffects.KARMA_REWARD_PERCENT, Map.of("percent", 0.20)))
        );
    }

    private static void assertDifficultyKarmaScaling(
        Set<String> activeModIds,
        int baseDefeatKarma,
        int expectedBonus,
        int expectedTotal
    ) {
        RunConfig config = singleCategoryConfig(NodeCategory.ENCOUNTER, 0, 0, 0, baseDefeatKarma, List.of(100, 200, 300, 400));
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of(), MODS));
        for (String id : activeModIds) {
            meta.activateDifficultyModifier(id);
        }
        RunSession session = new RunSession(
            "run-diff-karma-" + activeModIds.size() + "-" + baseDefeatKarma,
            initialState(77L, 50, 50, activeModIds),
            meta,
            new GameRandom(77L),
            config,
            RewardPoolCatalog.builder().build(),
            Map.of("a1", active("a1"), "a2", active("a2"))
        );

        session.enterNode(session.availableNextNodeIds().get(0));
        session.resolveEncounter(EncounterResolution.instantDefeatOutcome());

        assertEquals(expectedBonus, session.difficultyModifierKarmaAwarded());
        assertEquals(expectedTotal, session.karmaEarnedInRun());
        assertEquals(expectedTotal, meta.karmaPoints());
        assertEquals(expectedTotal, meta.destinyPoints());
    }
}

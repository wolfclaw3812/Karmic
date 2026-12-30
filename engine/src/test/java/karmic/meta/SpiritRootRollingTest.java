package karmic.meta;

import karmic.engine.EngineContracts.Element;
import karmic.engine.GameRandom;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.meta.PreRunTestSupport.defaultConfig;
import static karmic.meta.PreRunTestSupport.metaWithSingleUpgrade;
import static karmic.meta.PreRunTestSupport.namedTalentRegistries;
import static karmic.meta.PreRunTestSupport.namedTalents;
import static karmic.meta.PreRunTestSupport.sampleTalents;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpiritRootRollingTest {

    // --- Rolling ---

    @Test
    void rolledSpiritRootsStayWithinBounds() {
        GameRandom random = new GameRandom(2026L);
        for (int i = 0; i < 10_000; i++) {
            int value = SpiritRootRoller.rollSingle(random, 0, 100);
            assertTrue(value >= 0 && value <= 100, "rolled " + value);
        }
    }

    @Test
    void lowerHalfValuesAreRolledAtDoubleFrequency() {
        GameRandom random = new GameRandom(2026L);
        int lowCount = 0;
        int highCount = 0;
        for (int i = 0; i < 60_000; i++) {
            if (SpiritRootRoller.rollSingle(random, 0, 100) <= 50) {
                lowCount++;
            } else {
                highCount++;
            }
        }
        // 51 low values at weight 2 vs 50 high values at weight 1 -> per-value ratio ~2.0.
        double ratio = (lowCount / 51.0) / (highCount / 50.0);
        assertTrue(ratio > 1.9 && ratio < 2.1, "Expected ~2.0x frequency ratio, got " + ratio);
    }

    @Test
    void clampSpiritRootBoundsValueToZeroAndMaximum() {
        assertEquals(0, SpiritRootRoller.clampSpiritRoot(-5, 1024));
        assertEquals(1024, SpiritRootRoller.clampSpiritRoot(5000, 1024));
        assertEquals(100, SpiritRootRoller.clampSpiritRoot(150, 100));
    }

    // --- Reroll cost and locks ---

    @Test
    void rerollCostGrowsByHalfBaseCostPerLockedRoot() {
        assertEquals(10, SpiritRootRoller.rerollCost(10, 0));
        assertEquals(15, SpiritRootRoller.rerollCost(10, 1));
        assertEquals(20, SpiritRootRoller.rerollCost(10, 2));
        assertEquals(25, SpiritRootRoller.rerollCost(10, 3));
        assertEquals(30, SpiritRootRoller.rerollCost(10, 4));
    }

    @Test
    void rerollCostFloorsFractionalResult() {
        // floor(5 * 1.5) = 7
        assertEquals(7, SpiritRootRoller.rerollCost(5, 1));
    }

    private record LockedSession(MetaProgressionState meta, PreRunSetupSession session, Map<Element, Integer> initial) {}

    /** 35 Karma, METAL and FIRE locked (reroll cost 20). */
    private static LockedSession sessionWithMetalAndFireLocked() {
        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        meta.earnKarma(35);
        PreRunSetupSession session = new PreRunSetupSession(new GameRandom(77L), defaultConfig(), meta, sampleTalents(6));
        Map<Element, Integer> initial = session.currentSpiritRoots();
        session.lockRoot(Element.METAL);
        session.lockRoot(Element.FIRE);
        return new LockedSession(meta, session, initial);
    }

    @Test
    void lockingRootsRaisesCurrentRerollCost() {
        LockedSession locked = sessionWithMetalAndFireLocked();
        assertEquals(20, locked.session().currentRootRerollCost());
        assertTrue(locked.session().canRerollRoots());
    }

    @Test
    void lockedRootsKeepTheirValuesOnReroll() {
        LockedSession locked = sessionWithMetalAndFireLocked();
        Map<Element, Integer> after = locked.session().rerollRoots();
        assertEquals(locked.initial().get(Element.METAL), after.get(Element.METAL));
        assertEquals(locked.initial().get(Element.FIRE), after.get(Element.FIRE));
    }

    @Test
    void rerollChargesKarmaWithoutInflatingBaseCost() {
        LockedSession locked = sessionWithMetalAndFireLocked();
        locked.session().rerollRoots();
        assertEquals(15, locked.meta().karmaPoints());
        assertEquals(20, locked.session().currentRootRerollCost());
    }

    @Test
    void insufficientKarmaBlocksRootReroll() {
        LockedSession locked = sessionWithMetalAndFireLocked();
        locked.session().rerollRoots();
        assertFalse(locked.session().canRerollRoots());
        assertThrows(IllegalStateException.class, locked.session()::rerollRoots);
    }

    @Test
    void lockingAllRootsDisablesRerollEvenWithEnoughKarma() {
        LockedSession locked = sessionWithMetalAndFireLocked();
        locked.meta().earnKarma(100);
        locked.session().setLockedRoots(Set.of(Element.values()));
        assertFalse(locked.session().canRerollRoots());
        assertThrows(IllegalStateException.class, locked.session()::rerollRoots);
    }

    // --- reduce_root_reroll_base_cost upgrade ---

    private static MetaProgressionState metaWithHarmony() {
        PermanentUpgradeNode harmony = new PermanentUpgradeNode(
            "five_elements_harmony",
            "Five Elements Harmony",
            "Decrease the base cost of Spirit Root rerolling by 1.",
            30,
            List.of(),
            List.of(new UpgradeEffectInvocation(PreRunUpgradeEffects.REDUCE_ROOT_REROLL_BASE_COST, Map.of("amount", 1)))
        );
        return metaWithSingleUpgrade(harmony, 40);
    }

    /** Base root reroll cost 2, reduced to 1 by the owned upgrade. */
    private static PreRunSetupSession harmonySession(MetaProgressionState meta) {
        return new PreRunSetupSession(new GameRandom(99L), new PreRunConfig(0, 1024, 2, 5, 50, 20.0), meta, namedTalents(3));
    }

    @Test
    void reduceRootRerollUpgradeLowersEffectiveBaseCost() {
        assertEquals(1, harmonySession(metaWithHarmony()).currentRootRerollCost());
    }

    @Test
    void reducedRootRerollBaseCostStillScalesWithLocksAndIsCharged() {
        MetaProgressionState meta = metaWithHarmony();
        PreRunSetupSession session = harmonySession(meta);
        session.lockRoot(Element.METAL);
        session.lockRoot(Element.WOOD);
        // 2 locked -> floor(1 * 2.0) = 2
        assertEquals(2, session.currentRootRerollCost());
        int karmaBefore = meta.karmaPoints();
        session.rerollRoots();
        assertEquals(karmaBefore - 2, meta.karmaPoints());
    }

    @Test
    void reducedRootRerollBaseCostClampsAtZero() {
        assertEquals(0, PreRunUpgradeEffects.effectiveBaseRootRerollCost(0, metaWithHarmony()));
    }

    @Test
    void startRunSucceedsWithReduceRootRerollUpgradeOwned() {
        MetaProgressionState meta = metaWithHarmony();
        InitializedRunState state = harmonySession(meta).startRun(namedTalentRegistries(3));
        assertTrue(meta.isInRun());
        assertEquals(1, state.activeUpgrades().size());
    }
}

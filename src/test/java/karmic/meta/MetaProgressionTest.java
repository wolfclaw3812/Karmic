package karmic.meta;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetaProgressionTest {
    private static UpgradeTree sampleTree() {
        return new UpgradeTree(List.of(
            new PermanentUpgradeNode("root", "Root Node", 10, List.of(), List.of("up_root")),
            new PermanentUpgradeNode("branch_a", "Branch A", 20, List.of("root"), List.of("up_a")),
            new PermanentUpgradeNode("branch_b", "Branch B", 30, List.of("root"), List.of("up_b")),
            new PermanentUpgradeNode("capstone", "Capstone", 40, List.of("branch_a", "branch_b"), List.of("up_cap"))
        ));
    }

    @Test
    void earningKarmaSimultaneouslyGrantsEqualDestinyPoints() {
        MetaProgressionState meta = new MetaProgressionState(sampleTree());
        meta.earnKarma(50);
        assertEquals(50, meta.karmaPoints());
        assertEquals(50, meta.destinyPoints());

        meta.spendKarma(15);
        assertEquals(35, meta.karmaPoints());
        assertEquals(50, meta.destinyPoints());

        meta.purchaseUpgrade("root");
        assertEquals(35, meta.karmaPoints());
        assertEquals(40, meta.destinyPoints());
    }

    @Test
    void upgradeTreeEnforcesPrerequisitesSingleRankAndRefundsOutsideRun() {
        MetaProgressionState meta = new MetaProgressionState(sampleTree());
        meta.earnKarma(100);

        assertFalse(meta.canPurchaseUpgrade("branch_a"));
        assertThrows(IllegalStateException.class, () -> meta.purchaseUpgrade("branch_a"));

        meta.purchaseUpgrade("root");
        assertThrows(IllegalStateException.class, () -> meta.purchaseUpgrade("root"));

        assertTrue(meta.canPurchaseUpgrade("branch_a"));
        meta.purchaseUpgrade("branch_a");
        assertEquals(70, meta.destinyPoints());
        assertEquals(30, meta.spentDestinyPoints());

        // Inside a run, purchasing and refunding are blocked.
        meta.setInRun(true);
        assertFalse(meta.canPurchaseUpgrade("branch_b"));
        assertThrows(IllegalStateException.class, () -> meta.purchaseUpgrade("branch_b"));
        assertThrows(IllegalStateException.class, meta::refundAllUpgrades);

        // Outside a run, full refund restores 100% of spent Destiny Points.
        meta.setInRun(false);
        int refunded = meta.refundAllUpgrades();
        assertEquals(30, refunded);
        assertEquals(100, meta.destinyPoints());
        assertEquals(0, meta.spentDestinyPoints());
        assertTrue(meta.ownedUpgradeIds().isEmpty());
    }

    @Test
    void difficultyModifiersUnlockOnFullTreeAndPersistAcrossRefunds() {
        MetaProgressionState meta = new MetaProgressionState(sampleTree());
        meta.earnKarma(100);

        assertFalse(meta.difficultyModifiersUnlocked());
        assertThrows(IllegalStateException.class, () -> meta.activateDifficultyModifier("mod_1"));

        meta.purchaseUpgrade("root");
        meta.purchaseUpgrade("branch_a");
        meta.purchaseUpgrade("branch_b");
        assertFalse(meta.difficultyModifiersUnlocked());

        meta.purchaseUpgrade("capstone");
        assertTrue(meta.difficultyModifiersUnlocked());

        // Refunding all upgrades must NOT relock difficulty modifiers.
        assertEquals(100, meta.refundAllUpgrades());
        assertTrue(meta.difficultyModifiersUnlocked());

        // Multiple 0-cost modifiers can be active simultaneously outside a run.
        meta.activateDifficultyModifier("mod_1");
        meta.activateDifficultyModifier("mod_2");
        assertEquals(Set.of("mod_1", "mod_2"), meta.activeDifficultyModifierIds());
        assertEquals(100, meta.karmaPoints());
        assertEquals(100, meta.destinyPoints());

        meta.deactivateDifficultyModifier("mod_1");
        assertEquals(Set.of("mod_2"), meta.activeDifficultyModifierIds());

        // Cannot toggle modifiers during a run.
        meta.setInRun(true);
        assertThrows(IllegalStateException.class, () -> meta.activateDifficultyModifier("mod_3"));
        assertThrows(IllegalStateException.class, () -> meta.deactivateDifficultyModifier("mod_2"));
    }

    @Test
    void emptyUpgradeTreeUnlocksDifficultyModifiersImmediately() {
        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        assertTrue(meta.difficultyModifiersUnlocked());
        meta.activateDifficultyModifier("mod_immediate");
        assertEquals(Set.of("mod_immediate"), meta.activeDifficultyModifierIds());
    }

    @Test
    void upgradeTreeRejectsCyclesAndUnknownPrerequisites() {
        assertThrows(IllegalArgumentException.class, () -> new UpgradeTree(List.of(
            new PermanentUpgradeNode("a", "A", 1, List.of("missing"), List.of())
        )));
        assertThrows(IllegalArgumentException.class, () -> new UpgradeTree(List.of(
            new PermanentUpgradeNode("a", "A", 1, List.of("b"), List.of()),
            new PermanentUpgradeNode("b", "B", 1, List.of("a"), List.of())
        )));
    }
}

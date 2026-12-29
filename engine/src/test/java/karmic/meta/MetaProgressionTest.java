package karmic.meta;

import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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

    @Test
    void dataUpgradesJsonDefinesThreeZeroCostDifficultyModifiers(@TempDir Path tempDir) throws IOException {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(
                () -> "enemy_max_hp_percent",
                () -> "enemy_speed_percent",
                () -> PreRunUpgradeEffects.KARMA_REWARD_PERCENT
            )
        ));
        ContentLoader loader = new ContentLoader(warningLog);

        Path upgradesPath = Path.of("data", "upgrades.json");
        if (!Files.exists(upgradesPath)) {
            upgradesPath = Path.of("..", "data", "upgrades.json");
        }
        ContentLoadResult<DifficultyModifierNode> loaded = loader.loadDifficultyModifiers(
            upgradesPath,
            registries.upgradeAndModifier()
        );

        assertTrue(loaded.invalidEntries().isEmpty(), "Unexpected invalid entries: " + loaded.invalidEntries());
        assertEquals(3, loaded.validEntries().size());
        for (DifficultyModifierNode mod : loaded.validEntries()) {
            assertEquals(0, mod.cost());
        }
        assertEquals(
            List.of("enemy_max_hp_percent", PreRunUpgradeEffects.KARMA_REWARD_PERCENT),
            loaded.validEntries().get(0).effectIds()
        );
        assertEquals(0.10, ((Number) loaded.validEntries().get(0).effects().get(0).params().get("percent")).doubleValue(), 1e-9);
        assertEquals(0.20, ((Number) loaded.validEntries().get(0).effects().get(1).params().get("percent")).doubleValue(), 1e-9);

        assertEquals(
            List.of("enemy_speed_percent", PreRunUpgradeEffects.KARMA_REWARD_PERCENT),
            loaded.validEntries().get(1).effectIds()
        );
        assertEquals(0.10, ((Number) loaded.validEntries().get(1).effects().get(0).params().get("percent")).doubleValue(), 1e-9);
        assertEquals(0.20, ((Number) loaded.validEntries().get(1).effects().get(1).params().get("percent")).doubleValue(), 1e-9);

        assertEquals(
            List.of(PreRunUpgradeEffects.KARMA_REWARD_PERCENT),
            loaded.validEntries().get(2).effectIds()
        );
        assertEquals(0.20, ((Number) loaded.validEntries().get(2).effects().get(0).params().get("percent")).doubleValue(), 1e-9);

        UpgradeTree tree = new UpgradeTree(
            List.of(new PermanentUpgradeNode("root", "Root", 10, List.of(), List.of("up_root"))),
            loaded.validEntries()
        );
        MetaProgressionState meta = new MetaProgressionState(tree);
        meta.earnKarma(10);

        // Locked until all permanent Destiny Point nodes are owned.
        String firstId = loaded.validEntries().get(0).id();
        String secondId = loaded.validEntries().get(1).id();
        String thirdId = loaded.validEntries().get(2).id();
        assertFalse(meta.difficultyModifiersUnlocked());
        assertThrows(IllegalStateException.class, () -> meta.activateDifficultyModifier(firstId));

        // Purchasing all permanent nodes permanently unlocks all 3 modifiers, even after full refund.
        meta.purchaseUpgrade("root");
        assertTrue(meta.difficultyModifiersUnlocked());
        assertEquals(10, meta.refundAllUpgrades());
        assertTrue(meta.difficultyModifiersUnlocked());

        // Multiple 0-cost modifiers can be active simultaneously; unknown IDs are rejected.
        meta.activateDifficultyModifier(firstId);
        meta.activateDifficultyModifier(secondId);
        meta.activateDifficultyModifier(thirdId);
        assertEquals(Set.of(firstId, secondId, thirdId), meta.activeDifficultyModifierIds());
        assertEquals(10, meta.destinyPoints());
        assertThrows(IllegalArgumentException.class, () -> meta.activateDifficultyModifier("unknown_mod"));
    }

    @Test
    void loadDifficultyModifiersRejectsNonZeroCostAndDuplicates(@TempDir Path tempDir) throws IOException {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(EffectRegistries.Definitions.empty());
        ContentLoader loader = new ContentLoader(warningLog);

        Path file = tempDir.resolve("upgrades.json");
        Files.writeString(file, """
            {
              "upgrades": [],
              "difficultyModifiers": [
                { "id": "ok_mod", "name": "Valid Mod", "cost": 0, "effects": [] },
                { "id": "paid_mod", "name": "Paid Mod", "cost": 5, "effects": [] },
                { "id": "ok_mod", "name": "Dup Mod", "cost": 0, "effects": [] },
                { "id": "bad_eff", "name": "Bad Eff", "cost": 0, "effects": ["unregistered"] }
              ]
            }
            """);

        ContentLoadResult<DifficultyModifierNode> result = loader.loadDifficultyModifiers(
            file,
            registries.upgradeAndModifier()
        );
        assertEquals(1, result.validEntries().size());
        assertEquals("ok_mod", result.validEntries().get(0).id());
        assertEquals(3, result.invalidEntries().size());
    }
}

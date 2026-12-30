package karmic.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
    private static final Path PROJECT_UPGRADES = Path.of("data", "upgrades.json");

    private static UpgradeTree sampleTree() {
        return new UpgradeTree(List.of(
            new PermanentUpgradeNode("root", "Root Node", 10, List.of(), List.of("up_root")),
            new PermanentUpgradeNode("branch_a", "Branch A", 20, List.of("root"), List.of("up_a")),
            new PermanentUpgradeNode("branch_b", "Branch B", 30, List.of("root"), List.of("up_b")),
            new PermanentUpgradeNode("capstone", "Capstone", 40, List.of("branch_a", "branch_b"), List.of("up_cap"))
        ));
    }

    private static MetaProgressionState metaWithKarma(int karma) {
        MetaProgressionState meta = new MetaProgressionState(sampleTree());
        meta.earnKarma(karma);
        return meta;
    }

    private static void purchaseWholeSampleTree(MetaProgressionState meta) {
        meta.purchaseUpgrade("root");
        meta.purchaseUpgrade("branch_a");
        meta.purchaseUpgrade("branch_b");
        meta.purchaseUpgrade("capstone");
    }

    // --- Karma and Destiny Points ---

    @Test
    void earningKarmaGrantsEqualDestinyPoints() {
        MetaProgressionState meta = metaWithKarma(50);
        assertEquals(50, meta.karmaPoints());
        assertEquals(50, meta.destinyPoints());
    }

    @Test
    void spendingKarmaDoesNotReduceDestinyPoints() {
        MetaProgressionState meta = metaWithKarma(50);
        meta.spendKarma(15);
        assertEquals(35, meta.karmaPoints());
        assertEquals(50, meta.destinyPoints());
    }

    @Test
    void purchasingUpgradeSpendsDestinyPointsButNotKarma() {
        MetaProgressionState meta = metaWithKarma(50);
        meta.purchaseUpgrade("root");
        assertEquals(50, meta.karmaPoints());
        assertEquals(40, meta.destinyPoints());
    }

    // --- Upgrade purchasing and refunds ---

    @Test
    void upgradeCannotBePurchasedBeforePrerequisites() {
        MetaProgressionState meta = metaWithKarma(100);
        assertFalse(meta.canPurchaseUpgrade("branch_a"));
        assertThrows(IllegalStateException.class, () -> meta.purchaseUpgrade("branch_a"));
    }

    @Test
    void upgradeCanBePurchasedOnlyOnce() {
        MetaProgressionState meta = metaWithKarma(100);
        meta.purchaseUpgrade("root");
        assertThrows(IllegalStateException.class, () -> meta.purchaseUpgrade("root"));
    }

    @Test
    void purchasingUnlockedUpgradeTracksSpentDestinyPoints() {
        MetaProgressionState meta = metaWithKarma(100);
        meta.purchaseUpgrade("root");
        assertTrue(meta.canPurchaseUpgrade("branch_a"));
        meta.purchaseUpgrade("branch_a");
        assertEquals(70, meta.destinyPoints());
        assertEquals(30, meta.spentDestinyPoints());
    }

    @Test
    void upgradesCannotBePurchasedDuringRun() {
        MetaProgressionState meta = metaWithKarma(100);
        meta.purchaseUpgrade("root");
        meta.setInRun(true);
        assertFalse(meta.canPurchaseUpgrade("branch_b"));
        assertThrows(IllegalStateException.class, () -> meta.purchaseUpgrade("branch_b"));
    }

    @Test
    void upgradesCannotBeRefundedDuringRun() {
        MetaProgressionState meta = metaWithKarma(100);
        meta.purchaseUpgrade("root");
        meta.setInRun(true);
        assertThrows(IllegalStateException.class, meta::refundAllUpgrades);
    }

    @Test
    void refundOutsideRunRestoresAllSpentDestinyPoints() {
        MetaProgressionState meta = metaWithKarma(100);
        meta.purchaseUpgrade("root");
        meta.purchaseUpgrade("branch_a");
        assertEquals(30, meta.refundAllUpgrades());
        assertEquals(100, meta.destinyPoints());
        assertEquals(0, meta.spentDestinyPoints());
        assertTrue(meta.ownedUpgradeIds().isEmpty());
    }

    // --- Difficulty modifiers ---

    @Test
    void difficultyModifiersStartLockedAndCannotBeActivated() {
        MetaProgressionState meta = metaWithKarma(100);
        assertFalse(meta.difficultyModifiersUnlocked());
        assertThrows(IllegalStateException.class, () -> meta.activateDifficultyModifier("mod_1"));
    }

    @Test
    void difficultyModifiersStayLockedUntilEveryUpgradeIsOwned() {
        MetaProgressionState meta = metaWithKarma(100);
        meta.purchaseUpgrade("root");
        meta.purchaseUpgrade("branch_a");
        meta.purchaseUpgrade("branch_b");
        assertFalse(meta.difficultyModifiersUnlocked());
    }

    @Test
    void purchasingFullTreeUnlocksDifficultyModifiers() {
        MetaProgressionState meta = metaWithKarma(100);
        purchaseWholeSampleTree(meta);
        assertTrue(meta.difficultyModifiersUnlocked());
    }

    @Test
    void refundingUpgradesDoesNotRelockDifficultyModifiers() {
        MetaProgressionState meta = metaWithKarma(100);
        purchaseWholeSampleTree(meta);
        assertEquals(100, meta.refundAllUpgrades());
        assertTrue(meta.difficultyModifiersUnlocked());
    }

    @Test
    void multipleZeroCostDifficultyModifiersCanBeActiveTogether() {
        MetaProgressionState meta = metaWithKarma(100);
        purchaseWholeSampleTree(meta);
        meta.refundAllUpgrades();
        meta.activateDifficultyModifier("mod_1");
        meta.activateDifficultyModifier("mod_2");
        assertEquals(Set.of("mod_1", "mod_2"), meta.activeDifficultyModifierIds());
        assertEquals(100, meta.karmaPoints());
        assertEquals(100, meta.destinyPoints());
    }

    @Test
    void difficultyModifierCanBeDeactivated() {
        MetaProgressionState meta = metaWithKarma(100);
        purchaseWholeSampleTree(meta);
        meta.activateDifficultyModifier("mod_1");
        meta.activateDifficultyModifier("mod_2");
        meta.deactivateDifficultyModifier("mod_1");
        assertEquals(Set.of("mod_2"), meta.activeDifficultyModifierIds());
    }

    @Test
    void difficultyModifiersCannotBeToggledDuringRun() {
        MetaProgressionState meta = metaWithKarma(100);
        purchaseWholeSampleTree(meta);
        meta.activateDifficultyModifier("mod_2");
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
    void upgradeTreeRejectsUnknownPrerequisites() {
        assertThrows(IllegalArgumentException.class, () -> new UpgradeTree(List.of(
            new PermanentUpgradeNode("a", "A", 1, List.of("missing"), List.of())
        )));
    }

    @Test
    void upgradeTreeRejectsPrerequisiteCycles() {
        assertThrows(IllegalArgumentException.class, () -> new UpgradeTree(List.of(
            new PermanentUpgradeNode("a", "A", 1, List.of("b"), List.of()),
            new PermanentUpgradeNode("b", "B", 1, List.of("a"), List.of())
        )));
    }

    // --- Project data: difficultyModifiers in data/upgrades.json ---

    @TempDir
    Path tempDir;

    @Test
    void projectDifficultyModifiersLoadWithoutInvalidEntries() throws IOException {
        ContentLoadResult<DifficultyModifierNode> loaded = loadProjectDifficultyModifiers();
        assertTrue(loaded.invalidEntries().isEmpty(), "Unexpected invalid entries: " + loaded.invalidEntries());
        assertFalse(loaded.validEntries().isEmpty());
        assertEquals(rawProjectModifiers().size(), loaded.validEntries().size());
    }

    @Test
    void projectDifficultyModifiersAllCostZero() throws IOException {
        for (DifficultyModifierNode mod : loadProjectDifficultyModifiers().validEntries()) {
            assertEquals(0, mod.cost(), mod.id());
        }
    }

    @Test
    void projectDifficultyModifierEffectsAndParamsMatchJson() throws IOException {
        List<JsonNode> raw = rawProjectModifiers();
        List<DifficultyModifierNode> loaded = loadProjectDifficultyModifiers().validEntries();
        for (int i = 0; i < loaded.size(); i++) {
            DifficultyModifierNode mod = loaded.get(i);
            JsonNode rawEffects = raw.get(i).path("effects");
            assertEquals(raw.get(i).path("id").asText(), mod.id());
            assertEquals(rawEffects.size(), mod.effects().size(), mod.id());
            for (int e = 0; e < rawEffects.size(); e++) {
                JsonNode rawEffect = rawEffects.get(e);
                assertEquals(rawEffect.path("id").asText(), mod.effectIds().get(e), mod.id());
                if (rawEffect.has("percent")) {
                    assertEquals(rawEffect.get("percent").asDouble(),
                        ((Number) mod.effects().get(e).params().get("percent")).doubleValue(), 1e-9, mod.id());
                }
            }
        }
    }

    @Test
    void projectDifficultyModifiersEachGrantKarmaRewardBonus() throws IOException {
        for (DifficultyModifierNode mod : loadProjectDifficultyModifiers().validEntries()) {
            assertTrue(mod.effectIds().contains(PreRunUpgradeEffects.KARMA_REWARD_PERCENT),
                mod.id() + " should reward extra Karma for its added difficulty");
        }
    }

    @Test
    void projectDifficultyModifiersStayLockedUntilAllPermanentUpgradesOwned() throws IOException {
        MetaProgressionState meta = metaWithProjectModifiers();
        String firstId = loadProjectDifficultyModifiers().validEntries().get(0).id();
        assertFalse(meta.difficultyModifiersUnlocked());
        assertThrows(IllegalStateException.class, () -> meta.activateDifficultyModifier(firstId));
    }

    @Test
    void projectDifficultyModifiersCanAllBeActiveAfterUnlockAndRefund() throws IOException {
        MetaProgressionState meta = metaWithProjectModifiers();
        meta.purchaseUpgrade("root");
        assertTrue(meta.difficultyModifiersUnlocked());
        assertEquals(10, meta.refundAllUpgrades());
        assertTrue(meta.difficultyModifiersUnlocked());

        Set<String> ids = new java.util.LinkedHashSet<>();
        for (DifficultyModifierNode mod : loadProjectDifficultyModifiers().validEntries()) {
            meta.activateDifficultyModifier(mod.id());
            ids.add(mod.id());
        }
        assertEquals(ids, meta.activeDifficultyModifierIds());
        assertEquals(10, meta.destinyPoints());
    }

    @Test
    void activatingUnknownDifficultyModifierIsRejected() throws IOException {
        MetaProgressionState meta = metaWithProjectModifiers();
        meta.purchaseUpgrade("root");
        assertThrows(IllegalArgumentException.class, () -> meta.activateDifficultyModifier("unknown_mod"));
    }

    private ContentLoadResult<DifficultyModifierNode> loadProjectDifficultyModifiers() throws IOException {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(), List.of(), List.of(), List.of(),
            java.util.stream.Stream.concat(
                PreRunUpgradeEffects.all().stream(),
                karmic.combat.BuiltInCombatDifficultyEffects.all().stream()
            ).toList()
        ));
        return new ContentLoader(new WarningLog(tempDir.resolve("warnings.log")))
            .loadDifficultyModifiers(PROJECT_UPGRADES, registries.upgradeAndModifier());
    }

    private MetaProgressionState metaWithProjectModifiers() throws IOException {
        UpgradeTree tree = new UpgradeTree(
            List.of(new PermanentUpgradeNode("root", "Root", 10, List.of(), List.of("up_root"))),
            loadProjectDifficultyModifiers().validEntries()
        );
        MetaProgressionState meta = new MetaProgressionState(tree);
        meta.earnKarma(10);
        return meta;
    }

    private static List<JsonNode> rawProjectModifiers() throws IOException {
        List<JsonNode> modifiers = new java.util.ArrayList<>();
        new ObjectMapper().readTree(PROJECT_UPGRADES.toFile()).path("difficultyModifiers").forEach(modifiers::add);
        return modifiers;
    }

    @Test
    void loadDifficultyModifiersRejectsNonZeroCostAndDuplicates() throws IOException {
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

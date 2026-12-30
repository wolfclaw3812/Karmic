package karmic.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.combat.BuiltInCombatDifficultyEffects;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.data.EngineDataBootstrap;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.UpgradeAndModifierDefinition;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpgradeTreeDataAndEffectsTest {
    private static EffectRegistries initializedRegistries() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(),
            List.of(),
            List.of(),
            List.of(
                () -> "t1",
                () -> "t2",
                () -> "t3"
            ),
            PreRunUpgradeEffects.all()
        ));
        return registries;
    }

    private static List<UpgradeAndModifierDefinition> allUpgradeAndModifierDefinitions() {
        return Stream.concat(
            PreRunUpgradeEffects.all().stream(),
            BuiltInCombatDifficultyEffects.all().stream()
        ).toList();
    }

    private static Path resolveProjectDataFile(String filename) {
        Path path = Path.of("data", filename);
        return Files.exists(path) ? path : Path.of("..", "data", filename);
    }

    private static ContentLoadResult<PermanentUpgradeNode> loadProjectUpgrades(
        Path tempDir,
        EffectRegistries registries
    ) throws IOException {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        ContentLoader loader = new ContentLoader(warningLog);
        return loader.loadUpgrades(resolveProjectDataFile("upgrades.json"), registries.upgradeAndModifier());
    }

    private static List<Talent> dummyTalents() {
        return List.of(
            new Talent("t1", "Talent 1", List.of("t1")),
            new Talent("t2", "Talent 2", List.of("t2")),
            new Talent("t3", "Talent 3", List.of("t3"))
        );
    }

    private static Map<Element, Integer> baseSpiritRoots(int value) {
        EnumMap<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element element : Element.values()) {
            roots.put(element, value);
        }
        return roots;
    }

    private static List<JsonNode> rawProjectArray(String field) throws IOException {
        List<JsonNode> entries = new java.util.ArrayList<>();
        new ObjectMapper().readTree(resolveProjectDataFile("upgrades.json").toFile()).path(field).forEach(entries::add);
        return entries;
    }

    /** Sums the numeric "amount" param of every effect with {@code effectId} across the whole tree. */
    private static double totalAmount(UpgradeTree tree, String effectId) {
        return tree.nodesInTopologicalOrder().stream()
            .flatMap(node -> node.effects().stream())
            .filter(effect -> effect.effectId().equals(effectId))
            .mapToDouble(effect -> ((Number) effect.params().get("amount")).doubleValue())
            .sum();
    }

    private static final int BASE_ROOT = 100;
    private static final int BASE_MAX_HP = 50;
    private static final double BASE_SPEED = 20.0;
    private static final int BASE_ROOT_REROLL_COST = 2;
    private static final int BASE_TALENT_REROLL_COST = 5;
    private static final PreRunConfig BONUS_CONFIG = new PreRunConfig(
        0, 1024, BASE_ROOT_REROLL_COST, BASE_TALENT_REROLL_COST, BASE_MAX_HP, BASE_SPEED
    );

    private record FullTreeRun(UpgradeTree tree, MetaProgressionState meta, InitializedRunState state) {}

    private static FullTreeRun initializeWithFullProjectTree(Path tempDir) throws IOException {
        EffectRegistries registries = initializedRegistries();
        UpgradeTree tree = new UpgradeTree(loadProjectUpgrades(tempDir, registries).validEntries());
        MetaProgressionState meta = new MetaProgressionState(tree);
        meta.earnKarma(tree.nodesInTopologicalOrder().stream().mapToInt(PermanentUpgradeNode::cost).sum());
        for (PermanentUpgradeNode node : tree.nodesInTopologicalOrder()) {
            meta.purchaseUpgrade(node.id());
        }
        InitializedRunState state = PreRunInitializer.initialize(
            BONUS_CONFIG, new GameRandom(42L), meta, registries, baseSpiritRoots(BASE_ROOT), dummyTalents()
        );
        return new FullTreeRun(tree, meta, state);
    }

    // --- Project data/upgrades.json ---

    @Test
    void projectUpgradesJsonHasNoInvalidEntries(@TempDir Path tempDir) throws IOException {
        ContentLoadResult<PermanentUpgradeNode> loaded = loadProjectUpgrades(tempDir, initializedRegistries());
        assertTrue(loaded.invalidEntries().isEmpty(), "Expected no invalid entries: " + loaded.invalidEntries());
    }

    @Test
    void projectUpgradesJsonBuildsTreeContainingEveryDefinedNode(@TempDir Path tempDir) throws IOException {
        List<JsonNode> raw = rawProjectArray("upgrades");
        UpgradeTree tree = new UpgradeTree(loadProjectUpgrades(tempDir, initializedRegistries()).validEntries());
        assertFalse(raw.isEmpty());
        assertEquals(raw.size(), tree.size());
        for (JsonNode node : raw) {
            assertTrue(tree.find(node.path("id").asText()).isPresent(), node.path("id").asText());
        }
    }

    @Test
    void projectUpgradeEffectsMatchJson(@TempDir Path tempDir) throws IOException {
        UpgradeTree tree = new UpgradeTree(loadProjectUpgrades(tempDir, initializedRegistries()).validEntries());
        for (JsonNode raw : rawProjectArray("upgrades")) {
            List<String> expected = new java.util.ArrayList<>();
            raw.path("effects").forEach(effect -> expected.add(effect.isTextual() ? effect.asText() : effect.path("id").asText()));
            List<String> actual = tree.find(raw.path("id").asText()).orElseThrow().effects().stream()
                .map(UpgradeEffectInvocation::effectId).toList();
            assertEquals(expected, actual, raw.path("id").asText());
        }
    }

    @Test
    void purchasingAllProjectUpgradesUnlocksDifficultyModifiers(@TempDir Path tempDir) throws IOException {
        FullTreeRun run = initializeWithFullProjectTree(tempDir);
        assertEquals(0, run.meta().destinyPoints());
        assertTrue(run.meta().difficultyModifiersUnlocked());
    }

    @Test
    void difficultyModifiersAreLockedBeforeAnyProjectUpgradePurchase(@TempDir Path tempDir) throws IOException {
        UpgradeTree tree = new UpgradeTree(loadProjectUpgrades(tempDir, initializedRegistries()).validEntries());
        assertFalse(new MetaProgressionState(tree).difficultyModifiersUnlocked());
    }

    @Test
    void fullProjectTreeAddsTotalMaxHpBonus(@TempDir Path tempDir) throws IOException {
        FullTreeRun run = initializeWithFullProjectTree(tempDir);
        int expected = BASE_MAX_HP + (int) totalAmount(run.tree(), PreRunUpgradeEffects.ADD_MAX_HP);
        assertEquals(expected, run.state().maxHp());
        assertEquals(expected, run.state().currentHp());
    }

    @Test
    void fullProjectTreeAddsTotalSpeedBonus(@TempDir Path tempDir) throws IOException {
        FullTreeRun run = initializeWithFullProjectTree(tempDir);
        assertEquals(BASE_SPEED + totalAmount(run.tree(), PreRunUpgradeEffects.ADD_SPEED),
            run.state().speed(), 1e-9);
    }

    @Test
    void fullProjectTreeAddsTotalCultivationBonus(@TempDir Path tempDir) throws IOException {
        FullTreeRun run = initializeWithFullProjectTree(tempDir);
        assertEquals((int) totalAmount(run.tree(), PreRunUpgradeEffects.ADD_CULTIVATION_POINTS),
            run.state().cultivationPoints());
    }

    @Test
    void fullProjectTreeHighestRootBonusesStackOnFirstTiedElement(@TempDir Path tempDir) throws IOException {
        FullTreeRun run = initializeWithFullProjectTree(tempDir);
        // All roots tie at BASE_ROOT, so METAL (first in Element order) wins and keeps winning.
        int highestBonus = (int) totalAmount(run.tree(), PreRunUpgradeEffects.ADD_HIGHEST_SPIRIT_ROOT);
        int allBonus = (int) totalAmount(run.tree(), PreRunUpgradeEffects.ADD_ALL_SPIRIT_ROOTS);
        assertEquals(BASE_ROOT + allBonus + highestBonus, run.state().spiritRoots().get(Element.METAL));
    }

    @Test
    void fullProjectTreeAddsAllSpiritRootBonusesToTotal(@TempDir Path tempDir) throws IOException {
        FullTreeRun run = initializeWithFullProjectTree(tempDir);
        int expectedTotal = BASE_ROOT * Element.values().length
            + (int) totalAmount(run.tree(), PreRunUpgradeEffects.ADD_HIGHEST_SPIRIT_ROOT)
            + (int) totalAmount(run.tree(), PreRunUpgradeEffects.ADD_SPIRIT_ROOT)
            + Element.values().length * (int) totalAmount(run.tree(), PreRunUpgradeEffects.ADD_ALL_SPIRIT_ROOTS);
        assertEquals(expectedTotal, run.state().spiritRoots().values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void fullProjectTreeReducesRootRerollBaseCost(@TempDir Path tempDir) throws IOException {
        FullTreeRun run = initializeWithFullProjectTree(tempDir);
        int base = BASE_ROOT_REROLL_COST;
        int expected = Math.max(0, base - (int) totalAmount(run.tree(), PreRunUpgradeEffects.REDUCE_ROOT_REROLL_BASE_COST));
        assertEquals(expected, PreRunUpgradeEffects.effectiveBaseRootRerollCost(base, run.meta()));
    }

    @Test
    void fullProjectTreeReducesTalentRerollBaseCost(@TempDir Path tempDir) throws IOException {
        FullTreeRun run = initializeWithFullProjectTree(tempDir);
        int base = BASE_TALENT_REROLL_COST;
        int expected = Math.max(0, base - (int) totalAmount(run.tree(), PreRunUpgradeEffects.REDUCE_TALENT_REROLL_BASE_COST));
        assertEquals(expected, PreRunUpgradeEffects.effectiveBaseTalentRerollCost(base, run.meta()));
    }

    @Test
    void loadUpgradesRejectsMalformedNodesUnknownPrerequisitesAndCycles(@TempDir Path tempDir) throws IOException {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        EffectRegistries registries = initializedRegistries();
        ContentLoader loader = new ContentLoader(warningLog);

        Path file = tempDir.resolve("upgrades.json");
        Files.writeString(file, """
            {
              "upgrades": [
                {
                  "id": "root",
                  "name": "Root",
                  "cost": 5,
                  "prerequisites": [],
                  "effects": [{ "id": "add_max_hp", "amount": 5 }]
                },
                {
                  "id": "child",
                  "name": "Child",
                  "cost": 10,
                  "prerequisites": ["root"],
                  "effects": [{ "id": "add_speed", "amount": 1.5 }]
                },
                {
                  "id": "capstone",
                  "name": "Capstone",
                  "cost": 15,
                  "prerequisites": ["child"],
                  "effects": []
                },
                {
                  "id": "bad_effect",
                  "name": "Bad Effect",
                  "cost": 5,
                  "effects": ["nonexistent_effect"]
                },
                {
                  "id": "missing_effects",
                  "name": "Missing Effects",
                  "cost": 5
                },
                {
                  "id": "orphan_of_bad",
                  "name": "Orphan",
                  "cost": 5,
                  "prerequisites": ["bad_effect"],
                  "effects": [{ "id": "add_max_hp", "amount": 3 }]
                },
                {
                  "id": "cycle_a",
                  "name": "Cycle A",
                  "cost": 5,
                  "prerequisites": ["cycle_b"],
                  "effects": [{ "id": "add_max_hp", "amount": 2 }]
                },
                {
                  "id": "cycle_b",
                  "name": "Cycle B",
                  "cost": 5,
                  "prerequisites": ["cycle_a"],
                  "effects": [{ "id": "add_max_hp", "amount": 2 }]
                },
                {
                  "id": "negative_cost",
                  "name": "Negative Cost",
                  "cost": -1,
                  "effects": [{ "id": "add_max_hp", "amount": 2 }]
                },
                {
                  "id": "self_dep",
                  "name": "Self Dep",
                  "cost": 5,
                  "prerequisites": ["self_dep"],
                  "effects": [{ "id": "add_max_hp", "amount": 2 }]
                }
              ]
            }
            """);

        ContentLoadResult<PermanentUpgradeNode> result = loader.loadUpgrades(file, registries.upgradeAndModifier());
        assertEquals(3, result.validEntries().size());
        assertEquals(List.of("root", "child", "capstone"), result.validEntries().stream().map(PermanentUpgradeNode::id).toList());
        assertEquals(7, result.invalidEntries().size());

        UpgradeTree tree = new UpgradeTree(result.validEntries());
        assertEquals(3, tree.size());
    }

    @Test
    void addActiveAbilityEffectGrantsConfiguredAbilityAtRunStart() {
        EffectRegistries registries = initializedRegistries();
        PermanentUpgradeNode abilityNode = new PermanentUpgradeNode(
            "grant_strike",
            "Grant Strike",
            "Starts with Basic Attack.",
            5,
            List.of(),
            List.of(new UpgradeEffectInvocation(
                PreRunUpgradeEffects.ADD_ACTIVE_ABILITY,
                Map.of("abilityId", "basic_1_attack")
            ))
        );
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of(abilityNode)));
        meta.earnKarma(10);
        meta.purchaseUpgrade("grant_strike");

        InitializedRunState state = PreRunInitializer.initialize(
            new PreRunConfig(0, 1024, 2, 5, 50, 20.0),
            new GameRandom(7L),
            meta,
            registries,
            baseSpiritRoots(10),
            dummyTalents()
        );
        assertEquals(List.of("basic_1_attack"), state.activeAbilityIds());
    }

    @Test
    void addSpiritRootEffectRejectsUnknownElementParameter() {
        EffectRegistries registries = initializedRegistries();
        PermanentUpgradeNode invalidElementNode = new PermanentUpgradeNode(
            "bad_element",
            "Bad Element",
            "",
            5,
            List.of(),
            List.of(new UpgradeEffectInvocation(
                PreRunUpgradeEffects.ADD_SPIRIT_ROOT,
                Map.of("element", "VOID", "amount", 10)
            ))
        );
        MetaProgressionState badMeta = new MetaProgressionState(new UpgradeTree(List.of(invalidElementNode)));
        badMeta.earnKarma(10);
        badMeta.purchaseUpgrade("bad_element");

        assertThrows(IllegalArgumentException.class, () -> PreRunInitializer.initialize(
            new PreRunConfig(0, 1024, 2, 5, 50, 20.0),
            new GameRandom(7L),
            badMeta,
            registries,
            baseSpiritRoots(10),
            dummyTalents()
        ));
    }

    @Test
    void bootstrapLoadsEveryProjectUpgradeIntoTree(@TempDir Path tempDir) throws IOException {
        EngineDataBootstrap bootstrap = bootstrapWithProjectUpgrades(tempDir);
        assertTrue(bootstrap.upgrades().invalidEntries().isEmpty());
        assertEquals(rawProjectArray("upgrades").size(), bootstrap.upgradeTree().size());
    }

    @Test
    void bootstrapLoadsEveryProjectDifficultyModifierIntoTree(@TempDir Path tempDir) throws IOException {
        EngineDataBootstrap bootstrap = bootstrapWithProjectUpgrades(tempDir);
        assertTrue(bootstrap.difficultyModifiers().invalidEntries().isEmpty());
        assertEquals(rawProjectArray("difficultyModifiers").size(), bootstrap.upgradeTree().difficultyModifiers().size());
    }

    private static EngineDataBootstrap bootstrapWithProjectUpgrades(Path tempDir) throws IOException {
        Path dataDir = Files.createDirectories(tempDir.resolve("data"));
        Files.createDirectories(dataDir.resolve("pools"));
        Path localizationDir = Files.createDirectories(dataDir.resolve("localization"));

        Files.copy(resolveProjectDataFile("variables.json"), dataDir.resolve("variables.json"));
        Files.copy(resolveProjectDataFile("upgrades.json"), dataDir.resolve("upgrades.json"));
        Files.writeString(localizationDir.resolve("en.json"), "{}");

        return EngineDataBootstrap.start(
            tempDir,
            new EffectRegistries.Definitions(
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                allUpgradeAndModifierDefinitions()
            )
        );
    }

    private static InitializedRunState initializeWithAttunement(long seed, Map<Element, Integer> roots) {
        PermanentUpgradeNode attunement = new PermanentUpgradeNode(
            "attunement_1",
            "Attunement I",
            "Begin each run with +1 to your strongest Spirit Root.",
            10,
            List.of(),
            List.of(new UpgradeEffectInvocation(
                PreRunUpgradeEffects.ADD_HIGHEST_SPIRIT_ROOT,
                Map.of("amount", 1)
            ))
        );
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of(attunement)));
        meta.earnKarma(10);
        meta.purchaseUpgrade("attunement_1");
        return PreRunInitializer.initialize(
            new PreRunConfig(0, 1024, 2, 5, 50, 20.0), new GameRandom(seed), meta, initializedRegistries(), roots, dummyTalents()
        );
    }

    @Test
    void addHighestSpiritRootBoostsOnlyTheClearHighestRoot() {
        InitializedRunState state = initializeWithAttunement(1L, Map.of(
            Element.METAL, 10,
            Element.WOOD, 25,
            Element.WATER, 50,
            Element.FIRE, 40,
            Element.EARTH, 15
        ));
        assertEquals(10, state.spiritRoots().get(Element.METAL));
        assertEquals(25, state.spiritRoots().get(Element.WOOD));
        assertEquals(51, state.spiritRoots().get(Element.WATER));
        assertEquals(40, state.spiritRoots().get(Element.FIRE));
        assertEquals(15, state.spiritRoots().get(Element.EARTH));
    }

    @Test
    void addHighestSpiritRootBreaksTiesByElementOrder() {
        // WOOD and FIRE tie at 60; WOOD comes first in Element.values().
        InitializedRunState state = initializeWithAttunement(2L, Map.of(
            Element.METAL, 30,
            Element.WOOD, 60,
            Element.WATER, 20,
            Element.FIRE, 60,
            Element.EARTH, 10
        ));
        assertEquals(61, state.spiritRoots().get(Element.WOOD));
        assertEquals(60, state.spiritRoots().get(Element.FIRE));
    }

    @Test
    void addHighestSpiritRootClampsAtMaxSpiritRoot() {
        InitializedRunState state = initializeWithAttunement(3L, Map.of(
            Element.METAL, 1024,
            Element.WOOD, 500,
            Element.WATER, 500,
            Element.FIRE, 500,
            Element.EARTH, 500
        ));
        assertEquals(1024, state.spiritRoots().get(Element.METAL));
    }
}

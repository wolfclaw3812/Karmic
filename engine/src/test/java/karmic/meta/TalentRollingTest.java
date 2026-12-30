package karmic.meta;

import karmic.combat.BuiltInCombatEffects;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.data.VariablesLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.RunStartEffectInvocation;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.TalentRarity;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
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

class TalentRollingTest {
    @TempDir
    Path tempDir;

    private static int distinctIds(List<Talent> talents) {
        return new HashSet<>(talents.stream().map(Talent::id).toList()).size();
    }

    // --- Talent reroll cost and locks ---

    @Test
    void talentRerollCostDoublesPerLockedSlot() {
        assertEquals(15, TalentRoller.rerollCost(15, 0));
        assertEquals(30, TalentRoller.rerollCost(15, 1));
        assertEquals(60, TalentRoller.rerollCost(15, 2));
    }

    private record LockedSession(MetaProgressionState meta, PreRunSetupSession session, List<Talent> initial) {}

    /** 100 Karma, slots 0 and 2 locked (reroll cost 60). */
    private static LockedSession sessionWithOuterSlotsLocked() {
        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        meta.earnKarma(100);
        PreRunSetupSession session = new PreRunSetupSession(new GameRandom(99L), defaultConfig(), meta, sampleTalents(5));
        List<Talent> initial = session.currentTalents();
        session.lockTalentSlot(0);
        session.lockTalentSlot(2);
        return new LockedSession(meta, session, initial);
    }

    @Test
    void initialTalentOfferHasThreeDistinctTalents() {
        List<Talent> initial = sessionWithOuterSlotsLocked().initial();
        assertEquals(3, initial.size());
        assertEquals(3, distinctIds(initial));
    }

    @Test
    void lockingTalentSlotsRaisesCurrentRerollCost() {
        assertEquals(60, sessionWithOuterSlotsLocked().session().currentTalentRerollCost());
    }

    @Test
    void talentRerollKeepsLockedSlotsAndOffersDistinctTalents() {
        LockedSession locked = sessionWithOuterSlotsLocked();
        List<Talent> after = locked.session().rerollTalents();
        assertEquals(locked.initial().get(0), after.get(0));
        assertEquals(locked.initial().get(2), after.get(2));
        assertEquals(3, distinctIds(after));
    }

    @Test
    void talentRerollChargesKarmaWithoutInflatingBaseCost() {
        LockedSession locked = sessionWithOuterSlotsLocked();
        locked.session().rerollTalents();
        assertEquals(40, locked.meta().karmaPoints());
        assertEquals(60, locked.session().currentTalentRerollCost());
    }

    @Test
    void insufficientKarmaBlocksTalentReroll() {
        LockedSession locked = sessionWithOuterSlotsLocked();
        locked.session().rerollTalents();
        assertFalse(locked.session().canRerollTalents());
        assertThrows(IllegalStateException.class, locked.session()::rerollTalents);
    }

    @Test
    void lockingAllTalentSlotsDisablesReroll() {
        LockedSession locked = sessionWithOuterSlotsLocked();
        locked.meta().earnKarma(200);
        locked.session().setLockedTalentSlots(Set.of(0, 1, 2));
        assertFalse(locked.session().canRerollTalents());
        assertThrows(IllegalStateException.class, locked.session()::rerollTalents);
    }

    // --- reduce_talent_reroll_base_cost upgrade ---

    private static MetaProgressionState metaWithDestinedTalent() {
        PermanentUpgradeNode destinedTalent = new PermanentUpgradeNode(
            "destined_talent",
            "Destined Talent",
            "Decrease the base cost of Talent rerolling by 1.",
            30,
            List.of(),
            List.of(new UpgradeEffectInvocation(PreRunUpgradeEffects.REDUCE_TALENT_REROLL_BASE_COST, Map.of("amount", 1)))
        );
        return metaWithSingleUpgrade(destinedTalent, 50);
    }

    /** Base talent reroll cost 5, reduced to 4 by the owned upgrade. */
    private static PreRunSetupSession destinedSession(MetaProgressionState meta) {
        return new PreRunSetupSession(new GameRandom(101L), new PreRunConfig(0, 1024, 2, 5, 50, 20.0), meta, namedTalents(4));
    }

    @Test
    void reduceTalentRerollUpgradeLowersEffectiveBaseCost() {
        assertEquals(4, destinedSession(metaWithDestinedTalent()).currentTalentRerollCost());
    }

    @Test
    void reducedTalentRerollBaseCostStillScalesWithLocksAndIsCharged() {
        MetaProgressionState meta = metaWithDestinedTalent();
        PreRunSetupSession session = destinedSession(meta);
        session.lockTalentSlot(0);
        // 1 locked -> 4 * 2^1 = 8
        assertEquals(8, session.currentTalentRerollCost());
        int karmaBefore = meta.karmaPoints();
        session.rerollTalents();
        assertEquals(karmaBefore - 8, meta.karmaPoints());
    }

    @Test
    void reducedTalentRerollBaseCostClampsAtZero() {
        assertEquals(0, PreRunUpgradeEffects.effectiveBaseTalentRerollCost(0, metaWithDestinedTalent()));
    }

    @Test
    void startRunSucceedsWithReduceTalentRerollUpgradeOwned() {
        MetaProgressionState meta = metaWithDestinedTalent();
        InitializedRunState state = destinedSession(meta).startRun(namedTalentRegistries(4));
        assertTrue(meta.isInRun());
        assertEquals(1, state.activeUpgrades().size());
    }

    // --- Rarity weights ---

    private PreRunConfig projectConfig() throws IOException {
        return PreRunConfig.fromVariables(
            new VariablesLoader(new WarningLog(tempDir.resolve("warnings.log"))).load(Path.of("data", "variables.json"))
        );
    }

    private static Talent talent(String id, TalentRarity rarity) {
        return new Talent(id, id, rarity, List.of(RunStartEffectInvocation.of("e")), null);
    }

    private static final List<Talent> RARITY_POOL = List.of(
        talent("c1", TalentRarity.COMMON),
        talent("c2", TalentRarity.COMMON),
        talent("c3", TalentRarity.COMMON),
        talent("l1", TalentRarity.LEGENDARY)
    );

    @Test
    void projectTalentRarityWeightsAreValid() throws IOException {
        Map<TalentRarity, Integer> weights = projectConfig().talentRarityWeights();
        assertTrue(weights.get(TalentRarity.COMMON) > 0);
        assertTrue(weights.get(TalentRarity.UNCOMMON) >= 0);
        assertTrue(weights.get(TalentRarity.RARE) >= 0);
        assertTrue(weights.get(TalentRarity.LEGENDARY) > 0);
    }

    @Test
    void rolledTalentsAreAlwaysDistinct() throws IOException {
        Map<TalentRarity, Integer> weights = projectConfig().talentRarityWeights();
        GameRandom random = new GameRandom(2026L);
        for (int i = 0; i < 1_000; i++) {
            assertEquals(3, distinctIds(TalentRoller.rollInitial(random, RARITY_POOL, weights)));
        }
    }

    @Test
    void firstSlotRarityFollowsProjectRarityWeights() throws IOException {
        Map<TalentRarity, Integer> weights = projectConfig().talentRarityWeights();
        int commonWeight = weights.get(TalentRarity.COMMON);
        int legendaryWeight = weights.get(TalentRarity.LEGENDARY);
        GameRandom random = new GameRandom(2026L);
        int legendaryFirst = 0;
        int trials = 10_000;
        for (int i = 0; i < trials; i++) {
            if (TalentRoller.rollInitial(random, RARITY_POOL, weights).getFirst().rarity() == TalentRarity.LEGENDARY) {
                legendaryFirst++;
            }
        }
        double expectedRate = legendaryWeight / (double) (commonWeight + legendaryWeight);
        double rate = legendaryFirst / (double) trials;
        assertTrue(Math.abs(rate - expectedRate) < 0.015,
            "Expected first-slot LEGENDARY rate near " + expectedRate + ", got " + rate);
    }

    @Test
    void zeroWeightRarityIsNeverRolledWhileEnoughPositiveWeightTalentsExist() {
        Map<TalentRarity, Integer> noLegendary = Map.of(
            TalentRarity.COMMON, 10,
            TalentRarity.UNCOMMON, 0,
            TalentRarity.RARE, 0,
            TalentRarity.LEGENDARY, 0
        );
        GameRandom random = new GameRandom(2026L);
        for (int i = 0; i < 100; i++) {
            assertTrue(TalentRoller.rollInitial(random, RARITY_POOL, noLegendary).stream()
                .allMatch(t -> t.rarity() == TalentRarity.COMMON));
        }
    }

    // --- Talent loader rarity parsing ---

    private ContentLoadResult<Talent> loadRarityFixture() throws IOException {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        Path file = tempDir.resolve("talents.json");
        Files.writeString(file, """
            {
              "talents": [
                { "id": "t_default", "name": "Default Common", "effects": [{ "id": "add_max_hp", "amount": 5 }] },
                { "id": "t_legendary", "name": "Legendary", "rarity": "legendary",
                  "effects": [{ "id": "add_cultivation_points", "amount": 2 }] },
                { "id": "t_invalid_rarity", "name": "Invalid Rarity", "rarity": "mythic",
                  "effects": [{ "id": "add_max_hp", "amount": 5 }] }
              ]
            }
            """);
        return new ContentLoader(new WarningLog(tempDir.resolve("loader-warnings.log"))).loadTalents(file, registries.runStart());
    }

    @Test
    void talentLoaderDefaultsMissingRarityToCommon() throws IOException {
        assertEquals(TalentRarity.COMMON, loadRarityFixture().validEntries().get(0).rarity());
    }

    @Test
    void talentLoaderParsesRarityCaseInsensitively() throws IOException {
        assertEquals(TalentRarity.LEGENDARY, loadRarityFixture().validEntries().get(1).rarity());
    }

    @Test
    void talentLoaderRejectsUnknownRarity() throws IOException {
        ContentLoadResult<Talent> loaded = loadRarityFixture();
        assertEquals(2, loaded.validEntries().size());
        assertEquals(1, loaded.invalidEntries().size());
        assertTrue(loaded.invalidEntries().get(0).diagnostic().contains("rarity"));
    }
}

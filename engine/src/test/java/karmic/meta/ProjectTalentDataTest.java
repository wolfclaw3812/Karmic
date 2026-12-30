package karmic.meta;

import karmic.combat.BuiltInCombatEffects;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.RunStartEffectInvocation;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.TalentRarity;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.run.RewardPoolCatalog;
import karmic.run.RunConfig;
import karmic.run.RunPhase;
import karmic.run.RunSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static karmic.meta.PreRunTestSupport.defaultConfig;
import static karmic.meta.PreRunTestSupport.singleCombatRunConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Live-data checks for data/talents.json; expected magnitudes are derived from each talent's own params. */
class ProjectTalentDataTest {
    @TempDir
    Path tempDir;

    private final EffectRegistries registries = builtInRegistries();

    private static EffectRegistries builtInRegistries() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        return registries;
    }

    private ContentLoadResult<Talent> loadProjectTalents() throws IOException {
        return new ContentLoader(new WarningLog(tempDir.resolve("talent-warnings.log")))
            .loadTalents(Path.of("data", "talents.json"), registries.runStart());
    }

    private Map<String, Talent> projectTalentsById() throws IOException {
        Map<String, Talent> byId = new LinkedHashMap<>();
        loadProjectTalents().validEntries().forEach(t -> byId.put(t.id(), t));
        return byId;
    }

    private Talent requireTalent(String id) throws IOException {
        Talent talent = projectTalentsById().get(id);
        assertNotNull(talent, "Expected " + id + " talent in data/talents.json");
        return talent;
    }

    private static RunStartEffectInvocation requireEffect(Talent talent, String effectId) {
        return talent.effects().stream()
            .filter(effect -> effect.effectId().equals(effectId))
            .findFirst()
            .orElseThrow(() -> new AssertionError(talent.id() + " has no " + effectId + " effect"));
    }

    private static int amount(Talent talent, String effectId) {
        return ((Number) requireEffect(talent, effectId).params().get("amount")).intValue();
    }

    // --- Catalog ---

    @Test
    void projectTalentsJsonHasNoInvalidEntries() throws IOException {
        ContentLoadResult<Talent> loaded = loadProjectTalents();
        assertTrue(loaded.invalidEntries().isEmpty(), "Expected no invalid Talents: " + loaded.invalidEntries());
    }

    @Test
    void projectTalentPoolCanFillEveryStartingTalentSlot() throws IOException {
        List<Talent> talents = loadProjectTalents().validEntries();
        assertTrue(talents.size() >= 4, "Expected at least 4 valid Talents so rerolls can offer alternatives");
        PreRunSetupSession session = new PreRunSetupSession(
            new GameRandom(2026L),
            new PreRunConfig(0, 1024, 2, 5, 55, 20.0),
            new MetaProgressionState(UpgradeTree.empty()),
            talents
        );
        assertEquals(3, session.startRun(registries).activeTalents().size());
    }

    @Test
    void severedRootsIsUncommon() throws IOException {
        assertEquals(TalentRarity.UNCOMMON, requireTalent("severed_roots").rarity());
    }

    @Test
    void qiReservoirIsRare() throws IOException {
        assertEquals(TalentRarity.RARE, requireTalent("qi_reservoir").rarity());
    }

    // --- Starter talent effects ---

    private static final int STARTER_BASE_HP = 55;
    private static final int STARTER_BASE_ROOT = 10;

    /** sturdy_constitution + early_insight + severed_roots on roots of 10 (WATER at 0 to observe clamping). */
    private InitializedRunState initializeStarterTalents() throws IOException {
        return PreRunInitializer.initialize(
            new PreRunConfig(0, 1024, 2, 5, STARTER_BASE_HP, 20.0),
            new GameRandom(2026L),
            new MetaProgressionState(UpgradeTree.empty()),
            registries,
            Map.of(
                Element.METAL, STARTER_BASE_ROOT,
                Element.WOOD, STARTER_BASE_ROOT,
                Element.WATER, 0,
                Element.FIRE, STARTER_BASE_ROOT,
                Element.EARTH, STARTER_BASE_ROOT
            ),
            List.of(requireTalent("sturdy_constitution"), requireTalent("early_insight"), requireTalent("severed_roots"))
        );
    }

    @Test
    void sturdyConstitutionAddsItsMaxHpAmount() throws IOException {
        int bonus = amount(requireTalent("sturdy_constitution"), PreRunUpgradeEffects.ADD_MAX_HP);
        assertTrue(bonus > 0);
        InitializedRunState state = initializeStarterTalents();
        assertEquals(STARTER_BASE_HP + bonus, state.maxHp());
        assertEquals(STARTER_BASE_HP + bonus, state.currentHp());
    }

    @Test
    void earlyInsightAddsItsCultivationAmount() throws IOException {
        int bonus = amount(requireTalent("early_insight"), PreRunUpgradeEffects.ADD_CULTIVATION_POINTS);
        assertEquals(bonus, initializeStarterTalents().cultivationPoints());
    }

    @Test
    void severedRootsLowersEveryRootByItsAmount() throws IOException {
        int delta = amount(requireTalent("severed_roots"), PreRunUpgradeEffects.ADD_ALL_SPIRIT_ROOTS);
        assertTrue(delta < 0, "severed_roots is a drawback talent");
        assertEquals(STARTER_BASE_ROOT + delta, initializeStarterTalents().spiritRoots().get(Element.METAL));
    }

    @Test
    void severedRootsClampsRootsAtZero() throws IOException {
        assertEquals(0, initializeStarterTalents().spiritRoots().get(Element.WATER));
    }

    // --- qi_reservoir: bonus passive slot + starting passive ---

    private String qiReservoirPassiveId() throws IOException {
        Object id = requireEffect(requireTalent("qi_reservoir"), "add_passive_ability").params().get("abilityId");
        assertNotNull(id, "qi_reservoir add_passive_ability must name an abilityId");
        return id.toString();
    }

    private int qiReservoirBonusSlots() throws IOException {
        return amount(requireTalent("qi_reservoir"), "add_passive_slots");
    }

    private Ability projectAbility(String id) throws IOException {
        return new ContentLoader(new WarningLog(tempDir.resolve("ability-warnings.log")))
            .loadAbilities(Path.of("data", "abilities.json"), registries.ability())
            .validEntries().stream()
            .filter(a -> a.id().equals(id))
            .findFirst()
            .orElseThrow(() -> new AssertionError(id + " missing from data/abilities.json"));
    }

    private InitializedRunState initializeWithQiReservoir() throws IOException {
        return PreRunInitializer.initialize(
            defaultConfig(),
            new GameRandom(42L),
            new MetaProgressionState(UpgradeTree.empty()),
            registries,
            Map.of(),
            List.of(requireTalent("sturdy_constitution"), requireTalent("balanced_affinity"), requireTalent("qi_reservoir"))
        );
    }

    private static final RunConfig PASSIVE_RUN_CONFIG = singleCombatRunConfig(List.of(0, 0, 0, 0));

    private RunSession runWithQiReservoir() throws IOException {
        Ability passive = projectAbility(qiReservoirPassiveId());
        return new RunSession(
            "rare-passive-slot-test",
            initializeWithQiReservoir(),
            new MetaProgressionState(UpgradeTree.empty()),
            new GameRandom(42L),
            PASSIVE_RUN_CONFIG,
            RewardPoolCatalog.builder().build(),
            Map.of(passive.id(), passive)
        );
    }

    private RunSession saveAndRestore(RunSession run) throws IOException {
        Ability passive = projectAbility(qiReservoirPassiveId());
        return RunSession.restore(
            run.toInProgressRunRecord(),
            new MetaProgressionState(UpgradeTree.empty()),
            PASSIVE_RUN_CONFIG,
            RewardPoolCatalog.builder().build(),
            Map.of(passive.id(), passive)
        );
    }

    private static List<String> equippedPassiveIds(RunSession run) {
        return run.abilityLoadout().passiveAbilities().stream().map(Ability::id).toList();
    }

    @Test
    void qiReservoirPassiveIsAProjectPassiveAbility() throws IOException {
        assertEquals(AbilityType.PASSIVE, projectAbility(qiReservoirPassiveId()).type());
    }

    @Test
    void qiReservoirGrantsBonusPassiveSlotAtRealmOne() throws IOException {
        assertEquals(new Realm(1, 2, qiReservoirBonusSlots()), initializeWithQiReservoir().realm());
    }

    @Test
    void qiReservoirGrantsItsStartingPassiveAbility() throws IOException {
        assertEquals(List.of(qiReservoirPassiveId()), initializeWithQiReservoir().passiveAbilityIds());
    }

    @Test
    void runEquipsQiReservoirPassiveInBonusSlot() throws IOException {
        RunSession run = runWithQiReservoir();
        assertEquals(qiReservoirBonusSlots(), run.realm().passiveSlots());
        assertEquals(List.of(qiReservoirPassiveId()), equippedPassiveIds(run));
    }

    @Test
    void savedRunRecordsBonusPassiveSlots() throws IOException {
        assertEquals(qiReservoirBonusSlots(), runWithQiReservoir().toInProgressRunRecord().extraState().get("bonusPassiveSlots"));
    }

    @Test
    void restoredRunKeepsBonusPassiveSlotAndEquippedPassive() throws IOException {
        RunSession restored = saveAndRestore(runWithQiReservoir());
        assertEquals(qiReservoirBonusSlots(), restored.realm().passiveSlots());
        assertEquals(List.of(qiReservoirPassiveId()), equippedPassiveIds(restored));
    }

    @Test
    void breakthroughsAddPassiveSlotsOnTopOfBonusCappedAtFour() throws IOException {
        RunSession restored = saveAndRestore(runWithQiReservoir());
        int bonus = qiReservoirBonusSlots();
        for (int nextRealm = 2; nextRealm <= 5; nextRealm++) {
            restored.breakthrough();
            if (restored.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
                restored.declineRewards();
            }
            assertEquals(nextRealm, restored.realm().level());
            // Realm N grants N-1 base passive slots; bonus slots stack on top, capped at 4 total.
            assertEquals(Math.min(4, nextRealm - 1 + bonus), restored.realm().passiveSlots());
        }
    }
}

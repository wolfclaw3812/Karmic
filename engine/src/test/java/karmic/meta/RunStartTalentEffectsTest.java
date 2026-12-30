package karmic.meta;

import karmic.combat.BuiltInCombatEffects;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.RunStartEffectInvocation;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.run.RewardPoolCatalog;
import karmic.run.RunPhase;
import karmic.run.RunSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.meta.PreRunTestSupport.defaultConfig;
import static karmic.meta.PreRunTestSupport.singleCombatRunConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class RunStartTalentEffectsTest {
    @TempDir
    Path tempDir;

    private static EffectRegistries builtInRegistries() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        return registries;
    }

    // --- Parameterized run-start effects ---

    private ContentLoadResult<Talent> loadParameterizedFixture() throws IOException {
        Path file = tempDir.resolve("talents.json");
        Files.writeString(file, """
            {
              "talents": [
                {
                  "id": "glass_flame",
                  "name": "Glass Flame",
                  "descriptionOverride": "Trade vitality and Water affinity for Fire and Speed.",
                  "effects": [
                    { "id": "add_max_hp", "amount": -10 },
                    { "id": "add_speed", "amount": 2.5 },
                    { "id": "add_spirit_root", "element": "fire", "amount": 15 },
                    { "id": "add_spirit_root", "element": "water", "amount": -8 }
                  ]
                },
                {
                  "id": "polar_roots",
                  "name": "Polar Roots",
                  "effects": [
                    { "id": "add_highest_spirit_root", "amount": 4 },
                    { "id": "add_lowest_spirit_root", "amount": -2 }
                  ]
                },
                { "id": "focused_mind", "name": "Focused Mind", "effects": [ { "id": "add_cultivation_points", "amount": 2 } ] },
                { "id": "bad_zero_hp", "name": "Zero HP", "effects": [ { "id": "add_max_hp", "amount": 0 } ] },
                { "id": "bad_negative_cultivation", "name": "Negative Cultivation",
                  "effects": [ { "id": "add_cultivation_points", "amount": -1 } ] },
                { "id": "bad_extra_param", "name": "Extra Param",
                  "effects": [ { "id": "add_speed", "amount": 1, "unexpected": true } ] }
              ]
            }
            """);
        return new ContentLoader(new WarningLog(tempDir.resolve("warnings.log"))).loadTalents(file, builtInRegistries().runStart());
    }

    /** Base max HP 55, speed 20; roots METAL 30, WOOD 20, WATER 10, FIRE 40, EARTH 25. */
    private InitializedRunState initializeParameterizedFixture() throws IOException {
        return PreRunInitializer.initialize(
            new PreRunConfig(0, 1024, 2, 5, 55, 20.0),
            new GameRandom(7L),
            new MetaProgressionState(UpgradeTree.empty()),
            builtInRegistries(),
            Map.of(Element.METAL, 30, Element.WOOD, 20, Element.WATER, 10, Element.FIRE, 40, Element.EARTH, 25),
            loadParameterizedFixture().validEntries()
        );
    }

    @Test
    void talentLoaderRejectsInvalidRunStartEffectParams() throws IOException {
        ContentLoadResult<Talent> loaded = loadParameterizedFixture();
        assertEquals(List.of("glass_flame", "polar_roots", "focused_mind"),
            loaded.validEntries().stream().map(Talent::id).toList());
        assertEquals(3, loaded.invalidEntries().size());
    }

    @Test
    void talentLoaderRetainsDescriptionOverride() throws IOException {
        assertEquals("Trade vitality and Water affinity for Fire and Speed.",
            loadParameterizedFixture().validEntries().get(0).descriptionOverride());
    }

    @Test
    void negativeMaxHpTradeoffReducesMaxAndCurrentHp() throws IOException {
        InitializedRunState state = initializeParameterizedFixture();
        assertEquals(45, state.maxHp());
        assertEquals(45, state.currentHp());
    }

    @Test
    void speedAndCultivationEffectsApplyTheirAmounts() throws IOException {
        InitializedRunState state = initializeParameterizedFixture();
        assertEquals(22.5, state.speed(), 1e-9);
        assertEquals(2, state.cultivationPoints());
    }

    @Test
    void highestAndLowestRootEffectsUseRootsAfterEarlierTalents() throws IOException {
        // glass_flame: FIRE 40->55 (highest), WATER 10->2 (lowest); polar_roots: FIRE +4 = 59, WATER -2 = 0.
        InitializedRunState state = initializeParameterizedFixture();
        assertEquals(59, state.spiritRoots().get(Element.FIRE));
        assertEquals(0, state.spiritRoots().get(Element.WATER));
    }

    // --- grant_ability_reward talents ---

    private static Talent grantTalent(String id, String abilityId) {
        return new Talent(id, id, List.of(RunStartEffectInvocation.of("grant_ability_reward", Map.of("abilityId", abilityId))), null);
    }

    private static Ability card(String id) {
        return new Ability(id, id, AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(EffectInvocation.of("defend")));
    }

    private static InitializedRunState initializeWithThreeGrantTalents() {
        return PreRunInitializer.initialize(
            defaultConfig(),
            new GameRandom(314L),
            new MetaProgressionState(UpgradeTree.empty()),
            builtInRegistries(),
            Map.of(),
            List.of(grantTalent("starter_a", "card_a"), grantTalent("starter_b", "card_b"), grantTalent("starter_c", "card_c"))
        );
    }

    private static RunSession runWithThreeGrantTalents() {
        return new RunSession(
            "talent-ability-rewards",
            initializeWithThreeGrantTalents(),
            new MetaProgressionState(UpgradeTree.empty()),
            new GameRandom(314L),
            singleCombatRunConfig(List.of(10, 25, 50, 100)),
            RewardPoolCatalog.builder().build(),
            Map.of("card_a", card("card_a"), "card_b", card("card_b"), "card_c", card("card_c"))
        );
    }

    @Test
    void grantAbilityRewardTalentsQueueStartingRewardsInTalentOrder() {
        assertEquals(List.of("card_a", "card_b", "card_c"), initializeWithThreeGrantTalents().startingRewardIds());
    }

    @Test
    void startingRewardsAreOfferedOneAtATimeBeforeTheFirstNode() {
        RunSession run = runWithThreeGrantTalents();
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, run.phase());
        assertFalse(run.pendingRewardCompletesNode());
        assertEquals("card_a", run.pendingRewardOffering().orElseThrow().choices().getFirst().id());
        run.claimReward("card_a");
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, run.phase());
        assertEquals("card_b", run.pendingRewardOffering().orElseThrow().choices().getFirst().id());
    }

    @Test
    void startingRewardBeyondActiveSlotsCanOverwriteSlotWithoutOverflow() {
        RunSession run = runWithThreeGrantTalents();
        run.claimReward("card_a");
        run.claimReward("card_b");
        // Realm 1 has 2 active slots; the 3rd reward is still offered so the player can overwrite or decline.
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, run.phase());
        assertEquals("card_c", run.pendingRewardOffering().orElseThrow().choices().getFirst().id());
        run.claimReward("card_c", 0);
        assertEquals(RunPhase.BETWEEN_NODES, run.phase());
        assertEquals(1, run.currentFloor());
        assertEquals(List.of("card_c", "card_b"),
            run.abilityLoadout().activeAbilities().stream().map(Ability::id).toList());
    }
}

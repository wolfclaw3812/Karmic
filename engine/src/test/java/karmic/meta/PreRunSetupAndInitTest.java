package karmic.meta;

import karmic.combat.BuiltInCombatEffects;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.data.VariablesConfig;
import karmic.data.VariablesLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.RunStartEffectInvocation;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.TalentRarity;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.map.FloorMapGenerator;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.run.RewardPoolCatalog;
import karmic.run.RunConfig;
import karmic.run.RunPhase;
import karmic.run.RunSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreRunSetupAndInitTest {
    private static PreRunConfig defaultConfig() {
        return new PreRunConfig(0, 100, 10, 15, 100, 50.0);
    }

    private static List<Talent> sampleTalents(int count) {
        List<Talent> talents = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            talents.add(new Talent("talent_" + i, "Talent " + i, List.of("eff_" + i)));
        }
        return talents;
    }

    @Test
    void spiritRootRollsWeightLowerHalfAtDoubleFrequencyAndClampBounds() {
        GameRandom random = new GameRandom(2026L);
        int lowCount = 0;
        int highCount = 0;
        int samples = 60_000;
        for (int i = 0; i < samples; i++) {
            int value = SpiritRootRoller.rollSingle(random, 0, 100);
            assertTrue(value >= 0 && value <= 100);
            if (value <= 50) {
                lowCount++;
            } else {
                highCount++;
            }
        }
        // 51 low values * weight 2 = 102; 50 high values * weight 1 = 50 -> per-value ratio should be ~2.0.
        double avgLowPerValue = lowCount / 51.0;
        double avgHighPerValue = highCount / 50.0;
        double ratio = avgLowPerValue / avgHighPerValue;
        assertTrue(ratio > 1.9 && ratio < 2.1, "Expected ~2.0x frequency ratio, got " + ratio);

        assertEquals(0, SpiritRootRoller.clampSpiritRoot(-5, 1024));
        assertEquals(1024, SpiritRootRoller.clampSpiritRoot(5000, 1024));
        assertEquals(100, SpiritRootRoller.clampSpiritRoot(150, 100));
    }

    @Test
    void spiritRootRerollCostsLocksAndNonInflatingBaseCost() {
        assertEquals(10, SpiritRootRoller.rerollCost(10, 0));
        assertEquals(15, SpiritRootRoller.rerollCost(10, 1));
        assertEquals(20, SpiritRootRoller.rerollCost(10, 2));
        assertEquals(25, SpiritRootRoller.rerollCost(10, 3));
        assertEquals(30, SpiritRootRoller.rerollCost(10, 4));
        // Floor rounding on odd base cost: floor(5 * 1.5) = 7.
        assertEquals(7, SpiritRootRoller.rerollCost(5, 1));

        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        meta.earnKarma(35);
        PreRunSetupSession session = new PreRunSetupSession(
            new GameRandom(77L),
            defaultConfig(),
            meta,
            sampleTalents(6)
        );

        Map<Element, Integer> initial = session.currentSpiritRoots();
        session.lockRoot(Element.METAL);
        session.lockRoot(Element.FIRE);
        assertEquals(20, session.currentRootRerollCost());
        assertTrue(session.canRerollRoots());

        Map<Element, Integer> afterFirst = session.rerollRoots();
        assertEquals(initial.get(Element.METAL), afterFirst.get(Element.METAL));
        assertEquals(initial.get(Element.FIRE), afterFirst.get(Element.FIRE));
        assertEquals(15, meta.karmaPoints());
        // Base cost does not inflate after rerolling.
        assertEquals(20, session.currentRootRerollCost());
        // Insufficient Karma blocks reroll.
        assertFalse(session.canRerollRoots());
        assertThrows(IllegalStateException.class, session::rerollRoots);

        // Locking all 5 roots disables reroll even with plenty of Karma.
        meta.earnKarma(100);
        session.setLockedRoots(Set.of(Element.values()));
        assertFalse(session.canRerollRoots());
        assertThrows(IllegalStateException.class, session::rerollRoots);
    }

    @Test
    void talentRerollsProduceDistinctOffersRespectLocksAndUseExponentialCost() {
        assertEquals(15, TalentRoller.rerollCost(15, 0));
        assertEquals(30, TalentRoller.rerollCost(15, 1));
        assertEquals(60, TalentRoller.rerollCost(15, 2));

        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        meta.earnKarma(100);
        PreRunSetupSession session = new PreRunSetupSession(
            new GameRandom(99L),
            defaultConfig(),
            meta,
            sampleTalents(5)
        );

        List<Talent> initial = session.currentTalents();
        assertEquals(3, initial.size());
        assertEquals(3, new HashSet<>(initial.stream().map(Talent::id).toList()).size());

        session.lockTalentSlot(0);
        session.lockTalentSlot(2);
        assertEquals(60, session.currentTalentRerollCost());

        List<Talent> afterReroll = session.rerollTalents();
        assertEquals(initial.get(0), afterReroll.get(0));
        assertEquals(initial.get(2), afterReroll.get(2));
        assertEquals(3, new HashSet<>(afterReroll.stream().map(Talent::id).toList()).size());
        assertEquals(40, meta.karmaPoints());
        // Base cost does not inflate.
        assertEquals(60, session.currentTalentRerollCost());
        assertFalse(session.canRerollTalents());
        assertThrows(IllegalStateException.class, session::rerollTalents);

        // Locking all 3 slots disables reroll.
        meta.earnKarma(200);
        session.setLockedTalentSlots(Set.of(0, 1, 2));
        assertFalse(session.canRerollTalents());
        assertThrows(IllegalStateException.class, session::rerollTalents);
    }

    @Test
    void preRunSetupIsReproducibleFromSeedAndChoices() {
        MetaProgressionState metaA = new MetaProgressionState(UpgradeTree.empty());
        MetaProgressionState metaB = new MetaProgressionState(UpgradeTree.empty());
        metaA.earnKarma(200);
        metaB.earnKarma(200);

        List<Talent> pool = sampleTalents(8);
        PreRunSetupSession sessionA = new PreRunSetupSession(new GameRandom(12345L), defaultConfig(), metaA, pool);
        PreRunSetupSession sessionB = new PreRunSetupSession(new GameRandom(12345L), defaultConfig(), metaB, pool);

        assertEquals(sessionA.currentSpiritRoots(), sessionB.currentSpiritRoots());
        assertEquals(sessionA.currentTalents(), sessionB.currentTalents());

        sessionA.lockRoot(Element.WATER);
        sessionB.lockRoot(Element.WATER);
        assertEquals(sessionA.rerollRoots(), sessionB.rerollRoots());

        sessionA.lockTalentSlot(1);
        sessionB.lockTalentSlot(1);
        assertEquals(sessionA.rerollTalents(), sessionB.rerollTalents());
    }

    @Test
    void preRunInitializationExecutesBaseStatsThenTalentsThenPermanentUpgrades() {
        UpgradeTree tree = new UpgradeTree(List.of(
            new PermanentUpgradeNode("up_base", "Base Upgrade", 10, List.of(), List.of("up_double_bonus")),
            new PermanentUpgradeNode("up_second", "Second Upgrade", 10, List.of("up_base"), List.of("up_add_speed"))
        ));
        MetaProgressionState meta = new MetaProgressionState(tree);
        meta.earnKarma(100);
        meta.purchaseUpgrade("up_base");
        meta.purchaseUpgrade("up_second");

        // Talent adds +20 max HP (100 -> 120); upgrade then adds +50% of current max HP (120 -> 180).
        // If upgrades ran before talents, result would be (100 -> 150 -> 170), proving strict order.
        ExecutableRunStartEffect t1 = new ExecutableRunStartEffect() {
            @Override
            public String id() {
                return "t_hp";
            }

            @Override
            public void apply(RunInitializationContext context) {
                assertEquals(new Realm(1, 2, 0), context.realm());
                context.addMaxHp(20);
            }
        };
        ExecutableRunStartEffect t2 = new ExecutableRunStartEffect() {
            @Override
            public String id() {
                return "t_root";
            }

            @Override
            public void apply(RunInitializationContext context) {
                context.addSpiritRoot(Element.METAL, 2000); // must clamp to maxSpiritRoot (100)
            }
        };
        ExecutableRunStartEffect t3 = new ExecutableRunStartEffect() {
            @Override
            public String id() {
                return "t_ability";
            }

            @Override
            public void apply(RunInitializationContext context) {
                context.addActiveAbility("starter_strike");
            }
        };

        ExecutableUpgradeEffect u1 = new ExecutableUpgradeEffect() {
            @Override
            public String id() {
                return "up_double_bonus";
            }

            @Override
            public void apply(RunInitializationContext context) {
                context.addMaxHp(context.maxHp() / 2);
            }
        };
        ExecutableUpgradeEffect u2 = new ExecutableUpgradeEffect() {
            @Override
            public String id() {
                return "up_add_speed";
            }

            @Override
            public void apply(RunInitializationContext context) {
                context.addSpeed(12.5);
            }
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(),
            List.of(),
            List.of(),
            List.of(t1, t2, t3),
            List.of(u1, u2)
        ));

        List<Talent> talents = List.of(
            new Talent("talent_1", "HP Talent", List.of("t_hp")),
            new Talent("talent_2", "Root Talent", List.of("t_root")),
            new Talent("talent_3", "Ability Talent", List.of("t_ability"))
        );

        PreRunSetupSession session = new PreRunSetupSession(
            new GameRandom(42L),
            defaultConfig(),
            meta,
            talents
        );
        InitializedRunState state = session.startRun(registries);

        assertTrue(meta.isInRun());
        assertEquals(new Realm(1, 2, 0), state.realm());
        assertEquals(180, state.maxHp());
        assertEquals(180, state.currentHp());
        assertEquals(62.5, state.speed());
        assertEquals(100, state.spiritRoots().get(Element.METAL));
        assertEquals(List.of("starter_strike"), state.activeAbilityIds());
        assertTrue(state.passiveAbilityIds().isEmpty());

        // Verify strict execution order: base -> 3 talents -> topological upgrades.
        List<String> order = state.initializationOrder();
        assertEquals("BASE_STATS_AND_REALM_1", order.get(0));
        assertTrue(order.get(1).startsWith("TALENT:"));
        assertTrue(order.get(2).startsWith("TALENT:"));
        assertTrue(order.get(3).startsWith("TALENT:"));
        assertEquals("UPGRADE:up_base:up_double_bonus", order.get(4));
        assertEquals("UPGRADE:up_second:up_add_speed", order.get(5));
    }

    @Test
    void reduceRootRerollBaseCostLowersPreRunRerollCostAndClampsAtZero() {
        PermanentUpgradeNode harmony = new PermanentUpgradeNode(
            "five_elements_harmony",
            "Five Elements Harmony",
            "Decrease the base cost of Spirit Root rerolling by 1.",
            30,
            List.of(),
            List.of(new UpgradeEffectInvocation(
                PreRunUpgradeEffects.REDUCE_ROOT_REROLL_BASE_COST,
                Map.of("amount", 1)
            ))
        );
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of(harmony)));
        meta.earnKarma(40);
        meta.purchaseUpgrade("five_elements_harmony");

        // Base cost 2 reduced by 1 -> effective base 1.
        PreRunConfig config = new PreRunConfig(0, 1024, 2, 5, 50, 20.0);
        List<Talent> talents = List.of(
            new Talent("t0", "Talent 0", List.of("t0")),
            new Talent("t1", "Talent 1", List.of("t1")),
            new Talent("t2", "Talent 2", List.of("t2"))
        );
        PreRunSetupSession session = new PreRunSetupSession(
            new GameRandom(99L), config, meta, talents
        );
        assertEquals(1, session.currentRootRerollCost());
        session.lockRoot(Element.METAL);
        session.lockRoot(Element.WOOD);
        // 2 locked -> floor(1 * 2.0) = 2.
        assertEquals(2, session.currentRootRerollCost());
        int karmaBefore = meta.karmaPoints();
        session.rerollRoots();
        assertEquals(karmaBefore - 2, meta.karmaPoints());

        // Base cost 0 stays clamped at 0.
        assertEquals(0, PreRunUpgradeEffects.effectiveBaseRootRerollCost(0, meta));

        // startRun still validates and executes cleanly with the upgrade owned.
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(),
            List.of(),
            List.of(),
            List.of(() -> "t0", () -> "t1", () -> "t2"),
            PreRunUpgradeEffects.all()
        ));
        InitializedRunState state = session.startRun(registries);
        assertTrue(meta.isInRun());
        assertEquals(1, state.activeUpgrades().size());
    }

    @Test
    void reduceTalentRerollBaseCostLowersPreRunRerollCostAndClampsAtZero() {
        PermanentUpgradeNode destinedTalent = new PermanentUpgradeNode(
            "destined_talent",
            "Destined Talent",
            "Decrease the base cost of Talent rerolling by 1.",
            30,
            List.of(),
            List.of(new UpgradeEffectInvocation(
                PreRunUpgradeEffects.REDUCE_TALENT_REROLL_BASE_COST,
                Map.of("amount", 1)
            ))
        );
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of(destinedTalent)));
        meta.earnKarma(50);
        meta.purchaseUpgrade("destined_talent");

        // Base talent reroll cost 5 reduced by 1 -> effective base 4.
        PreRunConfig config = new PreRunConfig(0, 1024, 2, 5, 50, 20.0);
        List<Talent> talents = List.of(
            new Talent("t0", "Talent 0", List.of("t0")),
            new Talent("t1", "Talent 1", List.of("t1")),
            new Talent("t2", "Talent 2", List.of("t2")),
            new Talent("t3", "Talent 3", List.of("t3"))
        );
        PreRunSetupSession session = new PreRunSetupSession(
            new GameRandom(101L), config, meta, talents
        );
        assertEquals(4, session.currentTalentRerollCost());
        session.lockTalentSlot(0);
        // 1 locked -> 4 * 2^1 = 8.
        assertEquals(8, session.currentTalentRerollCost());
        int karmaBefore = meta.karmaPoints();
        session.rerollTalents();
        assertEquals(karmaBefore - 8, meta.karmaPoints());

        // Base cost 0 stays clamped at 0.
        assertEquals(0, PreRunUpgradeEffects.effectiveBaseTalentRerollCost(0, meta));

        // startRun still validates and executes cleanly with the upgrade owned.
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(),
            List.of(),
            List.of(),
            List.of(() -> "t0", () -> "t1", () -> "t2", () -> "t3"),
            PreRunUpgradeEffects.all()
        ));
        InitializedRunState state = session.startRun(registries);
        assertTrue(meta.isInRun());
        assertEquals(1, state.activeUpgrades().size());
    }

    @Test
    void starterTalentsCatalogLoadsAndAppliesConfirmedParameterizedEffects(@TempDir Path tempDir) throws Exception {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        Path talentsPath = Files.exists(Path.of("data", "talents.json"))
            ? Path.of("data", "talents.json")
            : Path.of("..", "data", "talents.json");
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        ContentLoadResult<Talent> loaded = new ContentLoader(warningLog)
            .loadTalents(talentsPath, registries.runStart());

        assertTrue(loaded.invalidEntries().isEmpty(), "Expected no invalid Talents: " + loaded.invalidEntries());
        assertTrue(loaded.validEntries().size() >= 4, "Expected at least 4 valid Talents");

        Map<String, Talent> byId = new java.util.LinkedHashMap<>();
        loaded.validEntries().forEach(t -> byId.put(t.id(), t));
        Talent sturdy = byId.get("sturdy_constitution");
        Talent balanced = byId.get("balanced_affinity");
        Talent severed = byId.get("severed_roots");
        assertTrue(sturdy != null && balanced != null && severed != null);
        assertEquals(TalentRarity.UNCOMMON, severed.rarity());

        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        PreRunConfig config = new PreRunConfig(0, 1024, 2, 5, 55, 20.0);
        PreRunSetupSession session = new PreRunSetupSession(
            new GameRandom(2026L),
            config,
            meta,
            loaded.validEntries()
        );
        InitializedRunState rolledState = session.startRun(registries);
        assertEquals(3, rolledState.activeTalents().size());

        // Verify severed_roots decreases all Spirit Roots by 1 (clamped at 0) alongside starter talents.
        Map<Element, Integer> baseRoots = Map.of(
            Element.METAL, 10,
            Element.WOOD, 10,
            Element.WATER, 0,
            Element.FIRE, 10,
            Element.EARTH, 10
        );
        InitializedRunState state = PreRunInitializer.initialize(
            config,
            new GameRandom(2026L),
            new MetaProgressionState(UpgradeTree.empty()),
            registries,
            baseRoots,
            List.of(sturdy, byId.get("early_insight"), severed)
        );
        assertEquals(60, state.maxHp());
        assertEquals(60, state.currentHp());
        assertEquals(9, state.spiritRoots().get(Element.METAL));
        assertEquals(0, state.spiritRoots().get(Element.WATER));
    }

    @Test
    void parameterizedRunStartEffectsSupportTradeoffsAndValidateParamsAtStartup(@TempDir Path tempDir) throws Exception {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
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
                {
                  "id": "focused_mind",
                  "name": "Focused Mind",
                  "effects": [
                    { "id": "add_cultivation_points", "amount": 2 }
                  ]
                },
                {
                  "id": "bad_zero_hp",
                  "name": "Zero HP",
                  "effects": [
                    { "id": "add_max_hp", "amount": 0 }
                  ]
                },
                {
                  "id": "bad_negative_cultivation",
                  "name": "Negative Cultivation",
                  "effects": [
                    { "id": "add_cultivation_points", "amount": -1 }
                  ]
                },
                {
                  "id": "bad_extra_param",
                  "name": "Extra Param",
                  "effects": [
                    { "id": "add_speed", "amount": 1, "unexpected": true }
                  ]
                }
              ]
            }
            """);

        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        ContentLoadResult<Talent> loaded = new ContentLoader(warningLog)
            .loadTalents(file, registries.runStart());

        assertEquals(3, loaded.validEntries().size());
        assertEquals(3, loaded.invalidEntries().size());
        assertEquals(
            "Trade vitality and Water affinity for Fire and Speed.",
            loaded.validEntries().get(0).descriptionOverride()
        );

        Map<Element, Integer> baseRoots = Map.of(
            Element.METAL, 30,
            Element.WOOD, 20,
            Element.WATER, 10,
            Element.FIRE, 40,
            Element.EARTH, 25
        );
        InitializedRunState state = PreRunInitializer.initialize(
            new PreRunConfig(0, 1024, 2, 5, 55, 20.0),
            new GameRandom(7L),
            new MetaProgressionState(UpgradeTree.empty()),
            registries,
            baseRoots,
            loaded.validEntries()
        );

        assertEquals(45, state.maxHp());
        assertEquals(45, state.currentHp());
        assertEquals(22.5, state.speed(), 1e-9);
        assertEquals(2, state.cultivationPoints());
        // glass_flame runs first: FIRE 40->55 (highest), WATER 10->2 (lowest);
        // polar_roots then adds +4 to FIRE (59) and -2 to WATER (0).
        assertEquals(59, state.spiritRoots().get(Element.FIRE));
        assertEquals(0, state.spiritRoots().get(Element.WATER));
    }

    @Test
    void grantAbilityRewardTalentsQueueStandaloneRewardsAtRunStartWithoutSlotOverflow() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());

        List<Talent> abilityTalents = List.of(
            new Talent(
                "starter_a",
                "Starter A",
                List.of(RunStartEffectInvocation.of("grant_ability_reward", Map.of("abilityId", "card_a"))),
                null
            ),
            new Talent(
                "starter_b",
                "Starter B",
                List.of(RunStartEffectInvocation.of("grant_ability_reward", Map.of("abilityId", "card_b"))),
                null
            ),
            new Talent(
                "starter_c",
                "Starter C",
                List.of(RunStartEffectInvocation.of("grant_ability_reward", Map.of("abilityId", "card_c"))),
                null
            )
        );

        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        InitializedRunState state = PreRunInitializer.initialize(
            defaultConfig(),
            new GameRandom(314L),
            meta,
            registries,
            Map.of(),
            abilityTalents
        );
        assertEquals(List.of("card_a", "card_b", "card_c"), state.startingRewardIds());

        Map<String, Ability> abilityCatalog = Map.of(
            "card_a", new Ability("card_a", "Card A", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(EffectInvocation.of("defend"))),
            "card_b", new Ability("card_b", "Card B", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(EffectInvocation.of("defend"))),
            "card_c", new Ability("card_c", "Card C", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(EffectInvocation.of("defend")))
        );
        RunConfig runConfig = new RunConfig(
            7,
            new FloorMapGenerator.MapConfig(2, 2, 1, 1, 1, 1),
            Map.of(
                NodeCategory.COMBAT, 1,
                NodeCategory.BOUNTY, 0,
                NodeCategory.ENCOUNTER, 0,
                NodeCategory.RECOVERY, 0
            ),
            1,
            1,
            10,
            2,
            List.of(10, 25, 50, 100)
        );

        RunSession run = new RunSession(
            "talent-ability-rewards",
            state,
            meta,
            new GameRandom(314L),
            runConfig,
            RewardPoolCatalog.builder().build(),
            abilityCatalog
        );

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, run.phase());
        assertFalse(run.pendingRewardCompletesNode());
        assertEquals("card_a", run.pendingRewardOffering().orElseThrow().choices().getFirst().id());
        run.claimReward("card_a");

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, run.phase());
        assertEquals("card_b", run.pendingRewardOffering().orElseThrow().choices().getFirst().id());
        run.claimReward("card_b");

        // Realm 1's 2 active slots are now full; 3rd Talent ability is still offered cleanly
        // so the player can overwrite a slot or decline without crashing.
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, run.phase());
        assertEquals("card_c", run.pendingRewardOffering().orElseThrow().choices().getFirst().id());
        run.claimReward("card_c", 0);

        assertEquals(RunPhase.BETWEEN_NODES, run.phase());
        assertEquals(1, run.currentFloor());
        assertEquals(
            List.of("card_c", "card_b"),
            run.abilityLoadout().activeAbilities().stream().map(Ability::id).toList()
        );
    }

    @Test
    void talentRollingUsesRarityWeightsFromVariablesJsonAndRespectsZeroWeightTiers(@TempDir Path tempDir)
        throws Exception {
        Path variablesPath = Files.exists(Path.of("data", "variables.json"))
            ? Path.of("data", "variables.json")
            : Path.of("..", "data", "variables.json");
        VariablesConfig variables = new VariablesLoader(new WarningLog(tempDir.resolve("warnings.log")))
            .load(variablesPath);
        PreRunConfig config = PreRunConfig.fromVariables(variables);

        int commonWeight = config.talentRarityWeights().get(TalentRarity.COMMON);
        int legendaryWeight = config.talentRarityWeights().get(TalentRarity.LEGENDARY);
        assertTrue(commonWeight > 0);
        assertTrue(config.talentRarityWeights().get(TalentRarity.UNCOMMON) >= 0);
        assertTrue(config.talentRarityWeights().get(TalentRarity.RARE) >= 0);
        assertTrue(legendaryWeight > 0);

        List<Talent> pool = List.of(
            new Talent("c1", "Common 1", TalentRarity.COMMON, List.of(RunStartEffectInvocation.of("e")), null),
            new Talent("c2", "Common 2", TalentRarity.COMMON, List.of(RunStartEffectInvocation.of("e")), null),
            new Talent("c3", "Common 3", TalentRarity.COMMON, List.of(RunStartEffectInvocation.of("e")), null),
            new Talent("l1", "Legendary 1", TalentRarity.LEGENDARY, List.of(RunStartEffectInvocation.of("e")), null)
        );

        GameRandom random = new GameRandom(2026L);
        int commonFirst = 0;
        int legendaryFirst = 0;
        int trials = 10_000;
        for (int i = 0; i < trials; i++) {
            List<Talent> rolled = TalentRoller.rollInitial(random, pool, config.talentRarityWeights());
            assertEquals(3, new HashSet<>(rolled.stream().map(Talent::id).toList()).size());
            if (rolled.getFirst().rarity() == TalentRarity.COMMON) {
                commonFirst++;
            } else if (rolled.getFirst().rarity() == TalentRarity.LEGENDARY) {
                legendaryFirst++;
            }
        }
        double expectedLegendaryRate = legendaryWeight / (double) (commonWeight + legendaryWeight);
        double legendaryRate = legendaryFirst / (double) trials;
        assertTrue(commonFirst > legendaryFirst * 10, "Expected COMMON far more frequent than LEGENDARY");
        assertTrue(Math.abs(legendaryRate - expectedLegendaryRate) < 0.015,
            "Expected first-slot LEGENDARY rate near " + expectedLegendaryRate + ", got " + legendaryRate);

        // A rarity with weight 0 is never selected while enough positive-weight talents exist.
        Map<TalentRarity, Integer> noLegendaryWeights = Map.of(
            TalentRarity.COMMON, 10,
            TalentRarity.UNCOMMON, 0,
            TalentRarity.RARE, 0,
            TalentRarity.LEGENDARY, 0
        );
        for (int i = 0; i < 100; i++) {
            List<Talent> rolled = TalentRoller.rollInitial(random, pool, noLegendaryWeights);
            assertTrue(rolled.stream().allMatch(t -> t.rarity() == TalentRarity.COMMON));
        }
    }

    @Test
    void talentLoaderParsesRaritiesDefaultsMissingToCommonAndRejectsUnknownRarity(@TempDir Path tempDir)
        throws Exception {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        Path file = tempDir.resolve("talents.json");
        Files.writeString(file, """
            {
              "talents": [
                {
                  "id": "t_default",
                  "name": "Default Common",
                  "effects": [{ "id": "add_max_hp", "amount": 5 }]
                },
                {
                  "id": "t_legendary",
                  "name": "Legendary",
                  "rarity": "legendary",
                  "effects": [{ "id": "add_cultivation_points", "amount": 2 }]
                },
                {
                  "id": "t_invalid_rarity",
                  "name": "Invalid Rarity",
                  "rarity": "mythic",
                  "effects": [{ "id": "add_max_hp", "amount": 5 }]
                }
              ]
            }
            """);

        ContentLoadResult<Talent> loaded = new ContentLoader(new WarningLog(tempDir.resolve("warnings.log")))
            .loadTalents(file, registries.runStart());

        assertEquals(2, loaded.validEntries().size());
        assertEquals(1, loaded.invalidEntries().size());
        assertEquals(TalentRarity.COMMON, loaded.validEntries().get(0).rarity());
        assertEquals(TalentRarity.LEGENDARY, loaded.validEntries().get(1).rarity());
        assertTrue(loaded.invalidEntries().get(0).diagnostic().contains("rarity"));
    }

    @Test
    void rarePassiveSlotTalentEquipsPassiveAtRealm1CapsAt4OnBreakthroughAndSurvivesSaveRestore(@TempDir Path tempDir)
        throws Exception {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        Path talentsPath = Files.exists(Path.of("data", "talents.json"))
            ? Path.of("data", "talents.json")
            : Path.of("..", "data", "talents.json");
        ContentLoadResult<Talent> loaded = new ContentLoader(new WarningLog(tempDir.resolve("warnings.log")))
            .loadTalents(talentsPath, registries.runStart());
        assertTrue(loaded.invalidEntries().isEmpty(), "Expected no invalid Talents: " + loaded.invalidEntries());

        Map<String, Talent> byId = new java.util.LinkedHashMap<>();
        loaded.validEntries().forEach(t -> byId.put(t.id(), t));
        Talent qiReservoir = byId.get("qi_reservoir");
        assertTrue(qiReservoir != null, "Expected qi_reservoir talent in data/talents.json");
        assertEquals(TalentRarity.RARE, qiReservoir.rarity());

        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        InitializedRunState initialState = PreRunInitializer.initialize(
            defaultConfig(),
            new GameRandom(42L),
            meta,
            registries,
            Map.of(),
            List.of(byId.get("sturdy_constitution"), byId.get("balanced_affinity"), qiReservoir)
        );

        assertEquals(new Realm(1, 2, 1), initialState.realm());
        assertEquals(List.of("passive_1_generate_qi_start"), initialState.passiveAbilityIds());

        Ability passive = new Ability(
            "passive_1_generate_qi_start",
            "Qi Storage",
            AbilityType.PASSIVE,
            List.of(),
            Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.of("draw_qi", Map.of("amount", 3)))
        );
        RunConfig runConfig = new RunConfig(
            7,
            new FloorMapGenerator.MapConfig(2, 2, 1, 1, 1, 1),
            Map.of(
                NodeCategory.COMBAT, 1,
                NodeCategory.BOUNTY, 0,
                NodeCategory.ENCOUNTER, 0,
                NodeCategory.RECOVERY, 0
            ),
            1,
            1,
            10,
            2,
            List.of(0, 0, 0, 0)
        );
        RunSession run = new RunSession(
            "rare-passive-slot-test",
            initialState,
            meta,
            new GameRandom(42L),
            runConfig,
            RewardPoolCatalog.builder().build(),
            Map.of(passive.id(), passive)
        );

        assertEquals(1, run.realm().passiveSlots());
        assertEquals(List.of("passive_1_generate_qi_start"),
            run.abilityLoadout().passiveAbilities().stream().map(Ability::id).toList());

        // Save/restore at Realm 1 preserves the expanded passive slot capacity and equipped passive.
        InProgressRunRecord saved = run.toInProgressRunRecord();
        assertEquals(1, saved.extraState().get("bonusPassiveSlots"));
        RunSession restored = RunSession.restore(
            saved,
            new MetaProgressionState(UpgradeTree.empty()),
            runConfig,
            RewardPoolCatalog.builder().build(),
            Map.of(passive.id(), passive)
        );
        assertEquals(1, restored.realm().passiveSlots());
        assertEquals(List.of("passive_1_generate_qi_start"),
            restored.abilityLoadout().passiveAbilities().stream().map(Ability::id).toList());

        // Breakthroughs progress passive slots as [1, 2, 3, 4, 4] (capped at 4).
        int[] expectedPassiveByRealm = { 1, 2, 3, 4, 4 };
        for (int nextRealm = 2; nextRealm <= 5; nextRealm++) {
            restored.breakthrough();
            if (restored.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
                restored.declineRewards();
            }
            assertEquals(nextRealm, restored.realm().level());
            assertEquals(expectedPassiveByRealm[nextRealm - 1], restored.realm().passiveSlots());
        }
    }
}

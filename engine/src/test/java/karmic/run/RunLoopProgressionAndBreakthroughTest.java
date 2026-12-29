package karmic.run;

import karmic.data.DataLoadException;
import karmic.data.VariablesConfig;
import karmic.data.VariablesLoader;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.map.FloorMapGenerator;
import karmic.meta.CompletedRunRecord;
import karmic.meta.InProgressRunRecord;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunOutcome;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class RunLoopProgressionAndBreakthroughTest {

    private static final Map<Element, Double> ZERO_MODS = Map.of(
        Element.METAL, 0.0,
        Element.WOOD, 0.0,
        Element.WATER, 0.0,
        Element.FIRE, 0.0,
        Element.EARTH, 0.0
    );

    @Test
    void combatNodeEnforcesCurrencyOrderActionGatingAndRewardClaim() {
        Map<NodeCategory, Integer> onlyCombat = Map.of(
            NodeCategory.COMBAT, 100,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 0,
            NodeCategory.RECOVERY, 0
        );
        RunConfig config = new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            onlyCombat,
            100, // enough for Realm 2 breakthrough immediately after node currency is awarded
            15,
            200,
            30,
            List.of(100, 300, 600, 1000)
        );

        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of()));
        RunSession session = createSession(42L, config, meta, 100, 1);

        assertTrue(meta.isInRun());
        assertEquals(RunPhase.BETWEEN_NODES, session.phase());
        assertTrue(session.canManage());

        String nextNode = session.availableNextNodeIds().get(0);
        session.enterNode(nextNode);

        // Blocked while resolving combat.
        assertEquals(RunPhase.RESOLVING_NODE, session.phase());
        assertFalse(session.canManage());
        assertThrows(IllegalStateException.class, session::breakthrough);
        // Reordering abilities remains allowed mid-node.
        session.reorderAbility(AbilityType.ACTIVE, 0, 1);
        assertEquals(List.of("a2", "a1"), session.abilityLoadout().activeAbilities().stream().map(Ability::id).toList());

        // Resolve combat victory: currencies awarded BEFORE reward claim, management still blocked!
        session.resolveCombat(CombatResolution.victory(1));
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, session.phase());
        assertEquals(100, session.cultivationPoints());
        assertEquals(15, meta.karmaPoints());
        assertEquals(15, meta.destinyPoints(), "Destiny Points must be granted 1:1 with Karma Points");
        assertTrue(session.pendingRewardOffering().isPresent());
        assertEquals(RewardQuality.MEDIUM, session.pendingRewardOffering().orElseThrow().quality());
        assertEquals(3, session.pendingRewardOffering().orElseThrow().choices().size());

        // Still blocked while awaiting reward claim!
        assertFalse(session.canManage());
        assertThrows(IllegalStateException.class, session::breakthrough);
        assertThrows(IllegalStateException.class, () -> session.enterNode(session.currentFloorMap().outgoingNodeIds(nextNode).get(0)));

        // Claiming a reward (overwriting slot 0 since Realm 1 has 2/2 active slots full) unlocks management and discards other offers.
        Reward chosen = session.pendingRewardOffering().orElseThrow().choices().get(0);
        session.claimReward(chosen.id(), 0);

        assertEquals(RunPhase.BETWEEN_NODES, session.phase());
        assertTrue(session.canManage());
        assertEquals(2, session.discardedRewardIds().size(), "Unaccepted offers must be permanently discarded");
        assertTrue(session.abilityLoadout().owns(chosen.id()));

        // Acceptance criterion: Realm 1 with 100 max HP, 1 current HP -> Realm 2, 200 max HP, 101 current HP, 4/1 slots, Cultivation unspent.
        List<String> effectLog = new ArrayList<>();
        session.addBreakthroughEffect((s, prev, next) -> {
            assertEquals(1, prev);
            assertEquals(2, next);
            assertEquals(2, s.realm().level(), "Breakthrough effect must run AFTER Realm update");
            assertEquals(200, s.maxHp(), "Breakthrough effect must run AFTER maxHP update");
            assertEquals(101, s.currentHp(), "Breakthrough effect must run AFTER currentHP heal");
            assertEquals(4, s.abilityLoadout().activeCapacity(), "Breakthrough effect must run AFTER slot update");
            assertEquals(1, s.abilityLoadout().passiveCapacity());
            effectLog.add("bt-" + prev + "-to-" + next);
        });

        session.breakthrough();

        assertEquals(2, session.realm().level());
        assertEquals(200, session.maxHp());
        assertEquals(101, session.currentHp());
        assertEquals(4, session.abilityLoadout().activeCapacity());
        assertEquals(1, session.abilityLoadout().passiveCapacity());
        assertEquals(100, session.cultivationPoints(), "Cumulative Cultivation Points must never reset on Breakthrough");
        assertEquals(List.of("bt-1-to-2"), effectLog);
    }

    @Test
    void sequentialBreakthroughsAdvanceMultipleRealmsAndUnlockHigherRewardPools() {
        Map<NodeCategory, Integer> onlyBounty = Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 100,
            NodeCategory.ENCOUNTER, 0,
            NodeCategory.RECOVERY, 0
        );
        RunConfig config = new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            onlyBounty,
            10,
            5,
            100,
            20,
            List.of(100, 200, 300, 400)
        );
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of()));
        RunSession session = createSession(99L, config, meta, 50, 10);

        session.addCultivationPoints(450);
        int count = 0;
        while (session.canBreakthrough()) {
            session.breakthrough();
            count++;
            if (session.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
                assertEquals(RewardQuality.EXCEPTIONAL, session.pendingRewardOffering().orElseThrow().quality());
                session.declineRewards();
            }
        }

        assertEquals(4, count);
        assertEquals(5, session.realm().level());
        assertEquals(800, session.maxHp()); // 50 -> 100 -> 200 -> 400 -> 800
        assertEquals(8, session.abilityLoadout().activeCapacity());
        assertEquals(4, session.abilityLoadout().passiveCapacity());
        assertEquals(450, session.cultivationPoints());

        // Subsequent Bounty node pulls from Realm 5 LOW pool.
        session.enterNode(session.availableNextNodeIds().get(0));
        RewardSelector.RewardOffering offering = session.pendingRewardOffering().orElseThrow();
        assertEquals(5, offering.realm());
        assertEquals(RewardQuality.LOW, offering.quality());
        assertTrue(offering.choices().stream().allMatch(r -> r.id().startsWith("r5_low_")));
    }

    @Test
    void standaloneBreakthroughRewardsDecoupleClaimFromNodeCompletionAndGateNextBreakthrough() {
        Map<NodeCategory, Integer> onlyRecovery = Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 0,
            NodeCategory.RECOVERY, 100
        );
        RunConfig config = new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            onlyRecovery,
            10,
            5,
            100,
            20,
            List.of(100, 200, 300, 400)
        );
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of()));

        Map<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element e : Element.values()) {
            roots.put(e, 10);
        }
        Map<String, Ability> abilities = Map.of(
            "a1", active("a1"),
            "a2", active("a2"),
            "ex2_1", active("ex2_1"),
            "ex2_2", active("ex2_2"),
            "ex3_1", active("ex3_1"),
            "ex3_2", active("ex3_2")
        );
        RewardPoolCatalog catalog = RewardPoolCatalog.builder()
            .putPool(2, RewardQuality.EXCEPTIONAL, List.of(
                new Reward("ex2_1", 10.0, ZERO_MODS),
                new Reward("ex2_2", 10.0, ZERO_MODS)
            ))
            .putPool(3, RewardQuality.EXCEPTIONAL, List.of(
                new Reward("ex3_1", 10.0, ZERO_MODS),
                new Reward("ex3_2", 10.0, ZERO_MODS)
            ))
            .build();
        InitializedRunState initialState = new InitializedRunState(
            123L,
            new Realm(1, 2, 0),
            50,
            50,
            10.0,
            roots,
            0,
            List.of(),
            List.of(),
            Set.of(),
            List.of("a1", "a2"),
            List.of(),
            List.of()
        );
        RunSession session = new RunSession(
            "run-breakthrough-reward",
            initialState,
            meta,
            new GameRandom(123L),
            config,
            catalog,
            abilities
        );
        int floorBefore = session.currentFloor();
        int columnBefore = session.currentColumn();
        String nodeBefore = session.currentNodeId();

        // Enough cultivation for two breakthroughs (Realm 1 -> 2 -> 3), performed one at a time.
        session.addCultivationPoints(250);
        session.breakthrough();

        assertEquals(2, session.realm().level());
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, session.phase());
        RewardSelector.RewardOffering r2Offering = session.pendingRewardOffering().orElseThrow();
        assertEquals(2, r2Offering.realm());
        assertEquals(RewardQuality.EXCEPTIONAL, r2Offering.quality());
        assertFalse(session.canBreakthrough());
        assertThrows(IllegalStateException.class, session::breakthrough);

        // Claiming the standalone reward returns to BETWEEN_NODES without advancing map position.
        Reward chosen = r2Offering.choices().get(0);
        session.claimReward(chosen.id());
        assertEquals(RunPhase.BETWEEN_NODES, session.phase());
        assertTrue(session.pendingRewardOffering().isEmpty());
        assertTrue(session.abilityLoadout().ownedAbilityIds().contains(chosen.id()));
        assertEquals(floorBefore, session.currentFloor());
        assertEquals(columnBefore, session.currentColumn());
        assertEquals(nodeBefore, session.currentNodeId());

        // Player can now manually trigger the second breakthrough.
        assertTrue(session.canBreakthrough());
        session.breakthrough();
        assertEquals(3, session.realm().level());
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, session.phase());
        RewardSelector.RewardOffering r3Offering = session.pendingRewardOffering().orElseThrow();
        assertEquals(3, r3Offering.realm());
        assertEquals(RewardQuality.EXCEPTIONAL, r3Offering.quality());

        // Declining the standalone reward also returns to BETWEEN_NODES without advancing map position.
        session.declineRewards();
        assertEquals(RunPhase.BETWEEN_NODES, session.phase());
        assertTrue(session.pendingRewardOffering().isEmpty());
        assertEquals(floorBefore, session.currentFloor());
        assertEquals(columnBefore, session.currentColumn());
        assertEquals(nodeBefore, session.currentNodeId());

        // Empty standalone pool leaves the session cleanly in BETWEEN_NODES.
        session.offerStandaloneRewards(RewardQuality.HIGH);
        assertEquals(RunPhase.BETWEEN_NODES, session.phase());
        assertTrue(session.pendingRewardOffering().isEmpty());
    }

    @Test
    void difficultyModifiersMultiplyRunEndKarmaAndDestinyPointsMultiplicatively() {
        List<karmic.meta.DifficultyModifierNode> mods = List.of(
            new karmic.meta.DifficultyModifierNode(
                "difficulty_1", "Tribulation I", "", 0,
                List.of(new karmic.meta.UpgradeEffectInvocation(
                    karmic.meta.PreRunUpgradeEffects.KARMA_REWARD_PERCENT, Map.of("percent", 0.20)
                ))
            ),
            new karmic.meta.DifficultyModifierNode(
                "difficulty_2", "Tribulation II", "", 0,
                List.of(new karmic.meta.UpgradeEffectInvocation(
                    karmic.meta.PreRunUpgradeEffects.KARMA_REWARD_PERCENT, Map.of("percent", 0.20)
                ))
            ),
            new karmic.meta.DifficultyModifierNode(
                "difficulty_3", "Tribulation III", "", 0,
                List.of(new karmic.meta.UpgradeEffectInvocation(
                    karmic.meta.PreRunUpgradeEffects.KARMA_REWARD_PERCENT, Map.of("percent", 0.20)
                ))
            )
        );

        // Base Karma on instant defeat at node 1: 0 node karma + 10 defeat karma + 0 cultivation conversion = 10.
        assertDifficultyKarmaScaling(mods, Set.of(), 10, 0, 10);
        assertDifficultyKarmaScaling(mods, Set.of("difficulty_1"), 10, 2, 12);
        assertDifficultyKarmaScaling(mods, Set.of("difficulty_1", "difficulty_2"), 10, 4, 14);
        assertDifficultyKarmaScaling(mods, Set.of("difficulty_1", "difficulty_2", "difficulty_3"), 10, 7, 17);
        // Exact boundary: floor(5 * 1.2) = 6 (+1 bonus, no floating-point subtraction drift).
        assertDifficultyKarmaScaling(mods, Set.of("difficulty_1"), 5, 1, 6);
    }

    private static void assertDifficultyKarmaScaling(
        List<karmic.meta.DifficultyModifierNode> mods,
        Set<String> activeModIds,
        int baseDefeatKarma,
        int expectedBonus,
        int expectedTotal
    ) {
        Map<NodeCategory, Integer> onlyEncounter = Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 100,
            NodeCategory.RECOVERY, 0
        );
        RunConfig config = new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            onlyEncounter,
            0,
            0,
            0,
            baseDefeatKarma,
            List.of(100, 200, 300, 400)
        );
        UpgradeTree tree = new UpgradeTree(List.of(), mods);
        MetaProgressionState meta = new MetaProgressionState(tree);
        for (String id : activeModIds) {
            meta.activateDifficultyModifier(id);
        }

        Map<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element e : Element.values()) {
            roots.put(e, 10);
        }
        InitializedRunState initialState = new InitializedRunState(
            77L,
            new Realm(1, 2, 0),
            50,
            50,
            10.0,
            roots,
            0,
            List.of(),
            List.of(),
            activeModIds,
            List.of("a1", "a2"),
            List.of(),
            List.of()
        );
        RunSession session = new RunSession(
            "run-diff-karma-" + activeModIds.size() + "-" + baseDefeatKarma,
            initialState,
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

    @Test
    void recoveryAndEncounterNodesResolveCorrectlyIncludingInstantDefeat() {
        Map<NodeCategory, Integer> onlyRecovery = Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 0,
            NodeCategory.RECOVERY, 100
        );
        RunConfig recoveryConfig = new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            onlyRecovery,
            20,
            5,
            100,
            25,
            List.of(100, 200, 300, 400)
        );
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of()));
        RunSession recoverySession = createSession(11L, recoveryConfig, meta, 101, 10);

        // floor(101 * 0.5) = 50 -> 10 + 50 = 60.
        recoverySession.enterNode(recoverySession.availableNextNodeIds().get(0));
        assertEquals(60, recoverySession.currentHp());
        assertEquals(RunPhase.BETWEEN_NODES, recoverySession.phase());
        assertEquals(20, recoverySession.cultivationPoints());

        // Encounter instant defeat sets HP to 0 and awards defeat Karma + cube-root Cultivation Karma.
        Map<NodeCategory, Integer> onlyEncounter = Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 100,
            NodeCategory.RECOVERY, 0
        );
        RunConfig encounterConfig = new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            onlyEncounter,
            27,
            5,
            100,
            25,
            List.of(100, 200, 300, 400)
        );
        MetaProgressionState meta2 = new MetaProgressionState(new UpgradeTree(List.of()));
        RunSession encounterSession = createSession(12L, encounterConfig, meta2, 100, 80);

        // First encounter completes non-lethally (+27 cultivation, +5 karma).
        encounterSession.enterNode(encounterSession.availableNextNodeIds().get(0));
        encounterSession.resolveEncounter(EncounterResolution.completedWithDeltas(-10, Map.of(Element.FIRE, 2000), 0));
        assertEquals(70, encounterSession.currentHp());
        assertEquals(1024, encounterSession.spiritRoots().get(Element.FIRE), "Spirit Root must clamp to 1024");
        assertEquals(27, encounterSession.cultivationPoints());

        // Second encounter triggers instant defeat -> HP = 0, DEFEAT, +25 defeat Karma + cbrt(27)=3 Karma!
        encounterSession.enterNode(encounterSession.availableNextNodeIds().get(0));
        encounterSession.resolveEncounter(EncounterResolution.instantDefeatOutcome());

        assertEquals(RunPhase.COMPLETED, encounterSession.phase());
        assertEquals(RunOutcome.DEFEAT, encounterSession.outcome().orElseThrow());
        assertEquals(0, encounterSession.currentHp());
        assertFalse(meta2.isInRun());
        assertEquals(3, encounterSession.cultivationConversionKarmaAwarded());
        assertEquals(5 + 25 + 3, meta2.karmaPoints());
        assertEquals(5 + 25 + 3, meta2.destinyPoints());
    }

    @Test
    void fullSevenFloorRunReachesVictoryAndExportsPersistenceRecords() {
        Map<NodeCategory, Integer> onlyRecovery = Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 0,
            NodeCategory.RECOVERY, 100
        );
        RunConfig config = new RunConfig(
            7,
            new FloorMapGenerator.MapConfig(2, 2, 1, 2, 1, 1),
            onlyRecovery,
            10,
            2,
            150,
            25,
            List.of(100, 200, 300, 400)
        );
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of()));
        RunSession session = createSession(777L, config, meta, 100, 100);

        for (int floor = 1; floor <= 7; floor++) {
            assertEquals(floor, session.currentFloor());
            // Traverse 2 intermediate Recovery nodes + 1 Combat end node per floor.
            while (session.phase() == RunPhase.BETWEEN_NODES && session.currentFloor() == floor) {
                String nextId = session.availableNextNodeIds().get(0);
                boolean isEnd = session.currentFloorMap().isEndNode(nextId);
                session.enterNode(nextId);
                if (isEnd) {
                    session.resolveCombat(CombatResolution.victory(session.currentHp()));
                    session.declineRewards();
                }
            }
            if (floor < 7) {
                InProgressRunRecord snapshot = session.toInProgressRunRecord();
                assertEquals(floor + 1, snapshot.currentFloor());
                assertFalse(snapshot.nodesEntered().isEmpty());
            }
        }

        assertEquals(RunPhase.COMPLETED, session.phase());
        assertEquals(RunOutcome.VICTORY, session.outcome().orElseThrow());
        assertFalse(meta.isInRun());

        // 7 floors * 3 nodes/floor = 21 nodes -> 210 cultivation, floor(cbrt(210)) = 5 (5^3=125, 6^3=216).
        assertEquals(21, session.nodesEntered().size());
        assertEquals(210, session.cultivationPoints());
        assertEquals(5, session.cultivationConversionKarmaAwarded());
        int expectedKarma = 21 * 2 + 150 + 5;
        assertEquals(expectedKarma, meta.karmaPoints());
        assertEquals(expectedKarma, meta.destinyPoints());

        CompletedRunRecord completed = session.toCompletedRunRecord(1_700_000_000_000L);
        assertEquals(RunOutcome.VICTORY, completed.outcome());
        assertEquals(777L, completed.seed());
        assertEquals(21, completed.nodesEntered().size());
    }

    @Test
    void cultivationCubeRootConversionIsExactAndRoundsDown() {
        assertEquals(0, RealmProgression.cultivationToKarma(0));
        assertEquals(1, RealmProgression.cultivationToKarma(1));
        assertEquals(1, RealmProgression.cultivationToKarma(7));
        assertEquals(2, RealmProgression.cultivationToKarma(8));
        assertEquals(2, RealmProgression.cultivationToKarma(26));
        assertEquals(3, RealmProgression.cultivationToKarma(27));
        assertEquals(4, RealmProgression.cultivationToKarma(64));
        assertEquals(9, RealmProgression.cultivationToKarma(999));
        assertEquals(10, RealmProgression.cultivationToKarma(1000));
        assertEquals(100, RealmProgression.cultivationToKarma(1_000_000));
    }

    @Test
    void loadsFourRealmBreakthroughThresholdsFromVariablesAndValidatesOrder(@TempDir Path tempDir) throws Exception {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        VariablesLoader loader = new VariablesLoader(warningLog);

        Path resolvedFile = tempDir.resolve("variables-resolved.json");
        Files.writeString(resolvedFile, variablesJson("10", "30", "70", "150"));
        VariablesConfig resolved = loader.load(resolvedFile);
        assertEquals(List.of(10, 30, 70, 150), resolved.realmBreakthroughThresholds());

        RunConfig runConfig = RunConfig.fromVariables(resolved);
        assertEquals(10, runConfig.thresholdForRealm(2));
        assertEquals(30, runConfig.thresholdForRealm(3));
        assertEquals(70, runConfig.thresholdForRealm(4));
        assertEquals(150, runConfig.thresholdForRealm(5));

        Path todoFile = tempDir.resolve("variables-todo.json");
        Files.writeString(todoFile, variablesJson("\"TODO\"", "\"TODO\"", "\"TODO\"", "\"TODO\""));
        VariablesConfig withTodos = loader.load(todoFile);
        assertTrue(withTodos.unresolvedKeys().containsAll(VariablesLoader.REALM_BREAKTHROUGH_THRESHOLD_KEYS));
        assertThrows(IllegalStateException.class, withTodos::realmBreakthroughThresholds);

        Path decreasingFile = tempDir.resolve("variables-decreasing.json");
        Files.writeString(decreasingFile, variablesJson("50", "\"TODO\"", "40", "100"));
        assertThrows(DataLoadException.class, () -> loader.load(decreasingFile));
        assertTrue(Files.readString(warningLog.path())
            .contains("realm_4_breakthrough_threshold must not be less than realm_2_breakthrough_threshold"));
    }

    private static String variablesJson(String r2, String r3, String r4, String r5) {
        return """
            {
              "max_nested_trigger_depth": 10,
              "max_enemies_per_combat": 10,
              "max_qi_per_element": 1024,
              "max_spirit_root": 1024,
              "min_spirit_root": 0,
              "max_status_stacks": 65535,
              "vulnerable_attack_multiplier": 1.4,
              "weak_attack_multiplier": 0.75,
              "ferocity_attack_multiplier": 1.1,
              "total_floors": 7,
              "min_columns_per_floor": 8,
              "max_columns_per_floor": 8,
              "min_nodes_per_column": 1,
              "max_nodes_per_column": 4,
              "min_node_connections": 1,
              "max_node_connections": 3,
              "node_category_weights": {
                "combat": 20,
                "bounty": 20,
                "encounter": 20,
                "recovery": 20
              },
              "talent_rarity_weights": {
                "common": 60,
                "uncommon": 25,
                "rare": 12,
                "legendary": 3
              },
              "base_talent_reroll_cost": 5,
              "base_root_reroll_cost": 2,
              "base_cultivation_points_per_node": 2,
              "base_karma_points_per_node": 1,
              "karma_points_on_victory": 5,
              "karma_points_on_defeat": 0,
              "realm_2_breakthrough_threshold": %s,
              "realm_3_breakthrough_threshold": %s,
              "realm_4_breakthrough_threshold": %s,
              "realm_5_breakthrough_threshold": %s,
              "realm_1_base_qi_drawn": "TODO",
              "realm_2_base_qi_drawn": "TODO",
              "realm_3_base_qi_drawn": "TODO",
              "realm_4_base_qi_drawn": "TODO",
              "realm_5_base_qi_drawn": "TODO",
              "player_starting_max_hp": "TODO",
              "player_starting_speed": "TODO"
            }
            """.formatted(r2, r3, r4, r5);
    }

    private static RunSession createSession(
        long seed,
        RunConfig config,
        MetaProgressionState meta,
        int maxHp,
        int currentHp
    ) {
        Map<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element e : Element.values()) {
            roots.put(e, 10);
        }
        Map<String, Ability> abilities = Map.ofEntries(
            Map.entry("a1", active("a1")),
            Map.entry("a2", active("a2")),
            Map.entry("m1", active("m1")),
            Map.entry("m2", active("m2")),
            Map.entry("m3", active("m3")),
            Map.entry("m4", active("m4")),
            Map.entry("r5_low_1", active("r5_low_1")),
            Map.entry("r5_low_2", active("r5_low_2")),
            Map.entry("r5_low_3", active("r5_low_3")),
            Map.entry("b1", active("b1")),
            Map.entry("b2", active("b2")),
            Map.entry("b3", active("b3"))
        );

        RewardPoolCatalog catalog = RewardPoolCatalog.builder()
            .putPool(1, RewardQuality.MEDIUM, List.of(
                new Reward("m1", 10.0, ZERO_MODS),
                new Reward("m2", 10.0, ZERO_MODS),
                new Reward("m3", 10.0, ZERO_MODS),
                new Reward("m4", 10.0, ZERO_MODS)
            ))
            .putPool(5, RewardQuality.LOW, List.of(
                new Reward("r5_low_1", 10.0, ZERO_MODS),
                new Reward("r5_low_2", 10.0, ZERO_MODS),
                new Reward("r5_low_3", 10.0, ZERO_MODS)
            ))
            .backupPool(List.of(
                new Reward("b1", 10.0, ZERO_MODS),
                new Reward("b2", 10.0, ZERO_MODS),
                new Reward("b3", 10.0, ZERO_MODS)
            ))
            .build();

        InitializedRunState initialState = new InitializedRunState(
            seed,
            new Realm(1, 2, 0),
            currentHp,
            maxHp,
            10.0,
            roots,
            0,
            List.of(),
            List.of(),
            Set.of(),
            List.of("a1", "a2"),
            List.of(),
            List.of()
        );

        return new RunSession(
            "run-" + seed,
            initialState,
            meta,
            new GameRandom(seed),
            config,
            catalog,
            abilities
        );
    }

    private static Ability active(String id) {
        return Ability.withEffectIds(id, id, AbilityType.ACTIVE, List.of(karmic.engine.EngineContracts.QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), List.of("e1"));
    }

    @Test
    void spiritGlobalGrowthIsCappedPerCompletionAndIndividualPercentScalesAndClearsOnOverwrite() {
        Map<NodeCategory, Integer> onlyCombat = Map.of(
            NodeCategory.COMBAT, 100,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 0,
            NodeCategory.RECOVERY, 0
        );
        RunConfig config = new RunConfig(
            7,
            new FloorMapGenerator.MapConfig(2, 2, 1, 1, 1, 1), // 2 columns -> column 2 is floor end node!
            onlyCombat,
            10,
            5,
            20,
            0,
            List.of(100, 200, 300, 400)
        );

        Ability sub1 = new Ability(
            "sub_1", "Sub 1", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(), null, 1, Set.of(),
            karmic.engine.EngineContracts.SpiritGrowthSpec.global(
                karmic.engine.EngineContracts.SpiritCategory.SUBLIMITY,
                karmic.engine.EngineContracts.SpiritGrowthEvent.ON_NODE_COMPLETED,
                1
            )
        );
        Ability sub2 = new Ability(
            "sub_2", "Sub 2", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(), null, 1, Set.of(),
            karmic.engine.EngineContracts.SpiritGrowthSpec.global(
                karmic.engine.EngineContracts.SpiritCategory.SUBLIMITY,
                karmic.engine.EngineContracts.SpiritGrowthEvent.ON_NODE_COMPLETED,
                1
            )
        );
        Ability transSeed = new Ability(
            "trans_seed", "Trans Seed", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(), null, 1, Set.of(),
            karmic.engine.EngineContracts.SpiritGrowthSpec.global(
                karmic.engine.EngineContracts.SpiritCategory.TRANSCENDANCE,
                karmic.engine.EngineContracts.SpiritGrowthEvent.ON_FLOOR_COMPLETED,
                1
            )
        );
        Ability highSpirit = new Ability(
            "high_spirit", "High Spirit", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY), List.of(), null, 4, Set.of(),
            karmic.engine.EngineContracts.SpiritGrowthSpec.individualPercent(List.of(
                new karmic.engine.EngineContracts.SpiritPercentTrigger(
                    karmic.engine.EngineContracts.SpiritGrowthEvent.ON_COMBAT_COMPLETED, 8.0, null
                ),
                new karmic.engine.EngineContracts.SpiritPercentTrigger(
                    karmic.engine.EngineContracts.SpiritGrowthEvent.ON_ENEMY_DEFEATED_BY_ABILITY, 12.0, null
                ),
                new karmic.engine.EngineContracts.SpiritPercentTrigger(
                    karmic.engine.EngineContracts.SpiritGrowthEvent.ON_COMBAT_ENDED_ABOVE_HP_PERCENT, 15.0, 80.0
                )
            ))
        );
        Ability replacement = active("replacement");

        Map<String, Ability> catalogAbilities = Map.of(
            "sub_1", sub1,
            "sub_2", sub2,
            "trans_seed", transSeed,
            "high_spirit", highSpirit,
            "r_1", active("r_1"),
            "r_2", active("r_2"),
            "r_3", active("r_3"),
            "r_4", active("r_4")
        );
        RewardPoolCatalog pool = RewardPoolCatalog.builder()
            .putPool(4, RewardQuality.MEDIUM, List.of(
                new Reward("r_1", 10.0, ZERO_MODS),
                new Reward("r_2", 10.0, ZERO_MODS),
                new Reward("r_3", 10.0, ZERO_MODS),
                new Reward("r_4", 10.0, ZERO_MODS)
            ))
            .backupPool(List.of(new Reward("r_4", 10.0, ZERO_MODS)))
            .build();

        InitializedRunState init = new InitializedRunState(
            77L,
            RealmProgression.realmForLevel(4),
            90,
            100,
            10.0,
            Map.of(Element.METAL, 10, Element.WOOD, 10, Element.WATER, 10, Element.FIRE, 10, Element.EARTH, 10),
            1000,
            List.of(),
            List.of(),
            Set.of(),
            List.of("sub_1", "sub_2", "trans_seed", "high_spirit"),
            List.of(),
            List.of()
        );
        RunSession session = new RunSession(
            "spirit-run", init, new MetaProgressionState(new UpgradeTree(List.of())),
            new GameRandom(77L), config, pool, catalogAbilities
        );

        // Node 1 (column 1): combat won at 85/100 HP (>= 80%), with high_spirit landing a defeat.
        session.enterNode(session.availableNextNodeIds().getFirst());
        session.resolveCombat(CombatResolution.victory(85, Set.of("high_spirit")));
        // Combat completed: high_spirit gets 8% + 12% + 15% = 35%!
        assertEquals(35.0, session.abilityPotencyBonusPercent("high_spirit"), 1e-9);
        session.declineRewards();
        // Node completed: TWO sublimity cards equipped, still capped at +1 Sublimity!
        assertEquals(1, session.spiritStacks(karmic.engine.EngineContracts.SpiritCategory.SUBLIMITY));
        assertEquals(0, session.spiritStacks(karmic.engine.EngineContracts.SpiritCategory.TRANSCENDANCE));

        // Node 2: combat won at 50/100 HP (< 80%), then overwrite high_spirit at slot 3!
        session.enterNode(session.availableNextNodeIds().getFirst());
        session.resolveCombat(CombatResolution.victory(50));
        assertEquals(43.0, session.abilityPotencyBonusPercent("high_spirit"), 1e-9);
        String offeredId = session.pendingRewardOffering().orElseThrow().choices().getFirst().id();
        session.claimReward(offeredId, 3);

        // Overwriting high_spirit clears its individual bonus immediately.
        assertEquals(0.0, session.abilityPotencyBonusPercent("high_spirit"), 1e-9);
        assertEquals(2, session.spiritStacks(karmic.engine.EngineContracts.SpiritCategory.SUBLIMITY));

        // Advance through any remaining nodes on Floor 1 until Floor 1 completes -> Transcendance ticks +1!
        while (session.currentFloor() == 1) {
            session.enterNode(session.availableNextNodeIds().getFirst());
            session.resolveCombat(CombatResolution.victory(50));
            if (session.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
                session.declineRewards();
            }
        }
        assertEquals(1, session.spiritStacks(karmic.engine.EngineContracts.SpiritCategory.TRANSCENDANCE));
        assertEquals(2, session.currentFloor());
    }

    @Test
    void permanentMaxHpDeltaFromCombatPersistsForRestOfRunWithoutDoubleHealing() {
        Map<NodeCategory, Integer> onlyCombat = Map.of(
            NodeCategory.COMBAT, 100,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 0,
            NodeCategory.RECOVERY, 0
        );
        RunConfig config = new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            onlyCombat,
            10,
            5,
            20,
            0,
            List.of(100, 300, 600, 1000)
        );
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of()));
        RunSession session = createSession(99L, config, meta, 100, 1);

        session.enterNode(session.availableNextNodeIds().getFirst());
        session.resolveCombat(CombatResolution.victory(105, Set.of(), 10));
        assertEquals(110, session.maxHp());
        assertEquals(105, session.currentHp());
        session.declineRewards();

        // Temporary in-combat max HP (permanentMaxHpDelta == 0) does not persist and clamps resultingHp to run maxHp.
        session.enterNode(session.availableNextNodeIds().getFirst());
        session.resolveCombat(CombatResolution.victory(120));
        assertEquals(110, session.maxHp());
        assertEquals(110, session.currentHp());
    }
}

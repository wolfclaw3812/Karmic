package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.meta.CompletedRunRecord;
import karmic.meta.InProgressRunRecord;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunOutcome;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.Test;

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
        int count = session.breakthroughAll();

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
        return new Ability(id, id, AbilityType.ACTIVE, 1, Set.of(TargetingRule.TARGET_ENEMY), List.of("e1"));
    }
}

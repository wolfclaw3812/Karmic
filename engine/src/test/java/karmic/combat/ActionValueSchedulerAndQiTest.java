package karmic.combat;

import karmic.combat.CombatEffects.CombatLingeringEffect;
import karmic.combat.CombatEvents.QiGainedPayload;
import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.data.DataLoadException;
import karmic.data.VariablesConfig;
import karmic.data.VariablesLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ActionValueSchedulerAndQiTest {

    private static final CombatConfig DEFAULT_CONFIG = new CombatConfig(10, 10, 1024, 65535);

    @Test
    void actionValueSchedulerHandlesSpeeds10_50_100OverTenTicksWithTieBreaking() {
        ActionValueScheduler scheduler = new ActionValueScheduler();
        CombatParticipant slow = participant(1, 1, CombatSide.ENEMY_SIDE, false, 10.0);
        CombatParticipant mid = participant(2, 2, CombatSide.ENEMY_SIDE, false, 50.0);
        CombatParticipant fast = participant(0, 0, CombatSide.PLAYER_SIDE, true, 100.0);
        List<CombatParticipant> participants = List.of(slow, mid, fast);

        long totalTicks = 0;
        int fastTurns = 0;
        int midTurns = 0;
        int slowTurns = 0;
        List<Integer> tick10Order = new ArrayList<>();

        // 10 ticks at threshold 100 yields: fast=10 turns, mid=5 turns, slow=1 turn (16 turns total).
        for (int turn = 0; turn < 16; turn++) {
            ActionValueScheduler.ScheduleResult step = scheduler.nextActor(participants);
            assertFalse(step.allZeroSpeedDefeat());
            totalTicks += step.ticksAdvanced();
            if (totalTicks == 10) {
                tick10Order.add(step.actor().entityId());
            }
            if (step.actor().entityId() == 0) {
                fastTurns++;
            } else if (step.actor().entityId() == 2) {
                midTurns++;
            } else {
                slowTurns++;
            }
        }

        assertEquals(10L, totalTicks);
        assertEquals(10, fastTurns);
        assertEquals(5, midTurns);
        assertEquals(1, slowTurns);
        // At tick 10 all three hit 100 simultaneously: resolve Speed 100 (0) -> Speed 50 (2) -> Speed 10 (1).
        assertEquals(List.of(0, 2, 1), tick10Order);
    }

    @Test
    void readyActorOrderingFollowsGaugeDescSpeedDescPlayerFirstEntityIdAsc() {
        ActionValueScheduler scheduler = new ActionValueScheduler();
        CombatParticipant pHighGauge = participant(3, 3, CombatSide.ENEMY_SIDE, false, 10.0);
        pHighGauge.setAccumulatedSpeed(150.0);

        CombatParticipant pHighSpeed = participant(2, 2, CombatSide.ENEMY_SIDE, false, 50.0);
        pHighSpeed.setAccumulatedSpeed(100.0);

        CombatParticipant pPlayer = participant(0, 0, CombatSide.PLAYER_SIDE, true, 20.0);
        pPlayer.setAccumulatedSpeed(100.0);

        CombatParticipant pEnemyLowId = participant(1, 1, CombatSide.ENEMY_SIDE, false, 20.0);
        pEnemyLowId.setAccumulatedSpeed(100.0);

        CombatParticipant pEnemyHighId = participant(4, 4, CombatSide.ENEMY_SIDE, false, 20.0);
        pEnemyHighId.setAccumulatedSpeed(100.0);

        List<CombatParticipant> all = List.of(pEnemyHighId, pEnemyLowId, pPlayer, pHighSpeed, pHighGauge);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ActionValueScheduler.ScheduleResult step = scheduler.nextActor(all);
            assertEquals(0L, step.ticksAdvanced(), "Ready actors must be processed before advancing time");
            order.add(step.actor().entityId());
        }

        assertEquals(List.of(3, 2, 0, 1, 4), order);
    }

    @Test
    void zeroSpeedParticipantGainsZeroGaugeAndActsOnlyIfAlreadyReady() {
        ActionValueScheduler scheduler = new ActionValueScheduler();
        CombatParticipant zeroSpeedReady = participant(0, 0, CombatSide.PLAYER_SIDE, true, 0.0);
        zeroSpeedReady.setAccumulatedSpeed(50.0);
        CombatParticipant activeEnemy = participant(1, 1, CombatSide.ENEMY_SIDE, false, 50.0);

        List<CombatParticipant> all = List.of(zeroSpeedReady, activeEnemy);

        // First call: zeroSpeedReady is already at 50 >= threshold (50), so it acts once with 0 ticks advanced.
        ActionValueScheduler.ScheduleResult first = scheduler.nextActor(all);
        assertEquals(0, first.actor().entityId());
        assertEquals(0L, first.ticksAdvanced());
        assertEquals(0.0, zeroSpeedReady.accumulatedSpeed());

        // Subsequent calls: zeroSpeedReady gains 0 gauge and never acts again while activeEnemy acts repeatedly.
        for (int i = 0; i < 3; i++) {
            ActionValueScheduler.ScheduleResult step = scheduler.nextActor(all);
            assertEquals(1, step.actor().entityId());
            assertEquals(1L, step.ticksAdvanced());
            assertEquals(0.0, zeroSpeedReady.accumulatedSpeed());
        }
    }

    @Test
    void allZeroSpeedSkipsReadinessAndImmediatelyEndsCombatAsPlayerDefeat() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(EffectRegistries.Definitions.empty());

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 0.0, Map.of(), 0, List.of(), List.of()
        );
        EnemyTemplate enemy = new EnemyTemplate(
            1, "Statue", 50, 0.0, Map.of(), 0, List.of(), List.of()
        );
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Frozen Fight", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(42L), player, encounter, Map.of(1, enemy)
        );
        // Even if accumulatedSpeed were >= 0, threshold <= 0 skips readiness checks and ends in defeat.
        session.player().setAccumulatedSpeed(10.0);

        session.startCombat();

        assertEquals(CombatOutcome.DEFEAT, session.outcome());
        assertEquals(CombatSnapshot.CombatPhase.ENDED, session.phase());
        assertFalse(session.toCombatResolution().victory());
    }

    @Test
    void midCombatSpeedChangePreservesGaugeAndQueuesNewlyReadyActor() {
        ActionValueScheduler scheduler = new ActionValueScheduler();
        CombatParticipant fast = participant(0, 0, CombatSide.PLAYER_SIDE, true, 100.0);
        CombatParticipant slow = participant(1, 1, CombatSide.ENEMY_SIDE, false, 40.0);
        List<CombatParticipant> all = List.of(fast, slow);

        // Tick 1: fast acts (100 -> 0), slow advances to 40.
        ActionValueScheduler.ScheduleResult first = scheduler.nextActor(all);
        assertEquals(0, first.actor().entityId());
        assertEquals(40.0, slow.accumulatedSpeed());

        // Fast gets slowed to 30: threshold drops from 100 to 40! Slow already has 40 >= 40, so slow is queued immediately.
        fast.setSpeed(30.0);
        ActionValueScheduler.ScheduleResult second = scheduler.nextActor(all);
        assertEquals(1, second.actor().entityId());
        assertEquals(0L, second.ticksAdvanced());
        assertEquals(40.0, second.threshold());
    }

    @Test
    void qiPoolCapsAt1024AndOverflowTriggersOnQiGainedOnceWithAttemptedAmount() {
        AtomicInteger triggerCount = new AtomicInteger();
        AtomicInteger observedAttempted = new AtomicInteger();
        AtomicInteger observedAdded = new AtomicInteger();

        CombatLingeringEffect onQiGained = new CombatLingeringEffect() {
            @Override
            public String id() {
                return "qi_watcher";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_QI_GAINED;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                if (payload instanceof QiGainedPayload qi) {
                    triggerCount.incrementAndGet();
                    observedAttempted.set(qi.attemptedAmount());
                    observedAdded.set(qi.actualAdded());
                    // Attempt recursive Qi gain: self-trigger guard must prevent recursive reactivation.
                    context.gainQi(qi.participantEntityId(), qi.element(), 5);
                }
            }
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(BuiltInCombatEffects.gainQi("gain_fire_10", Element.FIRE, 10)),
            List.of(onQiGained),
            List.of(),
            List.of(),
            List.of()
        ));

        Ability passiveWatch = Ability.withEffectIds(
            "p_watch", "Watch Qi", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of("qi_watcher")
        );
        Ability gainFire = Ability.withEffectIds(
            "a_fire", "Gain Fire", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of("gain_fire_10")
        );

        PlayerCombatSetup player = new PlayerCombatSetup(
            "Hero", 100, 100, 50.0, Map.of(), 0, List.of(gainFire), List.of(passiveWatch)
        );
        EnemyTemplate enemy = new EnemyTemplate(1, "Dummy", 100, 10.0, Map.of(), 0, List.of(), List.of());
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "Qi Test", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of()
        );

        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(1L), player, encounter, Map.of(1, enemy)
        );
        session.startCombat();
        // Pre-fill FIRE Qi to cap (1024).
        session.player().qiPool().gain(Element.FIRE, 1024);
        assertEquals(1024, session.player().qiPool().amount(Element.FIRE));

        session.activatePlayerAbility("a_fire", null);

        assertEquals(1024, session.player().qiPool().amount(Element.FIRE));
        assertEquals(1, triggerCount.get(), "Overflow must trigger ON_QI_GAINED once and not self-trigger");
        assertEquals(10, observedAttempted.get());
        assertEquals(0, observedAdded.get());
    }

    @Test
    void qiDrawUsesBatchStableSpiritWeightingZeroExclusionAndUniformFallback() {
        QiPool pool = new QiPool(1024);
        Map<Element, Integer> roots = Map.of(
            Element.METAL, 0,
            Element.WOOD, 10,
            Element.WATER, 0,
            Element.FIRE, 0,
            Element.EARTH, 0
        );
        QiPool.DrawResult onlyWood = pool.draw(50, roots, Map.of(), new GameRandom(99L));
        assertEquals(50, onlyWood.drawnCounts().getOrDefault(Element.WOOD, 0));
        assertEquals(0, onlyWood.drawnCounts().getOrDefault(Element.METAL, 0));
        assertEquals(10, roots.get(Element.WOOD), "Spirit roots must not be mutated");

        // All-zero weights fall back to uniform 20% across all 5 elements.
        QiPool uniformPool = new QiPool(10000);
        Map<Element, Integer> allZero = new EnumMap<>(Element.class);
        for (Element e : Element.values()) {
            allZero.put(e, 0);
        }
        QiPool.DrawResult uniformResult = uniformPool.draw(500, allZero, Map.of(), new GameRandom(12345L));
        for (Element e : Element.values()) {
            int count = uniformResult.drawnCounts().getOrDefault(e, 0);
            assertTrue(count > 60 && count < 140, "Expected ~100 draws for " + e + ", got " + count);
        }
    }

    @Test
    void qiCostSolverSupportsAllTermFormsDistinctSingleElementsAndChosenPayments() {
        QiPool pool = new QiPool(1024);
        pool.gain(Element.FIRE, 3);
        pool.gain(Element.WATER, 2);

        // 1) Specific element + ANY: 1 Fire + 1 Any
        List<QiCostTerm> firePlusAny = List.of(QiCostTerm.element(Element.FIRE, 1), QiCostTerm.any(1));
        assertTrue(pool.canAfford(firePlusAny));
        assertTrue(pool.isValidPayment(firePlusAny, Map.of(Element.FIRE, 1, Element.WATER, 1)));
        assertTrue(pool.isValidPayment(firePlusAny, Map.of(Element.FIRE, 2)));
        assertFalse(pool.isValidPayment(firePlusAny, Map.of(Element.WATER, 2)));

        // 2) Two SINGLE_ELEMENT terms must resolve to DISTINCT elements (e.g., 2 of one + 1 of a different one).
        List<QiCostTerm> twoDistinct = List.of(QiCostTerm.singleElement(2), QiCostTerm.singleElement(1));
        assertTrue(pool.canAfford(twoDistinct));
        assertTrue(pool.isValidPayment(twoDistinct, Map.of(Element.FIRE, 2, Element.WATER, 1)));
        assertTrue(pool.isValidPayment(twoDistinct, Map.of(Element.FIRE, 1, Element.WATER, 2)));
        assertFalse(pool.isValidPayment(twoDistinct, Map.of(Element.FIRE, 3)),
            "Multiple SINGLE_ELEMENT terms must not resolve to the same element");

        // 3) SINGLE_ELEMENT with excludeElements forbids excluded elements.
        List<QiCostTerm> singleNoFire = List.of(QiCostTerm.singleElement(2, Set.of(Element.FIRE)));
        assertTrue(pool.canAfford(singleNoFire));
        assertFalse(pool.isValidPayment(singleNoFire, Map.of(Element.FIRE, 2)));
        assertTrue(pool.isValidPayment(singleNoFire, Map.of(Element.WATER, 2)));

        // 4) Simultaneous assignment fails when pools cannot satisfy distinct SINGLE_ELEMENT terms.
        QiPool singleElementOnlyPool = new QiPool(1024);
        singleElementOnlyPool.gain(Element.METAL, 5);
        assertFalse(singleElementOnlyPool.canAfford(twoDistinct),
            "Only 1 element in pool cannot satisfy 2 distinct SINGLE_ELEMENT terms");

        // 5) Spending a player-chosen payment deducts exact chosen elements.
        Map<Element, Integer> spent = pool.spend(twoDistinct, Map.of(Element.FIRE, 1, Element.WATER, 2));
        assertEquals(Map.of(Element.FIRE, 1, Element.WATER, 2), spent);
        assertEquals(2, pool.amount(Element.FIRE));
        assertEquals(0, pool.amount(Element.WATER));
    }

    @Test
    void loadsFiveBaseQiDrawnByRealmVariablesIntoCombatConfig(@TempDir Path tempDir) throws Exception {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        VariablesLoader loader = new VariablesLoader(warningLog);

        Path resolvedFile = tempDir.resolve("variables-resolved.json");
        Files.writeString(resolvedFile, variablesJson("2", "3", "4", "5", "6"));
        VariablesConfig resolved = loader.load(resolvedFile);
        assertEquals(List.of(2, 3, 4, 5, 6), resolved.baseQiDrawnByRealm());
        assertEquals(2, resolved.baseQiDrawnForRealm(1));
        assertEquals(6, resolved.baseQiDrawnForRealm(5));

        CombatConfig combatConfig = CombatConfig.fromVariables(resolved);
        assertEquals(2, combatConfig.baseQiDrawnForRealm(1));
        assertEquals(3, combatConfig.baseQiDrawnForRealm(2));
        assertEquals(4, combatConfig.baseQiDrawnForRealm(3));
        assertEquals(5, combatConfig.baseQiDrawnForRealm(4));
        assertEquals(6, combatConfig.baseQiDrawnForRealm(5));
        assertThrows(IllegalArgumentException.class, () -> combatConfig.baseQiDrawnForRealm(0));
        assertThrows(IllegalArgumentException.class, () -> combatConfig.baseQiDrawnForRealm(6));

        Path todoFile = tempDir.resolve("variables-todo.json");
        Files.writeString(todoFile, variablesJson("\"TODO\"", "\"TODO\"", "\"TODO\"", "\"TODO\"", "\"TODO\""));
        VariablesConfig withTodos = loader.load(todoFile);
        assertTrue(withTodos.unresolvedKeys().containsAll(VariablesLoader.BASE_QI_DRAWN_BY_REALM_KEYS));
        assertThrows(IllegalStateException.class, withTodos::baseQiDrawnByRealm);

        Path negativeFile = tempDir.resolve("variables-negative.json");
        Files.writeString(negativeFile, variablesJson("2", "-1", "4", "5", "6"));
        assertThrows(DataLoadException.class, () -> loader.load(negativeFile));
        assertTrue(Files.readString(warningLog.path())
            .contains("realm_2_base_qi_drawn must not be negative"));
    }

    private static String variablesJson(String r1, String r2, String r3, String r4, String r5) {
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
              "base_cultivation_points_per_node": 1,
              "base_karma_points_per_node": 1,
              "karma_points_on_victory": 5,
              "karma_points_on_defeat": 0,
              "realm_2_breakthrough_threshold": 9,
              "realm_3_breakthrough_threshold": 21,
              "realm_4_breakthrough_threshold": 36,
              "realm_5_breakthrough_threshold": 55,
              "realm_1_base_qi_drawn": %s,
              "realm_2_base_qi_drawn": %s,
              "realm_3_base_qi_drawn": %s,
              "realm_4_base_qi_drawn": %s,
              "realm_5_base_qi_drawn": %s,
              "player_starting_max_hp": "TODO",
              "player_starting_speed": "TODO"
            }
            """.formatted(r1, r2, r3, r4, r5);
    }

    private static CombatParticipant participant(
        int entityId,
        int slot,
        CombatSide side,
        boolean player,
        double speed
    ) {
        return new CombatParticipant(
            entityId, slot, side, player, "Unit-" + entityId, player ? null : 1,
            50, 50, speed, Map.of(), 0, 1024, List.of(), List.of()
        );
    }
}

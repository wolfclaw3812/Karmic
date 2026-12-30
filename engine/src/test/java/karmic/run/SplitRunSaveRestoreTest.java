package karmic.run;

import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.NonAbilityReward;
import karmic.engine.EngineContracts.NonAbilityRewardEffect;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.map.FloorMapGenerator;
import karmic.meta.CompletedRunRecord;
import karmic.meta.ExecutableRunStartEffect;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.PermanentUpgradeNode;
import karmic.meta.PreRunConfig;
import karmic.meta.PreRunSetupSession;
import karmic.meta.PreRunUpgradeEffects;
import karmic.meta.RunHistory;
import karmic.meta.RunInitializationContext;
import karmic.meta.RunOutcome;
import karmic.meta.SaveDataSnapshot;
import karmic.meta.SaveDataStore;
import karmic.meta.UpgradeEffectInvocation;
import karmic.meta.UpgradeTree;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import karmic.run.RunSaveCoordinator.ContinueRunResult;
import karmic.run.RunSaveCoordinator.RunDependencies;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.run.RunPersistenceTestSupport.buildAbilityCatalog;
import static karmic.run.RunPersistenceTestSupport.buildEncounterPools;
import static karmic.run.RunPersistenceTestSupport.buildRewardPools;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Two identical runs (same seed, same pre-run rerolls) are played through Floor 3; one is saved through
 * {@link SaveDataStore}, reloaded from disk, and continued. The restored run must match the uninterrupted
 * control run at the checkpoint and all the way to Victory.
 */
final class SplitRunSaveRestoreTest {

    private static final long SEED = 20261223L;

    @TempDir
    Path tempDir;

    private UpgradeTree upgradeTree;
    private RunDependencies deps;
    private StartedSetup controlSetup;
    private RunSession control;
    private Path saveFile;
    private Path warningFile;
    private RunSaveCoordinator coordinator;
    private SaveDataSnapshot loadedSnapshot;
    private MetaProgressionState restoredMeta;
    private RunHistory restoredHistory;
    private RunSession restored;

    @BeforeEach
    void playBothRunsToFloor4AndRestoreOne() throws IOException {
        upgradeTree = new UpgradeTree(List.of(
            new PermanentUpgradeNode(
                "u_hp", "Vitality", "Adds +20 Max HP", 10, List.of(),
                List.of(new UpgradeEffectInvocation(PreRunUpgradeEffects.ADD_MAX_HP, Map.of("amount", 20)))
            ),
            new PermanentUpgradeNode(
                "u_fire", "Ember Vein", "Adds +12 Fire Spirit Root", 15, List.of("u_hp"),
                List.of(new UpgradeEffectInvocation(
                    PreRunUpgradeEffects.ADD_SPIRIT_ROOT, Map.of("element", "FIRE", "amount", 12)
                ))
            )
        ));
        deps = buildDependencies();

        controlSetup = startWithIdenticalRerolls();
        StartedSetup savedSetup = startWithIdenticalRerolls();
        control = newRun(controlSetup);
        RunSession beforeSave = newRun(savedSetup);

        // Floors 1..3 are played identically (combat Spirit growth, encounters, breakthroughs).
        while (control.currentFloor() <= 3) {
            playNextStepDeterministically(control);
            playNextStepDeterministically(beforeSave);
        }
        if (control.abilityLoadout().activeAbilities().size() >= 2) {
            control.reorderAbility(AbilityType.ACTIVE, 0, 1);
            beforeSave.reorderAbility(AbilityType.ACTIVE, 0, 1);
        }

        saveFile = tempDir.resolve("saves").resolve("profile.json");
        warningFile = tempDir.resolve("logs").resolve("warnings.log");
        coordinator = new RunSaveCoordinator(new SaveDataStore(), new WarningLog(warningFile));
        coordinator.saveCheckpoint(saveFile, beforeSave, savedSetup.meta(), new RunHistory());

        loadedSnapshot = coordinator.store().load(saveFile).orElseThrow();
        restoredMeta = loadedSnapshot.toMetaProgressionState(upgradeTree);
        restoredHistory = loadedSnapshot.toRunHistory();
        restored = assertInstanceOf(
            ContinueRunResult.Restored.class,
            coordinator.tryContinueRun(saveFile, loadedSnapshot, restoredMeta, deps)
        ).session();
    }

    private void playBothToCompletion() {
        while (control.phase() != RunPhase.COMPLETED) {
            playNextStepDeterministically(control);
            playNextStepDeterministically(restored);
        }
    }

    @Test
    void savedCheckpointIsContinuableAndReloadsInRun() {
        assertTrue(RunSaveCoordinator.hasContinuableRun(loadedSnapshot));
        assertTrue(restoredMeta.isInRun());
    }

    @Test
    void restoredMetaCurrenciesMatchControlWithoutDoubleApplication() {
        assertEquals(controlSetup.meta().karmaPoints(), restoredMeta.karmaPoints());
        assertEquals(controlSetup.meta().destinyPoints(), restoredMeta.destinyPoints());
    }

    @Test
    void restoredMapsRngAndPositionMatchControl() {
        assertEquals(control.floorMaps(), restored.floorMaps());
        assertEquals(control.random().state(), restored.random().state());
        assertEquals(control.currentFloor(), restored.currentFloor());
        assertEquals(control.currentColumn(), restored.currentColumn());
        assertEquals(control.currentNodeId(), restored.currentNodeId());
        assertEquals(control.phase(), restored.phase());
    }

    @Test
    void restoredCharacterStateMatchesControl() {
        assertEquals(control.realm(), restored.realm());
        assertEquals(control.currentHp(), restored.currentHp());
        assertEquals(control.maxHp(), restored.maxHp());
        assertEquals(control.spiritRoots(), restored.spiritRoots());
        assertEquals(control.cultivationPoints(), restored.cultivationPoints());
        assertEquals(control.karmaEarnedInRun(), restored.karmaEarnedInRun());
        assertEquals(control.spiritStacks(), restored.spiritStacks());
        assertEquals(control.abilityPotencyBonusPercent(), restored.abilityPotencyBonusPercent());
    }

    @Test
    void restoredLoadoutIncludingReorderMatchesControl() {
        assertEquals(control.abilityLoadout().activeAbilities(), restored.abilityLoadout().activeAbilities());
        assertEquals(control.abilityLoadout().passiveAbilities(), restored.abilityLoadout().passiveAbilities());
    }

    @Test
    void restoredRunHistoryMatchesControl() {
        assertEquals(control.nodesEntered(), restored.nodesEntered());
        assertEquals(control.discardedRewardIds(), restored.discardedRewardIds());
        assertEquals(control.occurredEncounters(), restored.occurredEncounters());
    }

    @Test
    void restoredRevealedNodeContentsMatchControl() {
        for (String enteredId : control.nodesEntered()) {
            assertTrue(restored.isNodeRevealed(enteredId));
            assertEquals(control.revealedNodeContent(enteredId), restored.revealedNodeContent(enteredId));
        }
    }

    @Test
    void restoredRunFinishesWithVictoryIdenticallyToControl() {
        playBothToCompletion();

        assertEquals(RunPhase.COMPLETED, restored.phase());
        assertEquals(RunOutcome.VICTORY, restored.outcome().orElseThrow());
        assertEquals(control.random().state(), restored.random().state());
        assertEquals(control.spiritStacks(), restored.spiritStacks());
        assertEquals(control.abilityPotencyBonusPercent(), restored.abilityPotencyBonusPercent());
        assertEquals(control.discardedRewardIds(), restored.discardedRewardIds());
    }

    @Test
    void restoredRunEarnsSameMetaCurrenciesAsControl() {
        playBothToCompletion();

        assertEquals(controlSetup.meta().karmaPoints(), restoredMeta.karmaPoints());
        assertEquals(controlSetup.meta().destinyPoints(), restoredMeta.destinyPoints());
    }

    @Test
    void savingCompletedRunClearsInProgressRunAndRecordsHistory() throws IOException {
        playBothToCompletion();
        long completedTimestamp = 1_750_000_000_000L;
        CompletedRunRecord expectedCompleted = control.toCompletedRunRecord(completedTimestamp);

        SaveDataSnapshot afterCompletion = coordinator.saveCompletedRun(
            saveFile, restored, completedTimestamp, restoredMeta, restoredHistory
        );

        assertFalse(RunSaveCoordinator.hasContinuableRun(afterCompletion));
        assertNull(afterCompletion.inProgressRun());
        assertFalse(restoredMeta.isInRun());
        SaveDataSnapshot reloadedFinal = coordinator.store().load(saveFile).orElseThrow();
        assertNull(reloadedFinal.inProgressRun());
        assertEquals(List.of(expectedCompleted), reloadedFinal.recentNonFavoritedRuns());
    }

    @Test
    void cleanSaveRestoreCycleLogsNoWarnings() throws IOException {
        playBothToCompletion();
        coordinator.saveCompletedRun(saveFile, restored, 1L, restoredMeta, restoredHistory);

        assertEquals("", Files.readString(warningFile));
    }

    private record StartedSetup(MetaProgressionState meta, GameRandom random, InitializedRunState initialState) {}

    private StartedSetup startWithIdenticalRerolls() {
        MetaProgressionState meta = new MetaProgressionState(upgradeTree);
        meta.earnKarma(100);
        meta.purchaseUpgrade("u_hp");
        meta.purchaseUpgrade("u_fire");

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(),
            List.of(),
            List.of(),
            List.of(
                runStartStarterCard("grant_starter_slash", "starter_slash"),
                runStartRngConsumer("t_eff_2"),
                runStartRngConsumer("t_eff_3"),
                runStartRngConsumer("t_eff_4"),
                runStartRngConsumer("t_eff_5")
            ),
            PreRunUpgradeEffects.all()
        ));
        List<Talent> talentPool = List.of(
            new Talent("t1", "Sword Seed", List.of("grant_starter_slash")),
            new Talent("t2", "Iron Breath", List.of("t_eff_2")),
            new Talent("t3", "Jade Pulse", List.of("t_eff_3")),
            new Talent("t4", "Cloud Step", List.of("t_eff_4")),
            new Talent("t5", "Flame Heart", List.of("t_eff_5"))
        );

        GameRandom random = new GameRandom(SEED);
        PreRunSetupSession setup = new PreRunSetupSession(
            random, new PreRunConfig(0, 100, 5, 5, 100, 15.0), meta, talentPool
        );
        setup.lockRoot(Element.FIRE);
        setup.rerollRoots();
        setup.lockTalentSlot(0);
        setup.rerollTalents();
        return new StartedSetup(meta, random, setup.startRun(registries));
    }

    private RunSession newRun(StartedSetup setup) {
        return new RunSession(
            "run-split-test",
            setup.initialState(),
            setup.meta(),
            setup.random(),
            deps.config(),
            deps.rewardPoolCatalog(),
            deps.abilityCatalog(),
            deps.floorEncounterPools(),
            Set.of(),
            deps.nodeContentGenerator(),
            RecoveryHealModifier.identity(),
            deps.rewardClaimHandler(),
            List.of()
        );
    }

    private static RunDependencies buildDependencies() {
        NonAbilityReward lotusElixir = new NonAbilityReward(
            "lotus_elixir",
            "Lotus Elixir",
            "Grants +5 Cultivation and +10 Max HP.",
            List.of(NonAbilityRewardEffect.addCultivation(5), NonAbilityRewardEffect.increaseMaxHp(10))
        );
        Map<Integer, List<NonCombatEncounterDefinition>> encounterPools = buildEncounterPools(7);
        NodeContentGenerator contentGen = (floor, node, rng) -> new NodeContent(
            node.id(),
            floor,
            node.category(),
            node.category().name().toLowerCase() + "-roll-" + rng.nextInt(1, 10_000),
            Map.of("floor", floor)
        );
        RunConfig runConfig = new RunConfig(
            7,
            new FloorMapGenerator.MapConfig(3, 3, 2, 2, 1, 2),
            Map.of(
                NodeCategory.COMBAT, 35,
                NodeCategory.ENCOUNTER, 30,
                NodeCategory.BOUNTY, 20,
                NodeCategory.RECOVERY, 15
            ),
            12,
            3,
            100,
            20,
            List.of(30, 80, 150, 240)
        );
        return new RunDependencies(
            runConfig,
            buildRewardPools(),
            buildAbilityCatalog(),
            encounterPools,
            contentGen,
            RecoveryHealModifier.identity(),
            new CatalogRewardClaimHandler(List.of(lotusElixir)),
            List.of()
        );
    }

    /** Advances one step using only the session's own RNG, so identical sessions stay in lockstep. */
    private static void playNextStepDeterministically(RunSession session) {
        while (session.canBreakthrough()) {
            session.breakthrough();
        }
        if (session.phase() == RunPhase.BETWEEN_NODES) {
            List<String> nextNodes = session.availableNextNodeIds();
            session.enterNode(nextNodes.get(session.random().nextInt(nextNodes.size())));
        }
        if (session.phase() == RunPhase.RESOLVING_NODE) {
            FloorMapGenerator.Node node = session.currentFloorMap().findNode(session.currentNodeId()).orElseThrow();
            if (node.category() == NodeCategory.ENCOUNTER && session.pendingTriggeredEnemyEncounterId().isEmpty()) {
                session.resolveEncounter(EncounterResolution.completedWithDeltas(-2, Map.of(Element.WOOD, 3), 4));
            } else {
                int postCombatHp = Math.max(1, (int) Math.ceil(session.maxHp() * 0.85));
                Set<String> finishers = session.abilityLoadout().owns("grow_strike") ? Set.of("grow_strike") : Set.of();
                session.resolveCombat(CombatResolution.victory(postCombatHp, finishers));
            }
        }
        if (session.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
            claimOrDeclineFirstOffer(session);
        }
    }

    private static void claimOrDeclineFirstOffer(RunSession session) {
        Reward pick = session.pendingRewardOffering().orElseThrow().choices().getFirst();
        if ("lotus_elixir".equals(pick.id())) {
            session.claimReward(pick.id());
            return;
        }
        Ability ability = buildAbilityCatalog().get(pick.id());
        if (ability == null) {
            session.declineRewards();
            return;
        }
        boolean active = ability.type() == AbilityType.ACTIVE;
        int size = active
            ? session.abilityLoadout().activeAbilities().size()
            : session.abilityLoadout().passiveAbilities().size();
        int cap = active ? session.abilityLoadout().activeCapacity() : session.abilityLoadout().passiveCapacity();
        if (size < cap) {
            session.claimReward(pick.id());
        } else if (cap > 0 && session.random().nextInt(2) == 0) {
            session.claimReward(pick.id(), size - 1);
        } else {
            session.declineRewards();
        }
    }

    private static ExecutableRunStartEffect runStartStarterCard(String id, String abilityId) {
        return new ExecutableRunStartEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void apply(RunInitializationContext context) {
                context.addActiveAbility(abilityId);
            }
        };
    }

    /** Consumes one roll so pre-run initialization advances RNG before map generation. */
    private static ExecutableRunStartEffect runStartRngConsumer(String id) {
        return new ExecutableRunStartEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void apply(RunInitializationContext context) {
                context.random().nextInt(0, 100);
            }
        };
    }
}

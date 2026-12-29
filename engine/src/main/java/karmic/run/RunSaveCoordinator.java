package karmic.run;

import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.WarningLog;
import karmic.meta.CompletedRunRecord;
import karmic.meta.InProgressRunRecord;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunHistory;
import karmic.meta.SaveDataSnapshot;
import karmic.meta.SaveDataStore;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Coordinates Slay-the-Spire-style node checkpoint persistence, run completion cleanup,
 * Title Screen "Continue Run" restoration, WarningLog diagnostics on incompatible saves,
 * and user-confirmed clearing of stale in-progress runs.
 */
public final class RunSaveCoordinator {
    private final SaveDataStore store;
    private final WarningLog warningLog;

    public RunSaveCoordinator(SaveDataStore store, WarningLog warningLog) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.warningLog = warningLog;
    }

    public RunSaveCoordinator(SaveDataStore store) {
        this(store, null);
    }

    public SaveDataStore store() {
        return store;
    }

    public static boolean hasContinuableRun(SaveDataSnapshot snapshot) {
        return snapshot != null && snapshot.inProgressRun() != null;
    }

    /**
     * Restores an active {@link RunSession} from {@code record}. If restoration fails due to stale or
     * incompatible save data, records a structured diagnostic to {@link WarningLog} (when configured)
     * before rethrowing {@link RunRestoreException}.
     */
    public RunSession restoreOrThrow(
        String saveSource,
        InProgressRunRecord record,
        MetaProgressionState metaProgression,
        RunDependencies dependencies
    ) throws IOException {
        Objects.requireNonNull(record, "record must not be null");
        Objects.requireNonNull(metaProgression, "metaProgression must not be null");
        Objects.requireNonNull(dependencies, "dependencies must not be null");
        String normalizedSource = (saveSource == null || saveSource.isBlank())
            ? "inProgressRun"
            : saveSource.trim();
        try {
            return RunSession.restore(
                record,
                metaProgression,
                dependencies.config(),
                dependencies.rewardPoolCatalog(),
                dependencies.abilityCatalog(),
                dependencies.floorEncounterPools(),
                dependencies.nodeContentGenerator(),
                dependencies.recoveryHealModifier(),
                dependencies.rewardClaimHandler(),
                dependencies.breakthroughEffects()
            );
        } catch (RunRestoreException ex) {
            if (warningLog != null) {
                warningLog.record(normalizedSource, ex.location(), ex.getMessage());
            }
            throw ex;
        }
    }

    /**
     * Attempts to continue the saved run in {@code snapshot} for the Title Screen "Continue Run" flow,
     * logging any {@link RunRestoreException} to {@link WarningLog} and returning a {@link ContinueRunResult.StaleRun}
     * result so the UI can prompt the player to clear the incompatible save.
     */
    public ContinueRunResult tryContinueRun(
        Path saveFile,
        SaveDataSnapshot snapshot,
        MetaProgressionState metaProgression,
        RunDependencies dependencies
    ) throws IOException {
        Objects.requireNonNull(snapshot, "snapshot must not be null");
        if (snapshot.inProgressRun() == null) {
            throw new IllegalStateException("Save snapshot does not contain an in-progress run");
        }
        String source = saveFile != null ? saveFile.toString() : "inProgressRun";
        try {
            RunSession restored = restoreOrThrow(
                source,
                snapshot.inProgressRun(),
                metaProgression,
                dependencies
            );
            return new ContinueRunResult.Restored(restored);
        } catch (RunRestoreException ex) {
            return new ContinueRunResult.StaleRun(snapshot.inProgressRun(), ex);
        }
    }

    /**
     * Persists a node-boundary checkpoint for an active {@link RunSession}.
     */
    public SaveDataSnapshot saveCheckpoint(
        Path saveFile,
        RunSession session,
        MetaProgressionState metaProgression,
        RunHistory history
    ) throws IOException {
        Objects.requireNonNull(saveFile, "saveFile must not be null");
        Objects.requireNonNull(session, "session must not be null");
        Objects.requireNonNull(metaProgression, "metaProgression must not be null");
        Objects.requireNonNull(history, "history must not be null");
        InProgressRunRecord inProgress = session.toInProgressRunRecord();
        SaveDataSnapshot snapshot = SaveDataSnapshot.fromState(metaProgression, inProgress, history);
        store.save(saveFile, snapshot);
        return snapshot;
    }

    /**
     * Records a completed (or voluntarily abandoned) {@link RunSession} into {@link RunHistory}
     * and atomically clears {@code inProgressRun} on disk.
     */
    public SaveDataSnapshot saveCompletedRun(
        Path saveFile,
        RunSession session,
        long completedAtEpochMillis,
        MetaProgressionState metaProgression,
        RunHistory history
    ) throws IOException {
        Objects.requireNonNull(saveFile, "saveFile must not be null");
        Objects.requireNonNull(session, "session must not be null");
        Objects.requireNonNull(metaProgression, "metaProgression must not be null");
        Objects.requireNonNull(history, "history must not be null");
        CompletedRunRecord completed = session.toCompletedRunRecord(completedAtEpochMillis);
        history.recordCompletedRun(completed);
        SaveDataSnapshot snapshot = SaveDataSnapshot.fromState(metaProgression, null, history);
        store.save(saveFile, snapshot);
        return snapshot;
    }

    /**
     * Clears a stale or unrestorable in-progress run after user confirmation, resetting
     * {@code metaProgression.setInRun(false)} without awarding end-of-run Karma or polluting {@link RunHistory}.
     */
    public SaveDataSnapshot clearStaleRun(
        Path saveFile,
        MetaProgressionState metaProgression,
        RunHistory history
    ) throws IOException {
        Objects.requireNonNull(saveFile, "saveFile must not be null");
        Objects.requireNonNull(metaProgression, "metaProgression must not be null");
        Objects.requireNonNull(history, "history must not be null");
        metaProgression.setInRun(false);
        SaveDataSnapshot cleared = SaveDataSnapshot.fromState(metaProgression, null, history);
        store.save(saveFile, cleared);
        return cleared;
    }

    public sealed interface ContinueRunResult
        permits ContinueRunResult.Restored, ContinueRunResult.StaleRun {

        record Restored(RunSession session) implements ContinueRunResult {
            public Restored {
                Objects.requireNonNull(session, "session must not be null");
            }
        }

        record StaleRun(InProgressRunRecord staleRecord, RunRestoreException error) implements ContinueRunResult {
            public StaleRun {
                Objects.requireNonNull(staleRecord, "staleRecord must not be null");
                Objects.requireNonNull(error, "error must not be null");
            }
        }
    }

    public record RunDependencies(
        RunConfig config,
        RewardPoolCatalog rewardPoolCatalog,
        Map<String, Ability> abilityCatalog,
        Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools,
        NodeContentGenerator nodeContentGenerator,
        RecoveryHealModifier recoveryHealModifier,
        RewardClaimHandler rewardClaimHandler,
        List<BreakthroughEffect> breakthroughEffects
    ) {
        public RunDependencies {
            Objects.requireNonNull(config, "config must not be null");
            Objects.requireNonNull(rewardPoolCatalog, "rewardPoolCatalog must not be null");
            abilityCatalog = Map.copyOf(Objects.requireNonNull(abilityCatalog, "abilityCatalog must not be null"));
            nodeContentGenerator = nodeContentGenerator == null
                ? NodeContentGenerator.deferredPlaceholder()
                : nodeContentGenerator;
            recoveryHealModifier = recoveryHealModifier == null
                ? RecoveryHealModifier.identity()
                : recoveryHealModifier;
            rewardClaimHandler = rewardClaimHandler == null
                ? RewardClaimHandler.noOp()
                : rewardClaimHandler;
            breakthroughEffects = breakthroughEffects == null
                ? List.of()
                : List.copyOf(breakthroughEffects);
        }

        public static RunDependencies minimal(
            RunConfig config,
            RewardPoolCatalog rewardPoolCatalog,
            Map<String, Ability> abilityCatalog
        ) {
            return new RunDependencies(
                config,
                rewardPoolCatalog,
                abilityCatalog,
                null,
                NodeContentGenerator.deferredPlaceholder(),
                RecoveryHealModifier.identity(),
                RewardClaimHandler.noOp(),
                List.of()
            );
        }

        public static RunDependencies withEncounterPools(
            RunConfig config,
            RewardPoolCatalog rewardPoolCatalog,
            Map<String, Ability> abilityCatalog,
            Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools
        ) {
            return new RunDependencies(
                config,
                rewardPoolCatalog,
                abilityCatalog,
                Objects.requireNonNull(floorEncounterPools, "floorEncounterPools must not be null"),
                NodeContentGenerator.deferredPlaceholder(),
                RecoveryHealModifier.identity(),
                RewardClaimHandler.noOp(),
                List.of()
            );
        }

        public static RunDependencies withPools(
            RunConfig config,
            RewardPoolCatalog rewardPoolCatalog,
            Map<String, Ability> abilityCatalog,
            Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools,
            Map<Integer, List<EnemyEncounterDefinition>> floorEnemyEncounterPools
        ) {
            return withPools(
                config,
                rewardPoolCatalog,
                abilityCatalog,
                floorEncounterPools,
                floorEnemyEncounterPools,
                Map.of()
            );
        }

        public static RunDependencies withPools(
            RunConfig config,
            RewardPoolCatalog rewardPoolCatalog,
            Map<String, Ability> abilityCatalog,
            Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools,
            Map<Integer, List<EnemyEncounterDefinition>> floorEnemyEncounterPools,
            Map<Integer, List<EnemyEncounterDefinition>> floorBossEncounterPools
        ) {
            return new RunDependencies(
                config,
                rewardPoolCatalog,
                abilityCatalog,
                Objects.requireNonNull(floorEncounterPools, "floorEncounterPools must not be null"),
                NodeContentGenerator.weightedCombatEncounters(
                    Objects.requireNonNull(floorEnemyEncounterPools, "floorEnemyEncounterPools must not be null"),
                    Objects.requireNonNull(floorBossEncounterPools, "floorBossEncounterPools must not be null")
                ),
                RecoveryHealModifier.identity(),
                RewardClaimHandler.noOp(),
                List.of()
            );
        }
    }
}

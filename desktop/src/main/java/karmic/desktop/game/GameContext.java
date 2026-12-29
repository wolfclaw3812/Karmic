package karmic.desktop.game;

import karmic.data.EngineDataBootstrap;
import karmic.desktop.settings.GameSettings;
import karmic.desktop.settings.LanguageResolver;
import karmic.desktop.settings.SettingsStore;
import karmic.desktop.ui.UiText;
import karmic.engine.GameRandom;
import karmic.localization.Localization;
import karmic.meta.CompletedRunRecord;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.PreRunConfig;
import karmic.meta.PreRunSetupSession;
import karmic.meta.RunHistory;
import karmic.meta.SaveDataSnapshot;
import karmic.meta.SaveDataStore;
import karmic.run.RunPhase;
import karmic.run.RunSaveCoordinator;
import karmic.run.RunSession;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Owns persistent player state (save profile, settings, run history) and the active run for all screens.
 * Saves live in {@code <projectRoot>/saves/} with {@code settings.json} beside {@code profile.json}.
 */
public final class GameContext {
    private final EngineDataBootstrap bootstrap;
    private final Path saveFile;
    private final SettingsStore settingsStore;
    private final RunSaveCoordinator coordinator;
    private final MetaProgressionState meta;
    private final RunHistory history;
    private SaveDataSnapshot loadedSnapshot;
    private GameSettings settings;
    private UiText text;
    private AbilityDescriber describer;
    private RunSession run;

    private GameContext(
        EngineDataBootstrap bootstrap,
        Path saveDirectory,
        SaveDataSnapshot snapshot,
        RunSaveCoordinator coordinator,
        SettingsStore settingsStore
    ) {
        this.bootstrap = bootstrap;
        this.saveFile = saveDirectory.resolve("profile.json");
        this.coordinator = coordinator;
        this.settingsStore = settingsStore;
        this.loadedSnapshot = snapshot;
        this.meta = snapshot == null
            ? new MetaProgressionState(bootstrap.upgradeTree())
            : snapshot.toMetaProgressionState(bootstrap.upgradeTree());
        this.history = snapshot == null ? new RunHistory() : snapshot.toRunHistory();
        this.settings = settingsStore.load();
        reloadText();
    }

    public static GameContext load(EngineDataBootstrap bootstrap, Path saveDirectory) throws IOException {
        Objects.requireNonNull(bootstrap, "bootstrap must not be null");
        RunSaveCoordinator coordinator = new RunSaveCoordinator(new SaveDataStore(), bootstrap.warningLog());
        Path saveFile = saveDirectory.resolve("profile.json");
        SaveDataSnapshot snapshot = coordinator.store().load(saveFile).orElse(null);
        return new GameContext(
            bootstrap, saveDirectory, snapshot, coordinator, new SettingsStore(saveDirectory.resolve("settings.json"))
        );
    }

    public EngineDataBootstrap bootstrap() {
        return bootstrap;
    }

    public MetaProgressionState meta() {
        return meta;
    }

    public RunHistory history() {
        return history;
    }

    public GameSettings settings() {
        return settings;
    }

    public UiText text() {
        return text;
    }

    public AbilityDescriber describer() {
        return describer;
    }

    public Optional<RunSession> run() {
        return Optional.ofNullable(run);
    }

    public RunSession requireRun() {
        if (run == null) {
            throw new IllegalStateException("No active run");
        }
        return run;
    }

    public Locale locale() {
        return LanguageResolver.resolve(settings.language, Locale.getDefault());
    }

    /** Persists new settings; returns true when the UI language changed. */
    public boolean applySettings(GameSettings updated) throws IOException {
        Locale before = locale();
        settings = updated.sanitized();
        settingsStore.save(settings);
        if (!before.equals(locale())) {
            reloadText();
            return true;
        }
        return false;
    }

    private void reloadText() {
        Locale locale = locale();
        try {
            Localization localization = bootstrap.loadLocalization(locale);
            text = new UiText(localization, locale);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        describer = new AbilityDescriber(text);
    }

    public boolean hasContinuableRun() {
        return run != null || RunSaveCoordinator.hasContinuableRun(loadedSnapshot);
    }

    /** Restores the saved run; clears it (without penalty) and returns empty when the save is stale. */
    public Optional<RunSession> continueRun() throws IOException {
        if (run != null) {
            return Optional.of(run);
        }
        if (!RunSaveCoordinator.hasContinuableRun(loadedSnapshot)) {
            return Optional.empty();
        }
        RunSaveCoordinator.ContinueRunResult result = coordinator.tryContinueRun(
            saveFile, loadedSnapshot, meta, bootstrap.runDependencies()
        );
        if (result instanceof RunSaveCoordinator.ContinueRunResult.Restored restored) {
            run = restored.session();
            return Optional.of(run);
        }
        loadedSnapshot = coordinator.clearStaleRun(saveFile, meta, history);
        return Optional.empty();
    }

    public PreRunSetupSession newPreRunSetup(long seed) {
        return new PreRunSetupSession(
            new GameRandom(seed),
            PreRunConfig.fromVariables(bootstrap.variables()),
            meta,
            bootstrap.talents().validEntries()
        );
    }

    public RunSession startRun(PreRunSetupSession setup) throws IOException {
        InitializedRunState initialState = setup.startRun(bootstrap.effectRegistries());
        run = bootstrap.createRunSession("run-" + UUID.randomUUID(), initialState, meta, setup.random());
        checkpoint();
        return run;
    }

    /** Saves meta progression plus the in-progress run (if any) at a node boundary. */
    public void checkpoint() throws IOException {
        if (run != null && run.phase() != RunPhase.COMPLETED) {
            loadedSnapshot = coordinator.saveCheckpoint(saveFile, run, meta, history);
        } else {
            saveProfile();
        }
    }

    public void saveProfile() throws IOException {
        SaveDataSnapshot snapshot = SaveDataSnapshot.fromState(
            meta,
            run != null && run.phase() != RunPhase.COMPLETED ? run.toInProgressRunRecord() : null,
            history
        );
        coordinator.store().save(saveFile, snapshot);
        loadedSnapshot = snapshot;
    }

    /** Records a finished (victory/defeat/abandoned) run into history and clears the active run. */
    public CompletedRunRecord completeRun() throws IOException {
        RunSession finished = requireRun();
        loadedSnapshot = coordinator.saveCompletedRun(saveFile, finished, System.currentTimeMillis(), meta, history);
        CompletedRunRecord record = history.allCompletedRuns().stream()
            .filter(completed -> completed.runId().equals(finished.runId()))
            .findFirst()
            .orElseThrow();
        run = null;
        return record;
    }

    /** Abandons the active (or saved) run; returns empty if the saved run was stale and simply cleared. */
    public Optional<CompletedRunRecord> abandonRun() throws IOException {
        if (run == null && continueRun().isEmpty()) {
            return Optional.empty();
        }
        requireRun().abandonRun();
        return Optional.of(completeRun());
    }

    public void setFavorite(String runId, boolean favorite) throws IOException {
        if (favorite) {
            history.favoriteRun(runId);
        } else {
            history.unfavoriteRun(runId);
        }
        saveProfile();
    }
}

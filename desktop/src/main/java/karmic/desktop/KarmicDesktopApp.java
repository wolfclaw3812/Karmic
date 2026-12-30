package karmic.desktop;

import com.badlogic.gdx.Game;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics;
import com.badlogic.gdx.utils.ScreenUtils;
import karmic.combat.CombatSession;
import karmic.data.EngineDataBootstrap;
import karmic.desktop.game.CombatSandboxConfig;
import karmic.desktop.game.GameContext;
import karmic.desktop.screens.CombatSandboxScreen;
import karmic.desktop.screens.CombatScreen;
import karmic.desktop.screens.HistoryScreen;
import karmic.desktop.screens.PreRunScreen;
import karmic.desktop.screens.RunScreen;
import karmic.desktop.screens.RunSummaryScreen;
import karmic.desktop.screens.TitleScreen;
import karmic.desktop.screens.UpgradeScreen;
import karmic.desktop.settings.GameSettings;
import karmic.desktop.ui.UiSkin;
import karmic.engine.EffectRegistries;
import karmic.meta.CompletedRunRecord;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/** libGDX entry point: bootstraps the engine, loads the save profile/settings, and navigates screens. */
public final class KarmicDesktopApp extends Game {
    private final Path projectRoot;
    private final int autoExitAfterFrames;
    private final boolean startInCombatSandbox;

    private EngineDataBootstrap bootstrap;
    private GameContext context;
    private UiSkin skin;
    private CombatSandboxConfig sandboxConfig;
    private int renderedFrames;

    public KarmicDesktopApp(Path projectRoot) {
        this(projectRoot, 0, false);
    }

    public KarmicDesktopApp(Path projectRoot, int autoExitAfterFrames) {
        this(projectRoot, autoExitAfterFrames, false);
    }

    public KarmicDesktopApp(Path projectRoot, int autoExitAfterFrames, boolean startInCombatSandbox) {
        this.projectRoot = Objects.requireNonNull(projectRoot, "projectRoot");
        if (autoExitAfterFrames < 0) {
            throw new IllegalArgumentException("autoExitAfterFrames must be >= 0");
        }
        this.autoExitAfterFrames = autoExitAfterFrames;
        this.startInCombatSandbox = startInCombatSandbox;
    }

    public static EffectRegistries.Definitions bootstrapDefinitions() {
        return EngineDataBootstrap.defaultDefinitions();
    }

    @Override
    public void create() {
        try {
            bootstrap = EngineDataBootstrap.start(projectRoot, bootstrapDefinitions(), Locale.ENGLISH);
            context = GameContext.load(bootstrap, projectRoot.resolve("saves"));
        } catch (IOException exception) {
            Gdx.app.error("Karmic", "Failed to bootstrap engine from " + projectRoot, exception);
            throw new IllegalStateException("Engine bootstrap failed", exception);
        }
        Gdx.app.log(
            "Karmic",
            "Engine bootstrap succeeded (total_floors=" + bootstrap.variables().requireInt("total_floors")
                + ", warning_log=" + bootstrap.warningLog().path() + ")"
        );
        skin = new UiSkin(projectRoot);
        Gdx.app.log("Karmic", "UI font: " + skin.fontSource());
        applyWindowSettings(context.settings());
        if (startInCombatSandbox) {
            showCombatSandbox();
        } else {
            showTitle();
        }
    }

    public GameContext context() {
        return context;
    }

    public UiSkin skin() {
        return skin;
    }

    public EngineDataBootstrap bootstrap() {
        return bootstrap;
    }

    public void applyWindowSettings(GameSettings settings) {
        if (Gdx.graphics == null) {
            return;
        }
        if (settings.windowMode == GameSettings.WindowMode.FULLSCREEN) {
            Graphics.DisplayMode mode = Gdx.graphics.getDisplayMode();
            Gdx.graphics.setFullscreenMode(mode);
        } else if (settings.windowMode == GameSettings.WindowMode.BORDERLESS) {
            Graphics.DisplayMode mode = Gdx.graphics.getDisplayMode();
            if (Gdx.graphics.isFullscreen()) {
                Gdx.graphics.setWindowedMode(mode.width, mode.height);
            }
            Gdx.graphics.setUndecorated(true);
            Gdx.graphics.setWindowedMode(mode.width, mode.height);
            if (Gdx.graphics instanceof Lwjgl3Graphics lwjgl3) {
                Graphics.Monitor monitor = Gdx.graphics.getMonitor();
                lwjgl3.getWindow().setPosition(monitor.virtualX, monitor.virtualY);
            }
        } else {
            Gdx.graphics.setUndecorated(false);
            if (Gdx.graphics.isFullscreen()
                || Gdx.graphics.getWidth() != settings.windowWidth
                || Gdx.graphics.getHeight() != settings.windowHeight) {
                Gdx.graphics.setWindowedMode(settings.windowWidth, settings.windowHeight);
            }
        }
    }

    private void switchTo(Screen next) {
        Screen previous = getScreen();
        setScreen(next);
        if (previous != null) {
            previous.dispose();
        }
    }

    public void showTitle() {
        switchTo(new TitleScreen(this));
    }

    public void showUpgrades() {
        switchTo(new UpgradeScreen(this));
    }

    public void showPreRun() {
        switchTo(new PreRunScreen(this));
    }

    public void showRun() {
        switchTo(new RunScreen(this));
    }

    public void showCombat(CombatSession combat) {
        switchTo(new CombatScreen(this, combat));
    }

    public void showCombatSandbox() {
        if (sandboxConfig == null) {
            sandboxConfig = CombatSandboxConfig.defaults(bootstrap);
        }
        switchTo(new CombatSandboxScreen(this, sandboxConfig));
    }

    public void showSandboxCombat(CombatSandboxConfig config) {
        this.sandboxConfig = Objects.requireNonNull(config, "config must not be null");
        CombatSession session = config.createCombatSession(bootstrap, System.nanoTime());
        switchTo(new CombatScreen(this, session, config));
    }

    public void showHistory() {
        switchTo(new HistoryScreen(this));
    }

    public void showSummary(CompletedRunRecord record) {
        switchTo(new RunSummaryScreen(this, record));
    }

    @Override
    public void render() {
        ScreenUtils.clear(UiSkin.BACKGROUND);
        super.render();
        renderedFrames++;
        if (autoExitAfterFrames > 0 && renderedFrames >= autoExitAfterFrames) {
            Gdx.app.exit();
        }
    }

    @Override
    public void dispose() {
        Screen current = getScreen();
        if (current != null) {
            current.dispose();
        }
        if (skin != null) {
            skin.dispose();
        }
        if (Gdx.app != null) {
            Gdx.app.log("Karmic", "Desktop client disposed");
        }
    }
}

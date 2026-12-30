package karmic.desktop;

import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import karmic.desktop.settings.GameSettings;
import karmic.desktop.settings.SettingsStore;

import java.nio.file.Files;
import java.nio.file.Path;

public final class DesktopLauncher {
    private static final String PROJECT_ROOT_PROPERTY = "karmic.projectRoot";
    private static final String SMOKE_TEST_FRAMES_PROPERTY = "karmic.smokeTestFrames";
    private static final String COMBAT_SANDBOX_PROPERTY = "karmic.combatSandbox";

    private DesktopLauncher() {}

    public static void main(String[] args) {
        Path projectRoot = resolveProjectRoot(args, Path.of("").toAbsolutePath().normalize());
        int autoExitFrames = resolveAutoExitFrames(args);
        boolean combatSandbox = resolveCombatSandbox(args);
        GameSettings settings = new SettingsStore(projectRoot.resolve("saves").resolve("settings.json")).load();

        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle(combatSandbox ? "Karmic — Combat Sandbox" : "Karmic");
        if (settings.windowMode == GameSettings.WindowMode.BORDERLESS) {
            Graphics.DisplayMode mode = Lwjgl3ApplicationConfiguration.getDisplayMode();
            config.setDecorated(false);
            config.setWindowedMode(mode.width, mode.height);
            config.setWindowPosition(0, 0);
        } else {
            config.setWindowedMode(settings.windowWidth, settings.windowHeight);
        }
        config.setResizable(true);
        config.setWindowSizeLimits(GameSettings.MIN_WIDTH, GameSettings.MIN_HEIGHT, -1, -1);
        config.useVsync(true);
        config.setForegroundFPS(60);

        new Lwjgl3Application(new KarmicDesktopApp(projectRoot, autoExitFrames, combatSandbox), config);
    }

    static Path resolveProjectRoot(String[] args, Path workingDirectory) {
        for (int i = 0; i < args.length; i++) {
            if ("--project-root".equals(args[i]) && i + 1 < args.length) {
                return Path.of(args[i + 1]).toAbsolutePath().normalize();
            }
        }
        String propertyRoot = System.getProperty(PROJECT_ROOT_PROPERTY);
        if (propertyRoot != null && !propertyRoot.isBlank()) {
            return Path.of(propertyRoot).toAbsolutePath().normalize();
        }
        Path current = workingDirectory.toAbsolutePath().normalize();
        if (hasEngineData(current)) {
            return current;
        }
        Path parent = current.getParent();
        if (parent != null && hasEngineData(parent)) {
            return parent;
        }
        return current;
    }

    static int resolveAutoExitFrames(String[] args) {
        for (int i = 0; i < args.length; i++) {
            if ("--smoke-test".equals(args[i])) {
                return 3;
            }
            if ("--auto-exit-frames".equals(args[i]) && i + 1 < args.length) {
                return parseNonNegativeInt(args[i + 1], "--auto-exit-frames");
            }
        }
        String propertyFrames = System.getProperty(SMOKE_TEST_FRAMES_PROPERTY);
        if (propertyFrames != null && !propertyFrames.isBlank()) {
            return parseNonNegativeInt(propertyFrames, SMOKE_TEST_FRAMES_PROPERTY);
        }
        return 0;
    }

    static boolean resolveCombatSandbox(String[] args) {
        for (String arg : args) {
            if ("--combat-sandbox".equals(arg) || "--sandbox".equals(arg)) {
                return true;
            }
        }
        return Boolean.parseBoolean(System.getProperty(COMBAT_SANDBOX_PROPERTY, "false"));
    }

    private static int parseNonNegativeInt(String value, String source) {
        int parsed = Integer.parseInt(value);
        if (parsed < 0) {
            throw new IllegalArgumentException(source + " must be >= 0");
        }
        return parsed;
    }

    private static boolean hasEngineData(Path directory) {
        return Files.isRegularFile(directory.resolve("data").resolve("variables.json"));
    }
}

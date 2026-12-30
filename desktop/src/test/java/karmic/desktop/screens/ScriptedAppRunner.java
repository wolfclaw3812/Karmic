package karmic.desktop.screens;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.utils.GdxRuntimeException;
import karmic.desktop.KarmicDesktopApp;
import org.junit.jupiter.api.Assumptions;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs a {@link KarmicDesktopApp} inside a hidden LWJGL3 window and executes scripted actions on given frames.
 */
final class ScriptedAppRunner {
    @FunctionalInterface
    interface FrameAction {
        void run(KarmicDesktopApp app) throws Exception;
    }

    private ScriptedAppRunner() {}

    static Path projectRoot() {
        return Files.isDirectory(Path.of("data"))
            ? Path.of("").toAbsolutePath().normalize()
            : Path.of("..").toAbsolutePath().normalize();
    }

    /** Copies live data into {@code tempRoot} so the app can write saves/logs without touching the repo. */
    static void prepareProjectRoot(Path tempRoot) throws Exception {
        Path src = projectRoot().resolve("data");
        Path dst = tempRoot.resolve("data");
        try (var stream = Files.walk(src)) {
            for (Path p : stream.toList()) {
                Path target = dst.resolve(src.relativize(p));
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(p, target);
                }
            }
        }
        Files.createDirectories(tempRoot.resolve("saves"));
    }

    /**
     * Runs the app until {@code exitFrame}. {@code onCreate} runs after {@code app.create()}; {@code frameActions}
     * run before the given frame renders. Any throwable from the app or the script fails the test.
     * Skips (rather than fails) when GLFW cannot initialize, e.g. on a display-less CI agent.
     */
    static void run(
        KarmicDesktopApp app,
        FrameAction onCreate,
        Map<Integer, FrameAction> frameActions,
        int exitFrame
    ) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("Karmic UI test");
        config.setWindowedMode(1280, 720);
        config.setInitialVisible(false);
        try {
            new Lwjgl3Application(new ApplicationAdapter() {
                int frame = 0;

                @Override
                public void create() {
                    try {
                        app.create();
                        onCreate.run(app);
                    } catch (Throwable t) {
                        failure.set(t);
                        Gdx.app.exit();
                    }
                }

                @Override
                public void render() {
                    try {
                        frame++;
                        FrameAction action = frameActions.get(frame);
                        if (action != null) {
                            action.run(app);
                        }
                        if (frame == exitFrame) {
                            Gdx.app.exit();
                            return;
                        }
                        app.render();
                    } catch (Throwable t) {
                        failure.set(t);
                        Gdx.app.exit();
                    }
                }

                @Override
                public void dispose() {
                    app.dispose();
                }
            }, config);
        } catch (GdxRuntimeException e) {
            Assumptions.abort("GLFW/OpenGL unavailable in this environment: " + e.getMessage());
        } finally {
            clearStaleGlfwErrorCallback();
        }
        if (failure.get() != null) {
            throw new AssertionError("Crash during scripted UI flow: " + failure.get(), failure.get());
        }
    }

    /**
     * libGDX's Lwjgl3Application.cleanup() frees its GLFW error callback without unregistering it from GLFW, so
     * the next Lwjgl3Application in the same JVM NPEs inside glfwSetErrorCallback while wrapping the stale
     * pointer. Unregister it via the raw native call (which does not wrap the previous pointer).
     */
    private static void clearStaleGlfwErrorCallback() {
        try {
            GLFW.nglfwSetErrorCallback(0L);
        } catch (Throwable ignored) {
            // GLFW natives never loaded; nothing to clear.
        }
    }

    static void clickButton(Stage stage, String text) {
        TextButton button = findButton(stage.getRoot(), text);
        if (button == null) {
            throw new IllegalStateException("Button not found: " + text);
        }
        Vector2 stagePos = button.localToStageCoordinates(new Vector2(button.getWidth() / 2f, button.getHeight() / 2f));
        Vector2 screenPos = stage.stageToScreenCoordinates(stagePos);
        stage.touchDown((int) screenPos.x, (int) screenPos.y, 0, Input.Buttons.LEFT);
        stage.touchUp((int) screenPos.x, (int) screenPos.y, 0, Input.Buttons.LEFT);
    }

    static void clickButton(KarmicDesktopApp app, String text) {
        clickButton(((BaseScreen) app.getScreen()).stage, text);
    }

    private static TextButton findButton(Group group, String text) {
        for (Actor child : group.getChildren()) {
            if (child instanceof TextButton btn && text.equals(btn.getText().toString())) {
                return btn;
            }
            if (child instanceof Group sub) {
                TextButton found = findButton(sub, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}

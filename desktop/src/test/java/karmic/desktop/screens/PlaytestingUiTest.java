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
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import karmic.data.EngineDataBootstrap;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.game.GameContext;
import karmic.meta.PreRunSetupSession;
import karmic.run.RunPhase;
import karmic.run.RunSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaytestingUiTest {
    @Test
    void startingRunWithLiveDataAndProfileSucceeds(@TempDir Path tempSaves) throws Exception {
        Path root = Files.isDirectory(Path.of("data")) ? Path.of("").toAbsolutePath() : Path.of("..").toAbsolutePath().normalize();
        EngineDataBootstrap boot = EngineDataBootstrap.start(root, KarmicDesktopApp.bootstrapDefinitions(), Locale.ENGLISH);
        GameContext ctx = GameContext.load(boot, tempSaves);
        PreRunSetupSession setup = ctx.newPreRunSetup(12345L);
        RunSession run = ctx.startRun(setup);
        assertEquals("floor-1-start", run.currentNodeId());
        assertEquals(RunPhase.RESOLVING_NODE, run.phase());
        assertEquals(4, run.revealedEncounter("floor-1-start").orElseThrow().id());
    }

    @Test
    void clickingConfirmOnPreRunScreenTransitionsToRunScreenWithoutCrashing(@TempDir Path tempRoot) throws Exception {
        Path root = Files.isDirectory(Path.of("data")) ? Path.of("").toAbsolutePath() : Path.of("..").toAbsolutePath().normalize();
        copyDir(root.resolve("data"), tempRoot.resolve("data"));
        Files.createDirectories(tempRoot.resolve("saves"));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("Confirm Repro");
        config.setWindowedMode(1280, 720);
        config.setInitialVisible(false);
        KarmicDesktopApp app = new KarmicDesktopApp(tempRoot);
        new Lwjgl3Application(new ApplicationAdapter() {
            int frame = 0;

            @Override
            public void create() {
                try {
                    app.create();
                    app.context().settings().skipAllDialogue = false;
                    app.showPreRun();
                } catch (Throwable t) {
                    failure.set(t);
                    Gdx.app.exit();
                }
            }

            @Override
            public void render() {
                try {
                    frame++;
                    if (frame == 2) {
                        clickButton(((BaseScreen) app.getScreen()).stage, "Begin Run");
                    } else if (frame == 4) {
                        clickButton(((BaseScreen) app.getScreen()).stage, "Confirm");
                    } else if (frame == 12) {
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
        if (failure.get() != null) {
            throw new AssertionError("Crash during Confirm flow: " + failure.get(), failure.get());
        }
        assertNull(failure.get());
    }

    @Test
    void combatSandboxScreenLaunchesFightAndReturnsToSetupWithoutCrashing(@TempDir Path tempRoot) throws Exception {
        Path root = Files.isDirectory(Path.of("data")) ? Path.of("").toAbsolutePath() : Path.of("..").toAbsolutePath().normalize();
        copyDir(root.resolve("data"), tempRoot.resolve("data"));
        Files.createDirectories(tempRoot.resolve("saves"));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("Sandbox Repro");
        config.setWindowedMode(1280, 720);
        config.setInitialVisible(false);
        KarmicDesktopApp app = new KarmicDesktopApp(tempRoot, 0, true);
        new Lwjgl3Application(new ApplicationAdapter() {
            int frame = 0;

            @Override
            public void create() {
                try {
                    app.create();
                    assertTrue(app.getScreen() instanceof CombatSandboxScreen);
                } catch (Throwable t) {
                    failure.set(t);
                    Gdx.app.exit();
                }
            }

            @Override
            public void render() {
                try {
                    frame++;
                    if (frame == 2) {
                        clickButton(((BaseScreen) app.getScreen()).stage, "3");
                    } else if (frame == 4) {
                        clickButton(((BaseScreen) app.getScreen()).stage, "Start Fight");
                    } else if (frame == 8) {
                        assertTrue(app.getScreen() instanceof CombatScreen);
                        clickButton(((BaseScreen) app.getScreen()).stage, "Setup");
                    } else if (frame == 11) {
                        assertTrue(app.getScreen() instanceof CombatSandboxScreen);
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
        if (failure.get() != null) {
            throw new AssertionError("Crash during Combat Sandbox flow: " + failure.get(), failure.get());
        }
        assertNull(failure.get());
    }

    private static void clickButton(Stage stage, String text) {
        TextButton button = findButton(stage.getRoot(), text);
        if (button == null) {
            throw new IllegalStateException("Button not found: " + text);
        }
        Vector2 stagePos = button.localToStageCoordinates(new Vector2(button.getWidth() / 2f, button.getHeight() / 2f));
        Vector2 screenPos = stage.stageToScreenCoordinates(stagePos);
        stage.touchDown((int) screenPos.x, (int) screenPos.y, 0, Input.Buttons.LEFT);
        stage.touchUp((int) screenPos.x, (int) screenPos.y, 0, Input.Buttons.LEFT);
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

    private static void copyDir(Path src, Path dst) throws Exception {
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
    }

    @Test
    void upgradeTreeLayerWithChildrenOnlyDoesNotSwallowTopBarBackButtonHits() {
        Group root = new Group();
        root.setSize(1920, 1080);

        Group treeArea = new Group();
        treeArea.setSize(1920, 1080);
        treeArea.setTouchable(Touchable.childrenOnly);
        Actor nodeBox = new Actor();
        nodeBox.setBounds(200, 200, 190, 84);
        treeArea.addActor(nodeBox);

        Group topBar = new Group();
        topBar.setBounds(0, 990, 1920, 90);
        Actor backButton = new Actor();
        backButton.setBounds(1710, 15, 180, 60);
        topBar.addActor(backButton);

        root.addActor(treeArea);
        root.addActor(topBar);

        assertSame(backButton, root.hit(1800, 1035, true));
        assertSame(nodeBox, root.hit(250, 240, true));
    }

    @Test
    void floorMapHorizontalSpacingProvidesClearGapBetweenNodes() {
        float horizontalGap = MapView.COLUMN_SPACING - MapView.NODE_WIDTH;
        assertTrue(
            horizontalGap >= 150f,
            "Expected horizontal gap between map nodes >= 150px, was " + horizontalGap
        );
    }
}

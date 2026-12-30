package karmic.desktop.screens;

import karmic.desktop.KarmicDesktopApp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static karmic.desktop.screens.ScriptedAppRunner.clickButton;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** Scripted click-through flows in a hidden LWJGL3 window; each test drives one user flow end to end. */
class ScreenFlowSmokeTest {
    @TempDir
    Path tempRoot;

    @Test
    void confirmingPreRunSetupTransitionsToRunScreenWithoutCrashing() throws Exception {
        ScriptedAppRunner.prepareProjectRoot(tempRoot);
        KarmicDesktopApp app = new KarmicDesktopApp(tempRoot);

        ScriptedAppRunner.run(
            app,
            created -> {
                created.context().settings().skipAllDialogue = false;
                created.showPreRun();
            },
            Map.of(
                2, a -> clickButton(a, "Begin Run"),
                4, a -> clickButton(a, "Confirm")
            ),
            12
        );
    }

    @Test
    void combatSandboxLaunchesFightAndReturnsToSetupWithoutCrashing() throws Exception {
        ScriptedAppRunner.prepareProjectRoot(tempRoot);
        KarmicDesktopApp app = new KarmicDesktopApp(tempRoot, 0, true);

        ScriptedAppRunner.run(
            app,
            created -> assertInstanceOf(CombatSandboxScreen.class, created.getScreen()),
            Map.of(
                2, a -> clickButton(a, "3"),
                4, a -> clickButton(a, "Start Fight"),
                8, a -> {
                    assertInstanceOf(CombatScreen.class, a.getScreen());
                    clickButton(a, "Setup");
                },
                11, a -> assertInstanceOf(CombatSandboxScreen.class, a.getScreen())
            ),
            11
        );
    }
}

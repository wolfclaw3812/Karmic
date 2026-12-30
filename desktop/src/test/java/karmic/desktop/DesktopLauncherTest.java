package karmic.desktop;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class DesktopLauncherTest {
    private static final Path PROJECT_ROOT = Path.of("").toAbsolutePath().normalize();

    @Test
    void resolvesProjectRootWhenLaunchedFromProjectRoot() {
        assertEquals(PROJECT_ROOT, DesktopLauncher.resolveProjectRoot(new String[0], PROJECT_ROOT));
    }

    @Test
    void resolvesProjectRootWhenLaunchedFromDesktopSubmodule() {
        assertEquals(PROJECT_ROOT, DesktopLauncher.resolveProjectRoot(new String[0], PROJECT_ROOT.resolve("desktop")));
    }

    @Test
    void autoExitIsDisabledWithoutFlags() {
        assertEquals(0, DesktopLauncher.resolveAutoExitFrames(new String[0]));
    }

    @Test
    void smokeTestFlagExitsAfterThreeFrames() {
        assertEquals(3, DesktopLauncher.resolveAutoExitFrames(new String[] {"--smoke-test"}));
    }

    @Test
    void autoExitFramesFlagUsesExplicitFrameCount() {
        assertEquals(5, DesktopLauncher.resolveAutoExitFrames(new String[] {"--auto-exit-frames", "5"}));
    }
}

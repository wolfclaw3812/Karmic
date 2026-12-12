package karmic.desktop;

import karmic.data.EngineDataBootstrap;
import karmic.engine.EffectRegistries;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class DesktopBootstrapTest {
    @Test
    void resolvesProjectRootFromRootAndSubmoduleDirectories() {
        Path root = Path.of("").toAbsolutePath().normalize();
        assertEquals(root, DesktopLauncher.resolveProjectRoot(new String[0], root));
        assertEquals(root, DesktopLauncher.resolveProjectRoot(new String[0], root.resolve("desktop")));
    }

    @Test
    void parsesSmokeTestExitFrameFlags() {
        assertEquals(0, DesktopLauncher.resolveAutoExitFrames(new String[0]));
        assertEquals(3, DesktopLauncher.resolveAutoExitFrames(new String[] {"--smoke-test"}));
        assertEquals(5, DesktopLauncher.resolveAutoExitFrames(new String[] {"--auto-exit-frames", "5"}));
    }

    @Test
    void desktopModuleBootstrapsHeadlessEngineWithExternalData(@TempDir Path tempRoot) throws IOException {
        Path sourceVariables = Path.of("data", "variables.json");
        Path dataDir = Files.createDirectories(tempRoot.resolve("data"));
        Files.createDirectories(dataDir.resolve("pools"));
        Files.copy(sourceVariables, dataDir.resolve("variables.json"));

        EngineDataBootstrap bootstrap = EngineDataBootstrap.start(
            tempRoot,
            EffectRegistries.Definitions.empty()
        );

        assertTrue(bootstrap.effectRegistries().isInitialized());
        assertEquals(7, bootstrap.variables().requireInt("total_floors"));
        assertTrue(Files.isRegularFile(tempRoot.resolve("logs").resolve("warnings.log")));
    }
}

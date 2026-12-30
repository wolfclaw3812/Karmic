package karmic.desktop.game;

import karmic.data.EngineDataBootstrap;
import karmic.desktop.KarmicDesktopApp;
import karmic.meta.PreRunSetupSession;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import karmic.run.RunPhase;
import karmic.run.RunSession;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Starting a run through {@link GameContext} against the live data tree with a fresh save profile. */
class GameContextRunStartTest {
    private static EngineDataBootstrap bootstrap;

    @TempDir
    Path tempSaves;

    private RunSession run;

    @BeforeAll
    static void loadLiveData() throws Exception {
        Path root = Files.isDirectory(Path.of("data"))
            ? Path.of("").toAbsolutePath()
            : Path.of("..").toAbsolutePath().normalize();
        bootstrap = EngineDataBootstrap.start(root, KarmicDesktopApp.bootstrapDefinitions(), Locale.ENGLISH);
    }

    @BeforeEach
    void startRunFromFreshProfile() throws Exception {
        GameContext ctx = GameContext.load(bootstrap, tempSaves);
        PreRunSetupSession setup = ctx.newPreRunSetup(12345L);
        run = ctx.startRun(setup);
    }

    @Test
    void runBeginsAtFloorOneStartNode() {
        assertEquals("floor-1-start", run.currentNodeId());
    }

    @Test
    void runBeginsResolvingTheStartNode() {
        assertEquals(RunPhase.RESOLVING_NODE, run.phase());
    }

    @Test
    void startNodeRevealsTheDominantWeightFloorOneEncounter() {
        // The authored opening encounter is given an overwhelming weight so it is effectively always rolled first.
        NonCombatEncounterDefinition opening = bootstrap.validNonCombatEncounterPools().get(1).stream()
            .max(Comparator.comparingInt(NonCombatEncounterDefinition::weight))
            .orElseThrow();

        assertEquals(opening.id(), run.revealedEncounter("floor-1-start").orElseThrow().id());
    }
}

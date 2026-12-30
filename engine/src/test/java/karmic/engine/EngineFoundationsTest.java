package karmic.engine;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class EngineFoundationsTest {
    private static final int SEQUENCE_LENGTH = 50;

    public static void main(String[] args) throws IOException {
        EngineFoundationsTest test = new EngineFoundationsTest();
        test.matchingSeedsReproduceRandomChoices();
        test.fromStateResumesStreamAtSavedPosition();
        test.copyReproducesExactStreamState();
        test.restoredStreamMatchesUninterruptedSameSeedStream();
        test.modifierZonesFloorOnlyTheFinalValue();
        test.neutralModifierZonesFloorTheFinalValue();
        test.modifierZonesClampNegativeFinalValuesToZero();
        test.nonFiniteModifierIsReplacedWithFallbackMaximum();
        test.nonFiniteModifierCorrectionIsLogged();
        test.warningLogClearsPreviousDiagnosticsOnStartup();
        test.warningLogRecordsSourceLocationAndMessage();
    }

    @Test
    void matchingSeedsReproduceRandomChoices() {
        GameRandom first = new GameRandom(42);
        GameRandom second = new GameRandom(42);
        for (int i = 0; i < SEQUENCE_LENGTH; i++) {
            check(first.nextInt(0, 1000) == second.nextInt(0, 1000),
                "matching seeds must reproduce random choices");
        }
    }

    @Test
    void fromStateResumesStreamAtSavedPosition() {
        GameRandom original = advancedRandom();
        GameRandom restored = GameRandom.fromState(original.seed(), original.state());
        for (int i = 0; i < SEQUENCE_LENGTH; i++) {
            check(restored.nextInt(-5000, 5000) == original.nextInt(-5000, 5000),
                "fromState must reproduce bounded int sequence");
            check(restored.nextLong(1_000_000_000_000L) == original.nextLong(1_000_000_000_000L),
                "fromState must reproduce bounded long sequence");
            check(Double.compare(restored.nextDouble(), original.nextDouble()) == 0,
                "fromState must reproduce double sequence");
        }
    }

    @Test
    void copyReproducesExactStreamState() {
        GameRandom original = advancedRandom();
        GameRandom copied = original.copy();
        for (int i = 0; i < SEQUENCE_LENGTH; i++) {
            check(sameDraw(original, copied), "copy must reproduce exact stream state");
        }
    }

    @Test
    void restoredStreamMatchesUninterruptedSameSeedStream() {
        GameRandom original = advancedRandom();
        GameRandom restored = GameRandom.fromState(original.seed(), original.state());
        GameRandom uninterrupted = advancedRandom();
        for (int i = 0; i < SEQUENCE_LENGTH; i++) {
            check(sameDraw(uninterrupted, restored), "uninterrupted stream must match restored stream");
        }
    }

    private static GameRandom advancedRandom() {
        GameRandom random = new GameRandom(42);
        for (int i = 0; i < SEQUENCE_LENGTH; i++) {
            random.nextInt(0, 1000);
        }
        return random;
    }

    private static boolean sameDraw(GameRandom expected, GameRandom actual) {
        return actual.nextInt(-5000, 5000) == expected.nextInt(-5000, 5000)
            && actual.nextLong(1_000_000_000_000L) == expected.nextLong(1_000_000_000_000L)
            && Double.compare(actual.nextDouble(), expected.nextDouble()) == 0;
    }

    @Test
    void modifierZonesFloorOnlyTheFinalValue() {
        ModifierZones zones = new ModifierZones(2, 1.5, 1, 1.2, 1.4, 0);
        check(zones.resolve(5) == 19, "modifier math must floor only the final value");
    }

    @Test
    void neutralModifierZonesFloorTheFinalValue() {
        check(ModifierZones.neutral().resolve(5.9) == 5, "neutral zones must preserve final-step floor");
    }

    @Test
    void modifierZonesClampNegativeFinalValuesToZero() {
        check(new ModifierZones(0, 1, 0, 1, 1, -8).resolve(5) == 0,
            "final values must not be negative");
    }

    @Test
    void nonFiniteModifierIsReplacedWithFallbackMaximum() throws IOException {
        withTempDirectory("karmic-modifier-fallback", directory -> {
            WarningLog log = new WarningLog(directory.resolve("warnings.log"));
            double resolved = nonFiniteBaseMultZones().resolve(2, log, "runtime", "attack");
            check(resolved == 2.0 * Integer.MAX_VALUE,
                "non-finite modifier inputs must be replaced with their fallback maximum");
        });
    }

    @Test
    void nonFiniteModifierCorrectionIsLogged() throws IOException {
        withTempDirectory("karmic-modifier-log", directory -> {
            WarningLog log = new WarningLog(directory.resolve("warnings.log"));
            nonFiniteBaseMultZones().resolve(2, log, "runtime", "attack");
            check(Files.readString(log.path()).contains("attack.baseMult: non-finite value replaced with 2147483647"),
                "runtime numeric corrections must be logged");
        });
    }

    private static ModifierZones nonFiniteBaseMultZones() {
        return new ModifierZones(0, Double.NaN, 0, 1, 1, 0);
    }

    @Test
    void warningLogClearsPreviousDiagnosticsOnStartup() throws IOException {
        withTempDirectory("karmic-warning-log-reset", directory -> {
            Path logPath = existingLogWithStaleContent(directory);
            new WarningLog(logPath);
            check(Files.readString(logPath).isEmpty(), "startup must clear previous diagnostics");
        });
    }

    @Test
    void warningLogRecordsSourceLocationAndMessage() throws IOException {
        withTempDirectory("karmic-warning-log-record", directory -> {
            Path logPath = existingLogWithStaleContent(directory);
            WarningLog log = new WarningLog(logPath);
            log.record("data/talents.json", "entries[2]", "unknown effect id");
            check(Files.readString(logPath).contains(
                "data/talents.json:entries[2]: unknown effect id"),
                "diagnostics must include their source, location, and message");
        });
    }

    private static Path existingLogWithStaleContent(Path directory) throws IOException {
        Path logPath = directory.resolve("logs").resolve("warnings.log");
        Files.createDirectories(logPath.getParent());
        Files.writeString(logPath, "old launch data");
        return logPath;
    }

    private static void withTempDirectory(String prefix, TempDirectoryAction action) throws IOException {
        Path directory = Files.createTempDirectory(prefix);
        try {
            action.run(directory);
        } finally {
            deleteTree(directory);
        }
    }

    @FunctionalInterface
    private interface TempDirectoryAction {
        void run(Path directory) throws IOException;
    }

    private static void deleteTree(Path directory) throws IOException {
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}

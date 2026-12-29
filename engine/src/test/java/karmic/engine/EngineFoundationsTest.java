package karmic.engine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class EngineFoundationsTest {
    public static void main(String[] args) throws IOException {
        seededRandomReproducesChoices();
        modifierZonesRoundOnlyAtTheFinalStep();
        nonFiniteModifiersAreLoggedAndCorrected();
        warningLogResetsAndRecordsLocations();
    }

    private static void seededRandomReproducesChoices() {
        GameRandom first = new GameRandom(42);
        GameRandom second = new GameRandom(42);
        for (int i = 0; i < 50; i++) {
            check(first.nextInt(0, 1000) == second.nextInt(0, 1000),
                "matching seeds must reproduce random choices");
        }
        GameRandom restored = GameRandom.fromState(first.seed(), first.state());
        GameRandom copied = first.copy();
        for (int i = 0; i < 50; i++) {
            int expectedInt = first.nextInt(-5000, 5000);
            long expectedLong = first.nextLong(1_000_000_000_000L);
            double expectedDouble = first.nextDouble();
            check(restored.nextInt(-5000, 5000) == expectedInt,
                "fromState must reproduce bounded int sequence");
            check(restored.nextLong(1_000_000_000_000L) == expectedLong,
                "fromState must reproduce bounded long sequence");
            check(Double.compare(restored.nextDouble(), expectedDouble) == 0,
                "fromState must reproduce double sequence");
            check(copied.nextInt(-5000, 5000) == expectedInt
                    && copied.nextLong(1_000_000_000_000L) == expectedLong
                    && Double.compare(copied.nextDouble(), expectedDouble) == 0,
                "copy must reproduce exact stream state");
            check(second.nextInt(-5000, 5000) == expectedInt
                    && second.nextLong(1_000_000_000_000L) == expectedLong
                    && Double.compare(second.nextDouble(), expectedDouble) == 0,
                "uninterrupted stream must match restored stream");
        }
    }

    private static void modifierZonesRoundOnlyAtTheFinalStep() {
        ModifierZones zones = new ModifierZones(2, 1.5, 1, 1.2, 1.4, 0);
        check(zones.resolve(5) == 19, "modifier math must floor only the final value");
        check(ModifierZones.neutral().resolve(5.9) == 5, "neutral zones must preserve final-step floor");
        check(new ModifierZones(0, 1, 0, 1, 1, -8).resolve(5) == 0,
            "final values must not be negative");
    }

    private static void nonFiniteModifiersAreLoggedAndCorrected() throws IOException {
        Path directory = Files.createTempDirectory("karmic-modifier-log");
        try {
            WarningLog log = new WarningLog(directory.resolve("warnings.log"));
            ModifierZones zones = new ModifierZones(0, Double.NaN, 0, 1, 1, 0);
            double resolved = zones.resolve(2, log, "runtime", "attack");
            check(resolved == 2.0 * Integer.MAX_VALUE,
                "non-finite modifier inputs must be replaced with their fallback maximum");
            check(Files.readString(log.path()).contains("attack.baseMult: non-finite value replaced with 2147483647"),
                "runtime numeric corrections must be logged");
        } finally {
            deleteTree(directory);
        }
    }

    private static void warningLogResetsAndRecordsLocations() throws IOException {
        Path directory = Files.createTempDirectory("karmic-warning-log");
        Path logPath = directory.resolve("logs").resolve("warnings.log");
        try {
            Files.createDirectories(logPath.getParent());
            Files.writeString(logPath, "old launch data");
            WarningLog log = new WarningLog(logPath);
            check(Files.readString(logPath).isEmpty(), "startup must clear previous diagnostics");
            log.record("data/talents.json", "entries[2]", "unknown effect id");
            check(Files.readString(logPath).contains(
                "data/talents.json:entries[2]: unknown effect id"),
                "diagnostics must include their source, location, and message");
        } finally {
            deleteTree(directory);
        }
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

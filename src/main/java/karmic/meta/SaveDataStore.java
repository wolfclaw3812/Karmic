package karmic.meta;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;

public final class SaveDataStore {
    private final ObjectMapper mapper;

    public SaveDataStore() {
        this.mapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    public void save(Path filePath, SaveDataSnapshot snapshot) throws IOException {
        Objects.requireNonNull(filePath, "filePath must not be null");
        Objects.requireNonNull(snapshot, "snapshot must not be null");
        Path normalized = filePath.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        // Enforce run history cap before writing so persisted files stay clean.
        RunHistory normalizedHistory = snapshot.toRunHistory();
        SaveDataSnapshot normalizedSnapshot = new SaveDataSnapshot(
            snapshot.schemaVersion(),
            snapshot.karmaPoints(),
            snapshot.destinyPoints(),
            snapshot.ownedUpgradeIds(),
            snapshot.difficultyModifiersUnlocked(),
            snapshot.activeDifficultyModifierIds(),
            snapshot.inProgressRun(),
            normalizedHistory.recentNonFavoritedRuns(),
            normalizedHistory.favoritedRuns()
        );

        Path tempFile = Files.createTempFile(parent != null ? parent : Path.of("."), "karmic-save-", ".tmp");
        try {
            mapper.writeValue(tempFile.toFile(), normalizedSnapshot);
            try {
                Files.move(tempFile, normalized, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tempFile, normalized, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(tempFile);
            throw exception;
        }
    }

    public Optional<SaveDataSnapshot> load(Path filePath) throws IOException {
        Objects.requireNonNull(filePath, "filePath must not be null");
        if (!Files.exists(filePath)) {
            return Optional.empty();
        }
        SaveDataSnapshot loaded = mapper.readValue(filePath.toFile(), SaveDataSnapshot.class);
        RunHistory normalizedHistory = loaded.toRunHistory();
        return Optional.of(new SaveDataSnapshot(
            loaded.schemaVersion(),
            loaded.karmaPoints(),
            loaded.destinyPoints(),
            loaded.ownedUpgradeIds(),
            loaded.difficultyModifiersUnlocked(),
            loaded.activeDifficultyModifierIds(),
            loaded.inProgressRun(),
            normalizedHistory.recentNonFavoritedRuns(),
            normalizedHistory.favoritedRuns()
        ));
    }
}

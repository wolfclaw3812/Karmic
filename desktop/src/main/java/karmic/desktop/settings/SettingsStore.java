package karmic.desktop.settings;

import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonWriter;
import com.badlogic.gdx.utils.SerializationException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

/** Loads and saves {@link GameSettings} as JSON; missing or unreadable files fall back to defaults. */
public final class SettingsStore {
    private final Path file;
    private final Json json;

    public SettingsStore(Path file) {
        this.file = Objects.requireNonNull(file, "file must not be null");
        this.json = new Json(JsonWriter.OutputType.json);
        this.json.setIgnoreUnknownFields(true);
        this.json.setUsePrototypes(false);
    }

    public Path file() {
        return file;
    }

    public GameSettings load() {
        if (!Files.isRegularFile(file)) {
            return new GameSettings();
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            GameSettings loaded = json.fromJson(GameSettings.class, text);
            return loaded == null ? new GameSettings() : loaded.sanitized();
        } catch (IOException | SerializationException | IllegalArgumentException exception) {
            return new GameSettings();
        }
    }

    public void save(GameSettings settings) throws IOException {
        Objects.requireNonNull(settings, "settings must not be null");
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, json.prettyPrint(settings.sanitized()), StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}

package karmic.engine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class WarningLog {
    private final Path path;

    public WarningLog(Path path) throws IOException {
        this.path = path;
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(
            path,
            "",
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE
        );
    }

    public Path path() {
        return path;
    }

    public synchronized void record(String source, String location, String message) throws IOException {
        StringBuilder entry = new StringBuilder(source);
        if (location != null && !location.isBlank()) {
            entry.append(':').append(location);
        }
        entry.append(": ").append(message).append(System.lineSeparator());
        Files.writeString(
            path,
            entry.toString(),
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
            StandardOpenOption.WRITE
        );
    }
}

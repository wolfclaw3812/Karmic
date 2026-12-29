package karmic.run;

import java.util.Objects;

/**
 * Thrown when an {@link karmic.meta.InProgressRunRecord} cannot be safely restored into a
 * {@link RunSession} because saved identifiers, map topology, or phase invariants no longer match
 * the active game data or rules.
 */
public final class RunRestoreException extends RuntimeException {
    private final String location;

    public RunRestoreException(String location, String message) {
        super(Objects.requireNonNull(message, "message must not be null"));
        this.location = normalizeLocation(location);
    }

    public RunRestoreException(String location, String message, Throwable cause) {
        super(Objects.requireNonNull(message, "message must not be null"), cause);
        this.location = normalizeLocation(location);
    }

    public String location() {
        return location;
    }

    private static String normalizeLocation(String location) {
        return (location == null || location.isBlank()) ? "inProgressRun" : location.trim();
    }
}

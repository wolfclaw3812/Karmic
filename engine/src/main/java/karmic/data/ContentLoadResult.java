package karmic.data;

import java.util.List;

public record ContentLoadResult<T>(List<T> validEntries, List<InvalidContent> invalidEntries) {
    public ContentLoadResult {
        validEntries = List.copyOf(validEntries);
        invalidEntries = List.copyOf(invalidEntries);
    }

    public record InvalidContent(String source, String location, String id, String diagnostic) {}
}

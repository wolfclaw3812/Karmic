package karmic.desktop.ui;

import java.util.Collection;
import java.util.List;

/** Tooltip content: a title, body lines, and keyword IDs whose definitions show in a side panel. */
public record Tip(String title, List<String> lines, Collection<String> keywords) {
    public Tip {
        lines = lines == null ? List.of() : List.copyOf(lines);
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
    }

    public static Tip of(String title, String... lines) {
        return new Tip(title, List.of(lines), List.of());
    }
}

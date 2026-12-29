package karmic.desktop.ui;

import karmic.localization.Localization;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Convenience wrapper over {@link Localization} for UI code (no checked exceptions, positional args). */
public final class UiText {
    private final Localization localization;
    private final Locale locale;
    private final Map<String, String> cache = new HashMap<>();

    public UiText(Localization localization, Locale locale) {
        this.localization = Objects.requireNonNull(localization, "localization must not be null");
        this.locale = Objects.requireNonNull(locale, "locale must not be null");
    }

    public Locale locale() {
        return locale;
    }

    /** Resolves a plain message; results are cached so missing-translation warnings log once per key. */
    public String t(String key) {
        String cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        String resolved;
        try {
            resolved = localization.text(key);
        } catch (IOException | RuntimeException exception) {
            resolved = key;
        }
        cache.put(key, resolved);
        return resolved;
    }

    /** Formats {@code key} with alternating name/value pairs, e.g. {@code f("ui.cost", "amount", 3)}. */
    public String f(String key, Object... namesAndValues) {
        if (namesAndValues.length % 2 != 0) {
            throw new IllegalArgumentException("Expected name/value pairs");
        }
        Map<String, Object> args = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            args.put(String.valueOf(namesAndValues[i]), namesAndValues[i + 1]);
        }
        try {
            return localization.format(key, args);
        } catch (IOException | RuntimeException exception) {
            return key;
        }
    }

    public String abilityName(String abilityId) {
        return t(Localization.abilityNameKey(abilityId));
    }

    public String talentName(String talentId) {
        return t(Localization.talentNameKey(talentId));
    }

    public String enemyName(int enemyId) {
        return t(Localization.enemyNameKey(enemyId));
    }

    public String element(Enum<?> element) {
        return t("element." + element.name().toLowerCase(Locale.ROOT));
    }

    public String floorName(int floor) {
        return t("floor." + floor + ".name");
    }

    /** Display name for a status or lingering effect keyword; falls back to the raw ID. */
    public String keywordName(String keywordId) {
        String key = "keyword." + keywordId + ".name";
        return localization.hasKey(key) ? t(key) : keywordId;
    }

    public String keywordDescription(String keywordId) {
        String key = "keyword." + keywordId + ".desc";
        return localization.hasKey(key) ? t(key) : "";
    }

    public boolean has(String key) {
        return localization.hasKey(key);
    }
}

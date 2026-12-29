package karmic.desktop.settings;

import java.util.List;
import java.util.Locale;

/** Chooses the UI language: explicit setting, else the system language, else English. */
public final class LanguageResolver {
    public static final List<String> SUPPORTED = List.of("en", "zh");
    public static final String FALLBACK = "en";

    private LanguageResolver() {}

    public static Locale resolve(String setting, Locale systemLocale) {
        String requested = setting == null || setting.isBlank() || GameSettings.SYSTEM_LANGUAGE.equals(setting)
            ? (systemLocale == null ? FALLBACK : systemLocale.getLanguage())
            : setting;
        String language = requested.toLowerCase(Locale.ROOT);
        return Locale.forLanguageTag(SUPPORTED.contains(language) ? language : FALLBACK);
    }
}

package karmic.desktop.game;

import karmic.desktop.settings.LanguageResolver;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LanguageResolverTest {
    @Test
    void systemSettingUsesSupportedSystemLanguage() {
        assertEquals("zh", LanguageResolver.resolve("system", Locale.SIMPLIFIED_CHINESE).getLanguage());
    }

    @Test
    void systemSettingFallsBackToEnglishForUnsupportedSystemLanguage() {
        assertEquals("en", LanguageResolver.resolve("system", Locale.JAPANESE).getLanguage());
    }

    @Test
    void explicitSettingOverridesSystemLanguage() {
        assertEquals("en", LanguageResolver.resolve("en", Locale.SIMPLIFIED_CHINESE).getLanguage());
    }

    @Test
    void unsupportedExplicitSettingFallsBackToEnglish() {
        assertEquals("en", LanguageResolver.resolve("fr", Locale.SIMPLIFIED_CHINESE).getLanguage());
    }
}

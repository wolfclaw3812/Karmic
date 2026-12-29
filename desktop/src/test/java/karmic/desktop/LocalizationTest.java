package karmic.desktop;

import karmic.combat.BuiltInCombatEffects;
import karmic.combat.EnemyTemplateLoader;
import karmic.data.ContentLoader;
import karmic.data.DataLoadException;
import karmic.engine.EffectRegistries;
import karmic.engine.WarningLog;
import karmic.localization.Localization;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalizationTest {
    @TempDir
    Path directory;

    @Test
    void resolvesUtf8TranslationsAndValidatesMissingKeys() throws IOException {
        write("en.json", """
            {"ui.title":"Title", "ui.exit":"Exit", "ui.quote":"This ''works''"}
            """);
        write("fr.json", """
            {"enemy.1.name":"Épéiste {d'élite}", "ui.title":"Écran", "unknown.key":"Inconnu"}
            """);
        WarningLog warnings = warnings();
        Localization texts = Localization.load(directory, Locale.FRENCH,
            Map.of("enemy.1.name", "Swordsman", "ability.basic_attack.name", "Basic Attack"), warnings);

        assertEquals("Épéiste {d'élite}", texts.text(Localization.enemyNameKey(1)));
        assertEquals("Épéiste {d'élite}", texts.format(Localization.enemyNameKey(1), Map.of()));
        assertEquals("Écran", texts.text("ui.title"));
        assertEquals("Basic Attack", texts.text(Localization.abilityNameKey("basic_attack")));
        assertEquals("This 'works'", texts.text("ui.quote"));
        assertEquals("unknown.key", texts.text("unknown.key"));
        texts.validateTranslations();

        String log = Files.readString(warnings.path(), StandardCharsets.UTF_8);
        assertTrue(log.contains("ability.basic_attack.name: missing translation"));
        assertTrue(log.contains("ui.exit: missing translation"));
        assertTrue(log.contains("unknown.key: missing English source text"));
        assertFalse(log.contains("enemy.1.name: missing translation"));
    }

    @Test
    void usesOnlyExactLocaleThenEnglish() throws IOException {
        write("en.json", """
            {"ui.title":"Title", "ui.greeting":"Hello {name}"}
            """);
        write("fr.json", """
            {"ui.title":"Titre", "ui.greeting":"Bonjour {name}"}
            """);
        WarningLog warnings = warnings();
        Localization regional = Localization.load(directory, Locale.CANADA_FRENCH, Map.of(), warnings);
        assertEquals("Title", regional.text("ui.title"));
        assertEquals("Hello Ada", regional.format("ui.greeting", Map.of("name", "Ada")));
        assertTrue(Files.readString(warnings.path()).contains("fr-CA.json:ui.title"));

        write("fr-CA.json", """
            {"ui.title":"Accueil"}
            """);
        Localization exact = Localization.load(directory, Locale.CANADA_FRENCH, Map.of(), warnings);
        assertEquals("Accueil", exact.text("ui.title"));
        assertEquals("Hello Ada", exact.format("ui.greeting", Map.of("name", "Ada")));
    }

    @Test
    void formatsLocaleSensitivePluralMessagesAndSurfacesMissingArguments() throws IOException {
        write("en.json", """
            {"ui.items":"{count, plural, one {# item} other {# items}}"}
            """);
        write("ru.json", """
            {"ui.items":"{count, plural, one {# предмет} few {# предмета} many {# предметов} other {# предмета}}"}
            """);
        WarningLog warnings = warnings();
        Localization russian = Localization.load(directory, Locale.forLanguageTag("ru"), Map.of(), warnings);
        assertEquals("1 предмет", russian.format("ui.items", Map.of("count", 1)));
        assertEquals("2 предмета", russian.format("ui.items", Map.of("count", 2)));
        assertEquals("5 предметов", russian.format("ui.items", Map.of("count", 5)));
        assertThrows(IllegalArgumentException.class, () -> russian.format("ui.items", Map.of()));
        assertTrue(Files.readString(warnings.path()).contains("message formatting failed"));

        Localization fallback = Localization.load(directory, Locale.FRENCH, Map.of(), warnings);
        assertEquals("0 items", fallback.format("ui.items", Map.of("count", 0)));
    }

    @Test
    void rejectsMalformedOrConflictingCatalogsAndReportsFailures() throws IOException {
        write("en.json", "{}");
        WarningLog warnings = warnings();
        for (String invalid : new String[] {
            "{\"key\":\"one\",\"key\":\"two\"}",
            "{\"key\":3}",
            "{\"key\":\"{count, plural, one {one}}\"}",
            "{} {}"
        }) {
            write("fr.json", invalid);
            assertThrows(DataLoadException.class,
                () -> Localization.load(directory, Locale.FRENCH, Map.of(), warnings));
        }
        write("en.json", "{\"enemy.1.name\":\"Duplicate\"}");
        assertThrows(IllegalArgumentException.class,
            () -> Localization.load(directory, Locale.ENGLISH, Map.of("enemy.1.name", "Original"), warnings));
        Files.delete(directory.resolve("en.json"));
        assertThrows(DataLoadException.class,
            () -> Localization.load(directory, Locale.FRENCH, Map.of(), warnings));
        String log = Files.readString(warnings.path());
        assertTrue(log.contains("invalid ICU message"));
        assertTrue(log.contains("localization catalog is missing"));
    }

    @Test
    void localizesRealContentWithoutMutatingGameplayModels() throws IOException {
        write("en.json", "{}");
        write("fr.json", """
            {"enemy.1.name":"Malchanceux", "ability.basic_1_attack.name":"Attaque simple"}
            """);
        WarningLog warnings = warnings();
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        var abilities = new ContentLoader(warnings)
            .loadAbilities(Path.of("data", "abilities.json"), registries.ability()).validEntries();
        var enemy = new EnemyTemplateLoader(warnings)
            .loadEnemies(Path.of("data", "enemies.json"), abilities).validEntries().get(0);
        var ability = abilities.stream().filter(item -> item.id().equals("basic_1_attack")).findFirst().orElseThrow();
        Localization texts = Localization.load(directory, Locale.FRENCH,
            Localization.contentNames(List.of(enemy), abilities, List.of()), warnings);

        assertEquals("Malchanceux", texts.text(Localization.enemyNameKey(enemy.enemyId())));
        assertEquals("Attaque simple", texts.text(Localization.abilityNameKey(ability.id())));
        assertEquals(1, enemy.enemyId());
        assertEquals("Unlucky Fool", enemy.name());
        assertEquals("basic_1_attack", ability.id());
        assertEquals("Basic Attack", ability.name());
        assertEquals(20, enemy.maxHp());
    }

    private WarningLog warnings() throws IOException {
        return new WarningLog(directory.resolve("warnings.log"));
    }

    private void write(String file, String text) throws IOException {
        Files.writeString(directory.resolve(file), text, StandardCharsets.UTF_8);
    }
}

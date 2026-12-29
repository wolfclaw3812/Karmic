package karmic.localization;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ibm.icu.text.MessageFormat;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.data.DataLoadException;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.WarningLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Resolves presentation text without changing content IDs or game state.
 */
public final class Localization {
    private static final Locale ENGLISH = Locale.ENGLISH;
    private static final ObjectMapper MAPPER = new ObjectMapper(
        JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()
    ).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final Locale locale;
    private final Path localeFile;
    private final Map<String, String> translations;
    private final Map<String, String> englishMessages;
    private final Map<String, String> englishContent;
    private final WarningLog warnings;

    private Localization(
        Locale locale,
        Path localeFile,
        Map<String, String> translations,
        Map<String, String> englishMessages,
        Map<String, String> englishContent,
        WarningLog warnings
    ) {
        this.locale = locale;
        this.localeFile = localeFile;
        this.translations = translations;
        this.englishMessages = englishMessages;
        this.englishContent = englishContent;
        this.warnings = warnings;
    }

    public static Localization load(
        Path directory, Locale locale, Map<String, String> englishContent, WarningLog warnings
    ) throws IOException {
        Objects.requireNonNull(directory, "directory must not be null");
        Objects.requireNonNull(locale, "locale must not be null");
        Objects.requireNonNull(englishContent, "englishContent must not be null");
        Objects.requireNonNull(warnings, "warnings must not be null");
        String tag = locale.toLanguageTag();
        if (locale.getLanguage().isBlank() || tag.equals("und") || locale.hasExtensions()) {
            throw new IllegalArgumentException("locale must be a language tag without extensions");
        }

        Path englishFile = directory.resolve("en.json");
        Map<String, String> english = readCatalog(englishFile, ENGLISH, warnings, false, Set.of());
        Map<String, String> content = new LinkedHashMap<>();
        for (var entry : englishContent.entrySet()) {
            String key = requireKey(entry.getKey());
            String value = Objects.requireNonNull(entry.getValue(), "English content must not be null");
            if (value.isBlank()) {
                throw new IllegalArgumentException("English content must not be blank: " + key);
            }
            if (english.containsKey(key)) {
                throw new IllegalArgumentException("English key exists in both content and catalog: " + key);
            }
            content.put(key, value);
        }
        Path localeFile = directory.resolve(tag + ".json");
        Map<String, String> translated = tag.equals("en")
            ? Map.of()
            : readCatalog(localeFile, locale, warnings, true, content.keySet());
        return new Localization(locale, localeFile, translated, english, Map.copyOf(content), warnings);
    }

    public static Localization loadForEnglishBootstrap(
        Path directory,
        Map<String, String> englishContent,
        WarningLog warnings
    ) throws IOException {
        return loadForBootstrap(directory, ENGLISH, englishContent, warnings);
    }

    public static Localization loadForBootstrap(
        Path directory,
        Locale locale,
        Map<String, String> englishContent,
        WarningLog warnings
    ) throws IOException {
        Objects.requireNonNull(directory, "directory must not be null");
        Objects.requireNonNull(locale, "locale must not be null");
        Objects.requireNonNull(englishContent, "englishContent must not be null");
        Objects.requireNonNull(warnings, "warnings must not be null");
        String tag = locale.toLanguageTag();
        if (locale.getLanguage().isBlank() || tag.equals("und") || locale.hasExtensions()) {
            throw new IllegalArgumentException("locale must be a language tag without extensions");
        }
        Path englishFile = directory.resolve("en.json");
        if (Files.isRegularFile(englishFile)) {
            return load(directory, locale, englishContent, warnings);
        }
        Map<String, String> content = new LinkedHashMap<>();
        for (var entry : englishContent.entrySet()) {
            String key = requireKey(entry.getKey());
            String value = Objects.requireNonNull(entry.getValue(), "English content must not be null");
            if (value.isBlank()) {
                throw new IllegalArgumentException("English content must not be blank: " + key);
            }
            content.put(key, value);
        }
        warnings.record(
            englishFile.toString(),
            null,
            "English localization catalog is missing; content names remain available without message translations"
        );
        Path localeFile = directory.resolve(tag + ".json");
        Map<String, String> translated = tag.equals("en")
            ? Map.of()
            : readCatalog(localeFile, locale, warnings, true, content.keySet());
        return new Localization(
            locale,
            localeFile,
            translated,
            Map.of(),
            Map.copyOf(content),
            warnings
        );
    }

    public static String enemyNameKey(int enemyId) {
        if (enemyId < 1) {
            throw new IllegalArgumentException("enemyId must be positive");
        }
        return "enemy." + enemyId + ".name";
    }

    public static String abilityNameKey(String abilityId) {
        return "ability." + requireId(abilityId) + ".name";
    }

    public static String talentNameKey(String talentId) {
        return "talent." + requireId(talentId) + ".name";
    }

    public static Map<String, String> contentNames(
        Iterable<EnemyTemplate> enemies, Iterable<Ability> abilities, Iterable<Talent> talents
    ) {
        Map<String, String> names = new LinkedHashMap<>();
        for (EnemyTemplate enemy : enemies) {
            putContentName(names, enemyNameKey(enemy.enemyId()), enemy.name());
        }
        for (Ability ability : abilities) {
            putContentName(names, abilityNameKey(ability.id()), ability.name());
        }
        for (Talent talent : talents) {
            putContentName(names, talentNameKey(talent.id()), talent.name());
        }
        return Map.copyOf(names);
    }

    public String text(String key) throws IOException {
        return format(key, Map.of());
    }

    /** Whether {@code key} has English source text (content name or catalog message); never logs. */
    public boolean hasKey(String key) {
        return key != null && (englishContent.containsKey(key) || englishMessages.containsKey(key));
    }

    public String format(String key, Map<String, ?> arguments) throws IOException {
        Objects.requireNonNull(arguments, "arguments must not be null");
        Resolved resolved = resolve(key);
        if (!resolved.format()) {
            return resolved.message();
        }
        try {
            MessageFormat format = new MessageFormat(resolved.message(), resolved.locale());
            for (String name : format.getArgumentNames()) {
                if (!arguments.containsKey(name)) {
                    throw new IllegalArgumentException("missing message argument: " + name);
                }
            }
            return format.format(arguments);
        } catch (IllegalArgumentException exception) {
            warnings.record(resolved.source().toString(), key, "message formatting failed: " + exception.getMessage());
            throw exception;
        }
    }

    public void validateTranslations() throws IOException {
        if (locale.toLanguageTag().equals("en")) {
            return;
        }
        for (String key : englishMessages.keySet()) {
            warnIfMissingTranslation(key);
        }
        for (String key : englishContent.keySet()) {
            warnIfMissingTranslation(key);
        }
        for (String key : translations.keySet()) {
            if (!englishMessages.containsKey(key) && !englishContent.containsKey(key)) {
                warnings.record(localeFile.toString(), key, "missing English source text");
            }
        }
    }

    private Resolved resolve(String key) throws IOException {
        requireKey(key);
        if (!englishContent.containsKey(key) && !englishMessages.containsKey(key)) {
            warnings.record(localeFile.toString(), key, "missing English source text");
            return new Resolved(key, ENGLISH, localeFile, false);
        }
        if (translations.containsKey(key)) {
            return new Resolved(translations.get(key), locale, localeFile, !englishContent.containsKey(key));
        }
        if (!locale.toLanguageTag().equals("en")) {
            warnIfMissingTranslation(key);
        }
        if (englishContent.containsKey(key)) {
            return new Resolved(englishContent.get(key), ENGLISH, localeFile, false);
        }
        return new Resolved(englishMessages.get(key), ENGLISH, localeFile.resolveSibling("en.json"), true);
    }

    private void warnIfMissingTranslation(String key) throws IOException {
        if (!translations.containsKey(key)) {
            warnings.record(localeFile.toString(), key, "missing translation; using English fallback");
        }
    }

    private static Map<String, String> readCatalog(
        Path file, Locale locale, WarningLog warnings, boolean optional, Set<String> literalKeys
    ) throws IOException {
        JsonNode root;
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            root = MAPPER.readTree(reader);
        } catch (NoSuchFileException exception) {
            if (optional) {
                return Map.of();
            }
            warnings.record(file.toString(), null, "localization catalog is missing");
            throw new DataLoadException("Localization catalog is missing: " + file, exception);
        } catch (IOException exception) {
            warnings.record(file.toString(), null, "cannot read localization catalog: " + exception.getMessage());
            throw new DataLoadException("Cannot read localization catalog: " + file, exception);
        }
        if (root == null || !root.isObject()) {
            throw invalidCatalog(file, null, "expected a JSON object", warnings, null);
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (var field : root.properties()) {
            String key = field.getKey();
            if (key.isBlank() || !field.getValue().isTextual() || field.getValue().textValue().isBlank()) {
                throw invalidCatalog(file, key, "expected a non-blank key and string value", warnings, null);
            }
            String value = field.getValue().textValue();
            if (!literalKeys.contains(key)) {
                try {
                    new MessageFormat(value, locale);
                } catch (IllegalArgumentException exception) {
                    throw invalidCatalog(file, key, "invalid ICU message: " + exception.getMessage(), warnings, exception);
                }
            }
            result.put(key, value);
        }
        return Map.copyOf(result);
    }

    private static DataLoadException invalidCatalog(
        Path file, String key, String message, WarningLog warnings, Exception cause
    ) throws IOException {
        warnings.record(file.toString(), key, message);
        return new DataLoadException("Invalid localization catalog " + file + ": " + message, cause);
    }

    private static String requireKey(String key) {
        Objects.requireNonNull(key, "key must not be null");
        if (key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
        return key;
    }

    private static String requireId(String id) {
        Objects.requireNonNull(id, "id must not be null");
        if (id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        return id;
    }

    private static void putContentName(Map<String, String> names, String key, String name) {
        if (names.putIfAbsent(key, Objects.requireNonNull(name, "name must not be null")) != null) {
            throw new IllegalArgumentException("duplicate English content key: " + key);
        }
    }

    private record Resolved(String message, Locale locale, Path source, boolean format) {}
}

package karmic.data;

import karmic.engine.EffectRegistry;
import karmic.engine.EngineContracts;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class DataLoadingTest {
    public static void main(String[] args) throws IOException {
        variablesLoaderReadsResolvedAndTodoValues();
        variablesLoaderRejectsInvalidCriticalConfiguration();
        variablesLoaderClampsNonFiniteValuesAndLogsCorrection();
        bootstrapResetsLogAndInitializesRegistriesBeforeContent();
        contentLoaderSkipsInvalidEntriesAndChecksEffectIds();
        new DataLoadingTest().contentLoaderDefaultsMissingOrEmptyTargetingRulesToSelf();
        rewardLoaderUsesHeadersAndChecksDuplicatesAfterValidation();
        effectRegistryCanOnlyBeInitializedOnce();
    }

    private static void variablesLoaderReadsResolvedAndTodoValues() throws IOException {
        Path directory = Files.createTempDirectory("karmic-variables");
        try {
            WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
            VariablesConfig config = new VariablesLoader(log).load(Path.of("data", "variables.json"));
            check(config.requireInt("total_floors") == 7, "critical variable values must be typed");
            check(config.nodeCategoryWeights().get("combat") == 20,
                "node category weights must be available to the engine");
            check(config.unresolvedKeys().contains("min_spirit_root"),
                "intentional TODO values must remain unresolved");
            check(config.findInt("min_spirit_root").isEmpty(),
                "unresolved values must not be exposed as usable numbers");
        } finally {
            deleteTree(directory);
        }
    }

    private static void variablesLoaderRejectsInvalidCriticalConfiguration() throws IOException {
        Path directory = Files.createTempDirectory("karmic-invalid-variables");
        try {
            Path file = directory.resolve("variables.json");
            String source = Files.readString(Path.of("data", "variables.json"));
            Files.writeString(file, source.replace(
                "\"max_nested_trigger_depth\": 10", "\"max_nested_trigger_depth\": 0"
            ));
            WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
            expectThrows(DataLoadException.class, () -> new VariablesLoader(log).load(file));
            check(Files.readString(log.path()).contains("max_nested_trigger_depth must be at least 1"),
                "fatal configuration errors must be logged with their validation detail");
        } finally {
            deleteTree(directory);
        }
    }

    private static void variablesLoaderClampsNonFiniteValuesAndLogsCorrection() throws IOException {
        Path directory = Files.createTempDirectory("karmic-nonfinite-variables");
        try {
            String source = Files.readString(Path.of("data", "variables.json"));
            Path file = directory.resolve("variables.json");
            Files.writeString(file, source.replace("\"max_spirit_root\": 1024", "\"max_spirit_root\": NaN"));
            WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
            VariablesConfig config = new VariablesLoader(log).load(file);
            check(config.requireInt("max_spirit_root") == 1024,
                "non-finite root maximum must be replaced with its domain maximum");
            check(Files.readString(log.path()).contains("max_spirit_root: non-finite value replaced with 1024"),
                "non-finite corrections must be logged");
        } finally {
            deleteTree(directory);
        }
    }

    private static void bootstrapResetsLogAndInitializesRegistriesBeforeContent() throws IOException {
        Path directory = Files.createTempDirectory("karmic-bootstrap");
        try {
            Path data = Files.createDirectories(directory.resolve("data"));
            Files.createDirectories(data.resolve("pools"));
            Files.copy(Path.of("data", "variables.json"), data.resolve("variables.json"));
            Path warningPath = Files.createDirectories(directory.resolve("logs")).resolve("warnings.log");
            Files.writeString(warningPath, "previous launch");

            EngineDataBootstrap bootstrap = EngineDataBootstrap.start(
                directory, karmic.engine.EffectRegistries.Definitions.empty()
            );
            check(bootstrap.effectRegistries().isInitialized(), "registries must initialize during bootstrap");
            check(bootstrap.talents().validEntries().isEmpty()
                    && bootstrap.talents().invalidEntries().size() == 1,
                "missing non-critical content must be disabled and reported");
            check(!Files.readString(warningPath).contains("previous launch")
                    && Files.readString(warningPath).contains("invalid non-critical JSON content"),
                "startup must clear warning logs before loading external content");
        } finally {
            deleteTree(directory);
        }
    }

    private static void contentLoaderSkipsInvalidEntriesAndChecksEffectIds() throws IOException {
        Path directory = Files.createTempDirectory("karmic-content");
        try {
            Path file = directory.resolve("content.json");
            Files.writeString(file, """
                {
                  "talents": [
                    {"id":"rooted","name":"Rooted","effects":["start"],"futureField":true},
                    {"id":"broken","name":"Broken","effects":["unknown"]},
                    {"id":"rooted","name":"Duplicate","effects":["start"]}
                  ],
                  "abilities": [
                    {"id":"strike","name":"Strike","type":"ACTIVE",
                     "cost":[{"kind":"ELEMENT","element":"fire","amount":1},{"kind":"ANY","amount":1}],
                     "targetingRules":["TARGET_ENEMY"],"effects":["attack"]},
                    {"id":"odd-cost","name":"Odd Cost","type":"ACTIVE",
                     "cost":[{"kind":"SINGLE_ELEMENT","amount":NaN,"excludeElements":["water"]}],
                     "targetingRules":["SELF"],"effects":["attack"]},
                    {"id":"broken-ability","name":"Broken","type":"PASSIVE","cost":[],
                     "targetingRules":["SELF"],"effects":["unknown"]},
                    {"id":"priced-passive","name":"Priced Passive","type":"PASSIVE",
                     "cost":[{"kind":"ANY","amount":1}],
                     "targetingRules":["SELF"],"effects":["attack"]},
                    {"id":"bad-cost-kind","name":"Bad Cost","type":"ACTIVE",
                     "cost":[{"kind":"UNKNOWN","amount":1}],
                     "targetingRules":["SELF"],"effects":["attack"]}
                  ]
                }
                """);

            WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
            ContentLoader loader = new ContentLoader(log);
            EffectRegistry<StubEffect> runStart = new EffectRegistry<>();
            runStart.initialize(List.of(new StubEffect("start")));
            EffectRegistry<StubEffect> abilityEffects = new EffectRegistry<>();
            abilityEffects.initialize(List.of(new StubEffect("attack")));

            ContentLoadResult<Talent> talents = loader.loadTalents(file, runStart);
            ContentLoadResult<Ability> abilities = loader.loadAbilities(file, abilityEffects);
            check(talents.validEntries().size() == 1, "only valid Talents should be loaded");
            check(talents.invalidEntries().size() == 2,
                "unknown effect references and duplicate valid IDs should be collected");
            check(abilities.validEntries().size() == 2 && abilities.invalidEntries().size() == 3,
                "unknown effects, invalid passive costs, and invalid cost terms should be collected and skipped");
            check(abilities.validEntries().get(0).cost().size() == 2
                    && abilities.validEntries().get(0).cost().get(0).equals(
                        EngineContracts.QiCostTerm.element(Element.FIRE, 1)
                    ),
                "ELEMENT and ANY cost terms must parse cleanly");
            check(abilities.validEntries().get(1).cost().size() == 1
                    && abilities.validEntries().get(1).cost().get(0).amount() == Integer.MAX_VALUE,
                "non-finite cost term amounts must use the fallback maximum");
            String diagnostics = Files.readString(log.path());
            check(diagnostics.contains("unknown effect ID: unknown")
                    && diagnostics.contains("non-finite value replaced with 2147483647"),
                "content issues and numeric corrections must be logged");
        } finally {
            deleteTree(directory);
        }
    }

    @Test
    void loadsAndValidatesPreviousAbilityBonusEffects(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("abilities.json");
        Files.writeString(file, """
            {"abilities":[
              {"id":"combo","name":"Combo","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"previousAbilityId":"starter","effects":[{"id":"attack","amount":3},"attack"]}},
              {"id":"normal","name":"Normal","type":"ACTIVE","cost":[],"effects":["attack"]},
              {"id":"unknown","name":"Unknown","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"previousAbilityId":"starter","effects":["missing"]}},
              {"id":"empty","name":"Empty","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"previousAbilityId":"starter","effects":[]}},
              {"id":"bad-id","name":"Bad ID","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"previousAbilityId":"","effects":["attack"]}},
              {"id":"passive","name":"Passive","type":"PASSIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"previousAbilityId":"starter","effects":["attack"]}}
            ]}
            """);
        WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
        EffectRegistry<StubEffect> registry = new EffectRegistry<>();
        registry.initialize(List.of(new StubEffect("attack")));
        ContentLoadResult<Ability> result = new ContentLoader(log).loadAbilities(file, registry);
        check(result.validEntries().size() == 2 && result.invalidEntries().size() == 4,
            "only valid bonus effects should load");
        var bonus = result.validEntries().get(0).bonusEffects();
        check(bonus.previousAbilityId().equals("starter") && bonus.effects().size() == 2
                && bonus.effects().get(0).params().get("amount").equals(3),
            "bonus effects must retain the previous ID and parsed effect parameters");
        check(result.validEntries().get(1).bonusEffects() == null, "bonus effects are optional");
        String diagnostics = Files.readString(log.path());
        check(diagnostics.contains("unknown effect ID: missing")
                && diagnostics.contains("bonusEffects must contain")
                && diagnostics.contains("only allowed on ACTIVE"),
            "invalid bonus definitions must be logged");
    }

    @Test
    void loadsAndRejectsPreviousAbilityConditions(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("abilities.json");
        Files.writeString(file, """
            {"abilities":[
              {"id":"combo","name":"Combo","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"previousAbilityId":"legacy","conditions":[
                 {"type":"ID_EQUALS","value":"exact"},{"type":"ID_CONTAINS","value":" sword "}
               ],"effects":["attack"]}},
              {"id":"substring","name":"Substring","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"conditions":[{"type":"ID_CONTAINS","value":"sword"}],"effects":["attack"]}},
              {"id":"empty","name":"Empty","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"conditions":[],"effects":["attack"]}},
              {"id":"unknown","name":"Unknown","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"conditions":[{"type":"UNKNOWN","value":"x"}],"effects":["attack"]}},
              {"id":"missing","name":"Missing","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"conditions":[{"type":"ID_CONTAINS","value":" "}],"effects":["attack"]}},
              {"id":"bad-legacy","name":"Bad legacy","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"previousAbilityId":"","conditions":[{"type":"ID_EQUALS","value":"ok"}],"effects":["attack"]}}
            ]}
            """);
        WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
        EffectRegistry<StubEffect> registry = new EffectRegistry<>();
        registry.initialize(List.of(new StubEffect("attack")));
        ContentLoadResult<Ability> result = new ContentLoader(log).loadAbilities(file, registry);
        check(result.validEntries().size() == 2 && result.invalidEntries().size() == 4,
            "malformed previous-ability conditions must be rejected");
        var bonus = result.validEntries().get(0).bonusEffects();
        check(bonus.previousAbilityId().equals("legacy") && bonus.conditions().size() == 2
                && bonus.conditions().get(1).value().equals("sword"),
            "legacy and new conditions must both load, with trimmed values");
        check(Files.readString(log.path()).contains("valid previous ability conditions"),
            "invalid condition definitions must be logged");
    }

    @Test
    void contentLoaderDefaultsMissingOrEmptyTargetingRulesToSelf() throws IOException {
        Path directory = Files.createTempDirectory("karmic-targeting-default");
        try {
            Path file = directory.resolve("abilities.json");
            Files.writeString(file, """
                {
                  "abilities": [
                    {"id":"empty-rules","name":"Empty Rules","type":"ACTIVE","cost":[],"targetingRules":[],"effects":["defend"]},
                    {"id":"omitted-rules","name":"Omitted Rules","type":"PASSIVE","cost":[],"effects":["defend"]},
                    {"id":"invalid-rule","name":"Invalid Rule","type":"ACTIVE","cost":[],"targetingRules":["NOT_A_RULE"],"effects":["defend"]}
                  ]
                }
                """);

            WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
            ContentLoader loader = new ContentLoader(log);
            EffectRegistry<StubEffect> abilityEffects = new EffectRegistry<>();
            abilityEffects.initialize(List.of(new StubEffect("defend")));

            ContentLoadResult<Ability> abilities = loader.loadAbilities(file, abilityEffects);
            check(abilities.validEntries().size() == 2 && abilities.invalidEntries().size() == 1,
                "omitted and empty targetingRules must default to SELF while invalid rules are still rejected");
            check(abilities.validEntries().get(0).targetingRules().equals(Set.of(TargetingRule.SELF)),
                "empty targetingRules must default to SELF");
            check(abilities.validEntries().get(1).targetingRules().equals(Set.of(TargetingRule.SELF)),
                "omitted targetingRules must default to SELF");

            Ability constructedNull = Ability.withEffectIds(
                "null-rules", "Null Rules", AbilityType.ACTIVE, List.of(), null, List.of("defend")
            );
            Ability constructedEmpty = Ability.withEffectIds(
                "empty-set-rules", "Empty Set Rules", AbilityType.ACTIVE, List.of(), Set.of(), List.of("defend")
            );
            check(constructedNull.targetingRules().equals(Set.of(TargetingRule.SELF)),
                "Ability constructor must default null targetingRules to SELF");
            check(constructedEmpty.targetingRules().equals(Set.of(TargetingRule.SELF)),
                "Ability constructor must default empty targetingRules to SELF");
        } finally {
            deleteTree(directory);
        }
    }

    private static void rewardLoaderUsesHeadersAndChecksDuplicatesAfterValidation() throws IOException {
        Path directory = Files.createTempDirectory("karmic-rewards");
        try {
            Path first = directory.resolve("first.csv");
            Path second = directory.resolve("second.csv");
            String header = "fire_mod,reward_id,metal_mod,base_drop_rate,wood_mod,water_mod,earth_mod\n";
            Files.writeString(first, header
                + "0,shared,0,invalid,0,0,0\n"
                + "   \n"
                + "0,shared,-2,1,0,0,0\n"
                + "0,shared,0,1,0,0,0\n"
                + "0,other,0,NaN,0,0,0\n");
            Files.writeString(second, header + "0,shared,0,1,0,0,0\n");
            WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));

            Map<Path, List<Reward>> pools = new RewardPoolCsvLoader(log).loadPools(List.of(first, second));
            check(pools.get(first).size() == 2,
                "invalid rows must not claim IDs, while non-finite values are corrected");
            check(pools.get(first).get(0).elementModifiers().get(Element.METAL) == -2,
                "negative elemental modifiers are valid");
            check(pools.get(first).get(1).baseDropRate() == Integer.MAX_VALUE,
                "non-finite reward values must use the fallback maximum");
            check(pools.get(second).isEmpty(), "reward IDs must be unique across all pool files");
            String diagnostics = Files.readString(log.path());
            check(diagnostics.contains("base_drop_rate is not numeric")
                    && diagnostics.contains("duplicate valid reward ID: shared"),
                "invalid rows and global duplicates must be logged");
        } finally {
            deleteTree(directory);
        }
    }

    private static void effectRegistryCanOnlyBeInitializedOnce() {
        EffectRegistry<StubEffect> registry = new EffectRegistry<>();
        check(!registry.isInitialized(), "registries begin uninitialized");
        registry.initialize(List.of(new StubEffect("effect")));
        check(registry.find("effect").isPresent(), "initialized effects must be indexed by ID");
        expectThrows(IllegalStateException.class, () -> registry.initialize(List.of()));
    }

    private static void deleteTree(Path directory) throws IOException {
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static void expectThrows(Class<? extends Throwable> expected, ThrowingRunnable action) {
        try {
            action.run();
        } catch (Throwable actual) {
            if (expected.isInstance(actual)) {
                return;
            }
            throw new AssertionError("Unexpected exception", actual);
        }
        throw new AssertionError("Expected exception: " + expected.getName());
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private record StubEffect(String id) implements EngineContracts.EffectDefinition {}

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}

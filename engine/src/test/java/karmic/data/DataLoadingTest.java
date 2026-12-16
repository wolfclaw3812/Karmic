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
    void loadsEffectTargetingAndRejectsInvalidOverrides(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("abilities.json");
        Files.writeString(file, """
            {"abilities":[
              {"id":"valid","name":"Valid","type":"ACTIVE","cost":[],
               "effects":["attack",{"id":"attack","amount":2,"targeting":"SELF"},
                 {"id":"attack","targeting":"ALL_ENEMIES"},{"id":"attack","targeting":"ALL_ALLIES"},
                 {"id":"attack","targeting":"SELF","bonusConditions":{"combinator":"OR","conditions":[{"type":"ID_EQUALS","value":"starter"}]}}]},
              {"id":"unknown","name":"Unknown","type":"ACTIVE","cost":[],
               "effects":[{"id":"attack","targeting":"TARGET_ENEMY"}]},
              {"id":"null","name":"Null","type":"ACTIVE","cost":[],
               "effects":[{"id":"attack","targeting":null}]},
              {"id":"bad-array","name":"Bad array","type":"ACTIVE","cost":[],
               "effects":[{"id":"attack","targeting":[]}]}
            ]}
            """);
        WarningLog log = new WarningLog(directory.resolve("warnings.log"));
        EffectRegistry<StubEffect> registry = new EffectRegistry<>();
        registry.initialize(List.of(new StubEffect("attack")));
        ContentLoadResult<Ability> result = new ContentLoader(log).loadAbilities(file, registry);
        check(result.validEntries().size() == 1 && result.invalidEntries().size() == 3,
            "only effects with valid targeting overrides should load");
        Ability ability = result.validEntries().get(0);
        check(ability.effects().get(0).targeting() == null
                && ability.effects().get(1).targeting() == EngineContracts.EffectTargeting.SELF
                && ability.effects().get(2).targeting() == EngineContracts.EffectTargeting.ALL_ENEMIES
                && ability.effects().get(3).targeting() == EngineContracts.EffectTargeting.ALL_ALLIES
                && ability.effects().get(4).targeting() == EngineContracts.EffectTargeting.SELF,
            "effect targeting must be retained, and shorthand must inherit");
        check(ability.effects().get(1).params().equals(Map.of("amount", 2)),
            "targeting metadata must not be passed as an effect parameter");
        check(Files.readString(log.path()).contains("effect targeting must be SELF, ALL_ENEMIES, or ALL_ALLIES"),
            "invalid targeting must be logged explicitly");
    }

    @Test
    void loadsAndValidatesPerEffectBonusConditionsAndRejectsLegacyBonusEffects(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("abilities.json");
        Files.writeString(file, """
            {"abilities":[
              {"id":"combo","name":"Combo","type":"ACTIVE","cost":[],"effects":[
                "attack",
                {"id":"attack","amount":3,"bonusConditions":{"combinator":"AND","conditions":[
                  {"type":"ID_CONTAINS","value":" sword "},
                  {"type":"ID_NOT_CONTAINS","value":"basic"},
                  {"type":"ID_NOT_EQUALS","value":"sword_bad"}
                ]}}
              ]},
              {"id":"normal","name":"Normal","type":"ACTIVE","cost":[],"effects":["attack"]},
              {"id":"legacy","name":"Legacy","type":"ACTIVE","cost":[],"effects":["attack"],
               "bonusEffects":{"previousAbilityId":"starter","effects":["attack"]}},
              {"id":"passive-top-cond","name":"Passive","type":"PASSIVE","cost":[],"effects":[
                {"id":"attack","bonusConditions":{"conditions":[{"type":"ID_EQUALS","value":"starter"}]}}
              ]},
              {"id":"unknown-cond","name":"Unknown","type":"ACTIVE","cost":[],"effects":[
                {"id":"attack","bonusConditions":{"conditions":[{"type":"UNKNOWN","value":"x"}]}}
              ]},
              {"id":"blank-cond","name":"Blank","type":"ACTIVE","cost":[],"effects":[
                {"id":"attack","bonusConditions":{"conditions":[{"type":"ID_CONTAINS","value":" "}]}}
              ]}
            ]}
            """);
        WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
        EffectRegistry<StubEffect> registry = new EffectRegistry<>();
        registry.initialize(List.of(new StubEffect("attack")));
        ContentLoadResult<Ability> result = new ContentLoader(log).loadAbilities(file, registry);
        check(result.validEntries().size() == 2 && result.invalidEntries().size() == 4,
            "only valid per-effect bonus conditions should load and legacy bonusEffects must be rejected");
        var condGroup = result.validEntries().get(0).effects().get(1).bonusConditions();
        check(condGroup != null
                && condGroup.combinator() == EngineContracts.ConditionCombinator.AND
                && condGroup.conditions().size() == 3
                && condGroup.evaluate(new EngineContracts.ConditionEvaluationContext("sword_slash"))
                && !condGroup.evaluate(new EngineContracts.ConditionEvaluationContext("sword_basic"))
                && !condGroup.evaluate(new EngineContracts.ConditionEvaluationContext("sword_bad"))
                && !condGroup.evaluate(new EngineContracts.ConditionEvaluationContext(null)),
            "AND combinator, negative conditions, trimmed values, and null-previous=false must work");
        check(!result.validEntries().get(1).effects().get(0).hasBonusConditions(),
            "bonus conditions are optional");
        String diagnostics = Files.readString(log.path());
        check(diagnostics.contains("top-level bonusEffects is no longer supported")
                && diagnostics.contains("PASSIVE Abilities cannot have top-level bonusConditions"),
            "legacy bonusEffects and PASSIVE top-level conditions must be logged");
    }

    @Test
    void loadsHybridLingeringIncludingPassiveWithConditionalChildEffects(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("abilities.json");
        Files.writeString(file, """
            {"abilities":[
              {"id":"passive_hybrid","name":"Passive Hybrid","type":"PASSIVE","cost":[],"effects":[
                {"id":"hybrid_lingering","trigger":"ON_ANY_PARTICIPANT_DEFEATED","stacks":2,"scaling":"PER_STACK",
                 "stackLoss":{"kind":"ON_TRIGGER","amount":1},
                 "effects":[
                   {"id":"attack","amount":3,"targeting":"RANDOM_ENEMY",
                    "bonusConditions":{"combinator":"OR","conditions":[{"type":"ID_CONTAINS","value":"fire"}]}}
                 ]}
              ]},
              {"id":"bad_trigger","name":"Bad Trigger","type":"ACTIVE","cost":[],"effects":[
                {"id":"hybrid_lingering","trigger":"NOT_AN_EVENT","stacks":1,"effects":["attack"]}
              ]},
              {"id":"bad_child","name":"Bad Child","type":"ACTIVE","cost":[],"effects":[
                {"id":"hybrid_lingering","trigger":"ON_TURN_START","stacks":1,"effects":["missing"]}
              ]}
            ]}
            """);
        WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
        EffectRegistry<StubEffect> registry = new EffectRegistry<>();
        registry.initialize(List.of(new StubEffect("attack")));
        ContentLoadResult<Ability> result = new ContentLoader(log).loadAbilities(file, registry);
        check(result.validEntries().size() == 1 && result.invalidEntries().size() == 2,
            "PASSIVE hybrid lingering with conditional child effects must load while invalid hybrids fail");
        var hybrid = result.validEntries().get(0).effects().get(0).hybridLingering();
        check(hybrid != null
                && hybrid.triggerEvent().equals("ON_ANY_PARTICIPANT_DEFEATED")
                && hybrid.stacks() == 2
                && hybrid.scaling() == EngineContracts.HybridScalingMode.PER_STACK
                && hybrid.stackLoss().kind() == EngineContracts.HybridStackLossKind.ON_TRIGGER
                && hybrid.effects().get(0).targeting() == EngineContracts.HybridChildTargeting.RANDOM_ENEMY
                && hybrid.effects().get(0).bonusConditions() != null,
            "hybrid lingering fields must be parsed and retained");
    }

    @Test
    void loadsAndValidatesIntegerRealmOnAbilitiesAndEnemies(@TempDir Path directory) throws IOException {
        Path abilitiesFile = directory.resolve("abilities.json");
        Files.writeString(abilitiesFile, """
            {"abilities":[
              {"id":"a1","name":"A1","type":"ACTIVE","cost":[],"realm":3,"effects":["attack"]},
              {"id":"a2","name":"A2","type":"ACTIVE","cost":[],"effects":["attack"]},
              {"id":"a_bad","name":"ABad","type":"ACTIVE","cost":[],"realm":1.5,"effects":["attack"]}
            ]}
            """);
        Path enemiesFile = directory.resolve("enemies.json");
        Files.writeString(enemiesFile, """
            {"enemies":[
              {"id":1,"name":"E1","realm":2,"maxHp":20,"speed":10,"baseQiDrawCount":2,"spiritRoots":{},"activeAbilities":["a1"],"passiveAbilities":[]},
              {"id":2,"name":"E2","maxHp":20,"speed":10,"baseQiDrawCount":2,"spiritRoots":{},"activeAbilities":["a1"],"passiveAbilities":[]},
              {"id":3,"name":"EBad","realm":"two","maxHp":20,"speed":10,"baseQiDrawCount":2,"spiritRoots":{},"activeAbilities":["a1"],"passiveAbilities":[]}
            ]}
            """);
        WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
        EffectRegistry<StubEffect> registry = new EffectRegistry<>();
        registry.initialize(List.of(new StubEffect("attack")));
        ContentLoadResult<Ability> abilities = new ContentLoader(log).loadAbilities(abilitiesFile, registry);
        check(abilities.validEntries().size() == 2 && abilities.invalidEntries().size() == 1
                && Integer.valueOf(3).equals(abilities.validEntries().get(0).realm())
                && abilities.validEntries().get(1).realm() == null,
            "ability realm must parse as optional integer and reject non-integers");
        var enemies = new karmic.combat.EnemyTemplateLoader(log).loadEnemies(enemiesFile, abilities.validEntries());
        check(enemies.validEntries().size() == 2 && enemies.invalidEntries().size() == 1
                && Integer.valueOf(2).equals(enemies.validEntries().get(0).realm())
                && enemies.validEntries().get(1).realm() == null,
            "enemy realm must parse as optional integer and reject non-integers");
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

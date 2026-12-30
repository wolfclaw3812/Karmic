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
import karmic.run.RewardPoolCatalog;
import karmic.run.RewardQuality;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs under JUnit and via {@code gradle :engine:verifyDataLoading}; {@link #main} reflectively
 * executes every {@code @Test} method with a fresh instance and temporary directory.
 */
public final class DataLoadingTest {
    private static final Path PROJECT_VARIABLES = Path.of("data", "variables.json");

    @TempDir
    Path directory;

    public static void main(String[] args) throws Exception {
        for (Method method : DataLoadingTest.class.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(Test.class)) {
                continue;
            }
            DataLoadingTest instance = new DataLoadingTest();
            instance.directory = Files.createTempDirectory("karmic-data-loading");
            try {
                method.setAccessible(true);
                method.invoke(instance);
            } catch (InvocationTargetException failure) {
                throw new AssertionError(method.getName() + " failed", failure.getCause());
            } finally {
                deleteTree(instance.directory);
            }
        }
    }

    // --- VariablesLoader against project data/variables.json ---

    @Test
    void variablesLoaderTypesCriticalValuesFromProjectJson() throws IOException {
        VariablesConfig config = loadProjectVariables();
        JsonNode raw = rawJson(PROJECT_VARIABLES).findValue("total_floors");
        check(raw != null && raw.canConvertToInt(), "data/variables.json must define integer total_floors");
        check(config.requireInt("total_floors") == raw.asInt(), "critical variable values must be typed");
    }

    @Test
    void variablesLoaderReadsNodeCategoryWeightsFromProjectJson() throws IOException {
        VariablesConfig config = loadProjectVariables();
        JsonNode raw = findObjectWithFields(rawJson(PROJECT_VARIABLES), config.nodeCategoryWeights().keySet());
        check(!config.nodeCategoryWeights().isEmpty() && raw != null,
            "node category weights must be present in data/variables.json");
        Map<String, Integer> expected = new HashMap<>();
        config.nodeCategoryWeights().keySet().forEach(key -> expected.put(key, raw.get(key).asInt()));
        check(config.nodeCategoryWeights().equals(expected), "node category weights must match data/variables.json");
    }

    @Test
    void projectVariablesJsonHasNoUnresolvedKeys() throws IOException {
        check(loadProjectVariables().unresolvedKeys().isEmpty(),
            "resolved project variables.json must have no unresolved keys");
    }

    // --- VariablesLoader with modified copies of project data ---

    @Test
    void variablesLoaderTracksTodoValuesAsUnresolved() throws IOException {
        VariablesConfig config = loadModifiedVariables("\"min_spirit_root\": 0", "\"min_spirit_root\": \"TODO\"");
        check(config.unresolvedKeys().contains("min_spirit_root"),
            "intentional TODO values must remain unresolved");
    }

    @Test
    void variablesLoaderDoesNotExposeUnresolvedValuesAsNumbers() throws IOException {
        VariablesConfig config = loadModifiedVariables("\"min_spirit_root\": 0", "\"min_spirit_root\": \"TODO\"");
        check(config.findInt("min_spirit_root").isEmpty(),
            "unresolved values must not be exposed as usable numbers");
    }

    @Test
    void variablesLoaderRejectsInvalidCriticalConfiguration() throws IOException {
        Path file = writeModifiedVariables("\"max_nested_trigger_depth\": 10", "\"max_nested_trigger_depth\": 0");
        expectThrows(DataLoadException.class, () -> new VariablesLoader(newLog()).load(file));
    }

    @Test
    void variablesLoaderLogsFatalValidationDetail() throws IOException {
        Path file = writeModifiedVariables("\"max_nested_trigger_depth\": 10", "\"max_nested_trigger_depth\": 0");
        WarningLog log = newLog();
        expectThrows(DataLoadException.class, () -> new VariablesLoader(log).load(file));
        check(Files.readString(log.path()).contains("max_nested_trigger_depth must be at least 1"),
            "fatal configuration errors must be logged with their validation detail");
    }

    @Test
    void variablesLoaderReplacesNonFiniteRootMaximumWithDomainMaximum() throws IOException {
        VariablesConfig config = loadModifiedVariables("\"max_spirit_root\": 1024", "\"max_spirit_root\": NaN");
        check(config.requireInt("max_spirit_root") == 1024,
            "non-finite root maximum must be replaced with its domain maximum");
    }

    @Test
    void variablesLoaderLogsNonFiniteCorrection() throws IOException {
        Path file = writeModifiedVariables("\"max_spirit_root\": 1024", "\"max_spirit_root\": NaN");
        WarningLog log = newLog();
        new VariablesLoader(log).load(file);
        check(Files.readString(log.path()).contains("max_spirit_root: non-finite value replaced with 1024"),
            "non-finite corrections must be logged");
    }

    // --- EngineDataBootstrap ---

    @Test
    void bootstrapInitializesEffectRegistries() throws IOException {
        check(startMinimalBootstrap().effectRegistries().isInitialized(), "registries must initialize during bootstrap");
    }

    @Test
    void bootstrapDisablesAndReportsMissingNonCriticalContent() throws IOException {
        EngineDataBootstrap bootstrap = startMinimalBootstrap();
        check(bootstrap.talents().validEntries().isEmpty()
                && bootstrap.talents().invalidEntries().size() == 1,
            "missing non-critical content must be disabled and reported");
    }

    @Test
    void bootstrapClearsWarningLogBeforeLoadingContent() throws IOException {
        startMinimalBootstrap();
        String warnings = Files.readString(directory.resolve("logs").resolve("warnings.log"));
        check(!warnings.contains("previous launch") && warnings.contains("invalid non-critical JSON content"),
            "startup must clear warning logs before loading external content");
    }

    private EngineDataBootstrap startMinimalBootstrap() throws IOException {
        Path data = Files.createDirectories(directory.resolve("data"));
        Files.createDirectories(data.resolve("pools"));
        Path localization = Files.createDirectories(data.resolve("localization"));
        Files.copy(PROJECT_VARIABLES, data.resolve("variables.json"));
        Files.writeString(localization.resolve("en.json"), "{}");
        Path warningPath = Files.createDirectories(directory.resolve("logs")).resolve("warnings.log");
        Files.writeString(warningPath, "previous launch");
        return EngineDataBootstrap.start(directory, karmic.engine.EffectRegistries.Definitions.empty());
    }

    // --- Talent loader ---

    @Test
    void talentLoaderSkipsUnknownEffectsAndDuplicateIds() throws IOException {
        ContentLoadResult<Talent> talents = loadTalentFixture(newLog());
        check(talents.validEntries().size() == 1, "only valid Talents should be loaded");
        check(talents.invalidEntries().size() == 2,
            "unknown effect references and duplicate valid IDs should be collected");
    }

    @Test
    void talentLoaderLogsUnknownEffectReferences() throws IOException {
        WarningLog log = newLog();
        loadTalentFixture(log);
        check(Files.readString(log.path()).contains("unknown effect ID: unknown"),
            "unknown Talent effect references must be logged");
    }

    private ContentLoadResult<Talent> loadTalentFixture(WarningLog log) throws IOException {
        Path file = directory.resolve("talents.json");
        Files.writeString(file, """
            {
              "talents": [
                {"id":"rooted","name":"Rooted","effects":["start"],"futureField":true},
                {"id":"broken","name":"Broken","effects":["unknown"]},
                {"id":"rooted","name":"Duplicate","effects":["start"]}
              ]
            }
            """);
        return new ContentLoader(log).loadTalents(file, registryWith("start"));
    }

    // --- Ability loader: costs ---

    @Test
    void abilityLoaderSkipsUnknownEffectsPricedPassivesAndInvalidCostKinds() throws IOException {
        ContentLoadResult<Ability> abilities = loadCostFixture(newLog());
        check(abilities.validEntries().size() == 2 && abilities.invalidEntries().size() == 3,
            "unknown effects, invalid passive costs, and invalid cost terms should be collected and skipped");
    }

    @Test
    void abilityLoaderParsesElementAndAnyCostTerms() throws IOException {
        Ability strike = loadCostFixture(newLog()).validEntries().get(0);
        check(strike.cost().size() == 2
                && strike.cost().get(0).equals(EngineContracts.QiCostTerm.element(Element.FIRE, 1)),
            "ELEMENT and ANY cost terms must parse cleanly");
    }

    @Test
    void abilityLoaderReplacesNonFiniteCostAmountWithFallbackMaximum() throws IOException {
        Ability oddCost = loadCostFixture(newLog()).validEntries().get(1);
        check(oddCost.cost().size() == 1 && oddCost.cost().get(0).amount() == Integer.MAX_VALUE,
            "non-finite cost term amounts must use the fallback maximum");
    }

    @Test
    void abilityLoaderLogsContentIssuesAndNumericCorrections() throws IOException {
        WarningLog log = newLog();
        loadCostFixture(log);
        String diagnostics = Files.readString(log.path());
        check(diagnostics.contains("unknown effect ID: unknown")
                && diagnostics.contains("non-finite value replaced with 2147483647"),
            "content issues and numeric corrections must be logged");
    }

    private ContentLoadResult<Ability> loadCostFixture(WarningLog log) throws IOException {
        Path file = directory.resolve("abilities.json");
        Files.writeString(file, """
            {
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
        return new ContentLoader(log).loadAbilities(file, registryWith("attack"));
    }

    // --- Ability loader: per-effect targeting ---

    @Test
    void abilityLoaderRejectsInvalidEffectTargetingOverrides() throws IOException {
        ContentLoadResult<Ability> result = loadEffectTargetingFixture(newLog());
        check(result.validEntries().size() == 1 && result.invalidEntries().size() == 3,
            "only effects with valid targeting overrides should load");
    }

    @Test
    void abilityLoaderRetainsEffectTargetingAndShorthandInherits() throws IOException {
        Ability ability = loadEffectTargetingFixture(newLog()).validEntries().get(0);
        check(ability.effects().get(0).targeting() == null
                && ability.effects().get(1).targeting() == EngineContracts.EffectTargeting.SELF
                && ability.effects().get(2).targeting() == EngineContracts.EffectTargeting.ALL_ENEMIES
                && ability.effects().get(3).targeting() == EngineContracts.EffectTargeting.ALL_ALLIES
                && ability.effects().get(4).targeting() == EngineContracts.EffectTargeting.SELF,
            "effect targeting must be retained, and shorthand must inherit");
    }

    @Test
    void abilityLoaderDoesNotPassTargetingAsEffectParameter() throws IOException {
        Ability ability = loadEffectTargetingFixture(newLog()).validEntries().get(0);
        check(ability.effects().get(1).params().equals(Map.of("amount", 2)),
            "targeting metadata must not be passed as an effect parameter");
    }

    @Test
    void abilityLoaderLogsInvalidEffectTargeting() throws IOException {
        WarningLog log = newLog();
        loadEffectTargetingFixture(log);
        check(Files.readString(log.path()).contains("effect targeting must be SELF, ALL_ENEMIES, or ALL_ALLIES"),
            "invalid targeting must be logged explicitly");
    }

    private ContentLoadResult<Ability> loadEffectTargetingFixture(WarningLog log) throws IOException {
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
        return new ContentLoader(log).loadAbilities(file, registryWith("attack"));
    }

    // --- Ability loader: per-effect bonus conditions ---

    @Test
    void abilityLoaderRejectsLegacyAndInvalidBonusConditions() throws IOException {
        ContentLoadResult<Ability> result = loadBonusConditionFixture(newLog());
        check(result.validEntries().size() == 2 && result.invalidEntries().size() == 4,
            "only valid per-effect bonus conditions should load and legacy bonusEffects must be rejected");
    }

    @Test
    void bonusConditionGroupEvaluatesAndCombinatorNegationsAndTrimmedValues() throws IOException {
        var condGroup = loadBonusConditionFixture(newLog()).validEntries().get(0).effects().get(1).bonusConditions();
        check(condGroup != null
                && condGroup.combinator() == EngineContracts.ConditionCombinator.AND
                && condGroup.conditions().size() == 3
                && condGroup.evaluate(new EngineContracts.ConditionEvaluationContext("sword_slash"))
                && !condGroup.evaluate(new EngineContracts.ConditionEvaluationContext("sword_basic"))
                && !condGroup.evaluate(new EngineContracts.ConditionEvaluationContext("sword_bad")),
            "AND combinator, negative conditions, and trimmed values must work");
    }

    @Test
    void bonusConditionGroupIsFalseWithoutPreviousAbility() throws IOException {
        var condGroup = loadBonusConditionFixture(newLog()).validEntries().get(0).effects().get(1).bonusConditions();
        check(!condGroup.evaluate(new EngineContracts.ConditionEvaluationContext(null)),
            "a null previous ability must evaluate to false");
    }

    @Test
    void bonusConditionsAreOptional() throws IOException {
        check(!loadBonusConditionFixture(newLog()).validEntries().get(1).effects().get(0).hasBonusConditions(),
            "bonus conditions are optional");
    }

    @Test
    void abilityLoaderLogsLegacyBonusEffectsAndPassiveTopLevelConditions() throws IOException {
        WarningLog log = newLog();
        loadBonusConditionFixture(log);
        String diagnostics = Files.readString(log.path());
        check(diagnostics.contains("top-level bonusEffects is no longer supported")
                && diagnostics.contains("PASSIVE Abilities cannot have top-level bonusConditions"),
            "legacy bonusEffects and PASSIVE top-level conditions must be logged");
    }

    private ContentLoadResult<Ability> loadBonusConditionFixture(WarningLog log) throws IOException {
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
        return new ContentLoader(log).loadAbilities(file, registryWith("attack"));
    }

    // --- Ability loader: hybrid lingering effects ---

    @Test
    void abilityLoaderAcceptsPassiveHybridAndRejectsInvalidTriggerOrChild() throws IOException {
        ContentLoadResult<Ability> result = loadHybridFixture();
        check(result.validEntries().size() == 1 && result.invalidEntries().size() == 2,
            "PASSIVE hybrid lingering with conditional child effects must load while invalid hybrids fail");
    }

    @Test
    void abilityLoaderRetainsHybridLingeringFields() throws IOException {
        var hybrid = loadHybridFixture().validEntries().get(0).effects().get(0).hybridLingering();
        check(hybrid != null
                && hybrid.triggerEvent().equals("ON_ANY_PARTICIPANT_DEFEATED")
                && hybrid.stacks() == 2
                && hybrid.scaling() == EngineContracts.HybridScalingMode.PER_STACK
                && hybrid.stackLoss().kind() == EngineContracts.HybridStackLossKind.ON_TRIGGER
                && hybrid.effects().get(0).targeting() == EngineContracts.HybridChildTargeting.RANDOM_ENEMY
                && hybrid.effects().get(0).bonusConditions() != null,
            "hybrid lingering fields must be parsed and retained");
    }

    private ContentLoadResult<Ability> loadHybridFixture() throws IOException {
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
        return new ContentLoader(newLog()).loadAbilities(file, registryWith("attack"));
    }

    @Test
    void loadsAndValidatesIntegerRealmOnAbilities() throws IOException {
        Path abilitiesFile = directory.resolve("abilities.json");
        Files.writeString(abilitiesFile, """
            {"abilities":[
              {"id":"a1","name":"A1","type":"ACTIVE","cost":[],"realm":3,"effects":["attack"]},
              {"id":"a2","name":"A2","type":"ACTIVE","cost":[],"effects":["attack"]},
              {"id":"a_bad","name":"ABad","type":"ACTIVE","cost":[],"realm":1.5,"effects":["attack"]}
            ]}
            """);
        ContentLoadResult<Ability> abilities = new ContentLoader(newLog()).loadAbilities(abilitiesFile, registryWith("attack"));
        check(abilities.validEntries().size() == 2 && abilities.invalidEntries().size() == 1
                && Integer.valueOf(3).equals(abilities.validEntries().get(0).realm())
                && abilities.validEntries().get(1).realm() == null,
            "ability realm must parse as optional integer and reject non-integers");
    }

    @Test
    void loadsAndValidatesIntegerRealmOnEnemies() throws IOException {
        Ability a1 = Ability.withEffectIds("a1", "A1", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of("attack"));
        Path enemiesFile = directory.resolve("enemies.json");
        Files.writeString(enemiesFile, """
            {"enemies":[
              {"id":1,"name":"E1","realm":2,"maxHp":20,"speed":10,"baseQiDrawCount":2,"spiritRoots":{},"activeAbilities":["a1"],"passiveAbilities":[]},
              {"id":2,"name":"E2","maxHp":20,"speed":10,"baseQiDrawCount":2,"spiritRoots":{},"activeAbilities":["a1"],"passiveAbilities":[]},
              {"id":3,"name":"EBad","realm":"two","maxHp":20,"speed":10,"baseQiDrawCount":2,"spiritRoots":{},"activeAbilities":["a1"],"passiveAbilities":[]}
            ]}
            """);
        WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
        var enemies = new karmic.combat.EnemyTemplateLoader(log).loadEnemies(enemiesFile, List.of(a1));
        check(enemies.validEntries().size() == 2 && enemies.invalidEntries().size() == 1
                && Integer.valueOf(2).equals(enemies.validEntries().get(0).realm())
                && enemies.validEntries().get(1).realm() == null,
            "enemy realm must parse as optional integer and reject non-integers");
    }

    @Test
    void abilityLoaderRejectsUnknownAndPassiveUseConditions() throws IOException {
        ContentLoadResult<Ability> result = loadUseConditionFixture();
        check(result.validEntries().size() == 3 && result.invalidEntries().size() == 2,
            "only valid ACTIVE use_conditions should load");
    }

    @Test
    void abilityLoaderParsesUseConditionsIntoSet() throws IOException {
        ContentLoadResult<Ability> result = loadUseConditionFixture();
        check(result.validEntries().get(0).useConditions().equals(Set.of(
                EngineContracts.UseCondition.ONCE_PER_TURN,
                EngineContracts.UseCondition.FIRST_ACTION_ONLY)),
            "use_conditions must be parsed into UseCondition set");
        check(result.validEntries().get(1).useConditions().equals(Set.of(EngineContracts.UseCondition.ONCE_PER_COMBAT)),
            "once_per_combat must parse");
    }

    @Test
    void omittedUseConditionsDefaultToEmptySet() throws IOException {
        check(loadUseConditionFixture().validEntries().get(2).useConditions().isEmpty(),
            "omitted use_conditions must default to empty set");
    }

    private ContentLoadResult<Ability> loadUseConditionFixture() throws IOException {
        Path file = directory.resolve("abilities.json");
        Files.writeString(file, """
            {"abilities":[
              {"id":"opt","name":"Once Turn","type":"ACTIVE","cost":[],"use_conditions":["once_per_turn","first_action_only"],"effects":["attack"]},
              {"id":"opc","name":"Once Combat","type":"ACTIVE","cost":[],"use_conditions":["once_per_combat"],"effects":["attack"]},
              {"id":"none","name":"None","type":"ACTIVE","cost":[],"effects":["attack"]},
              {"id":"bad_cond","name":"Bad Cond","type":"ACTIVE","cost":[],"use_conditions":["twice_per_turn"],"effects":["attack"]},
              {"id":"passive_cond","name":"Passive Cond","type":"PASSIVE","cost":[],"use_conditions":["once_per_turn"],"effects":["attack"]}
            ]}
            """);
        return new ContentLoader(newLog()).loadAbilities(file, registryWith("attack"));
    }

    // --- Ability targetingRules defaults ---

    @Test
    void contentLoaderDefaultsEmptyTargetingRulesToSelf() throws IOException {
        check(loadTargetingRulesFixture().validEntries().get(0).targetingRules().equals(Set.of(TargetingRule.SELF)),
            "empty targetingRules must default to SELF");
    }

    @Test
    void contentLoaderDefaultsOmittedTargetingRulesToSelf() throws IOException {
        check(loadTargetingRulesFixture().validEntries().get(1).targetingRules().equals(Set.of(TargetingRule.SELF)),
            "omitted targetingRules must default to SELF");
    }

    @Test
    void contentLoaderRejectsUnknownTargetingRule() throws IOException {
        ContentLoadResult<Ability> abilities = loadTargetingRulesFixture();
        check(abilities.validEntries().size() == 2 && abilities.invalidEntries().size() == 1,
            "invalid targeting rules must still be rejected");
    }

    private ContentLoadResult<Ability> loadTargetingRulesFixture() throws IOException {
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
        return new ContentLoader(newLog()).loadAbilities(file, registryWith("defend"));
    }

    @Test
    void abilityConstructorDefaultsNullTargetingRulesToSelf() {
        Ability constructedNull = Ability.withEffectIds(
            "null-rules", "Null Rules", AbilityType.ACTIVE, List.of(), null, List.of("defend")
        );
        check(constructedNull.targetingRules().equals(Set.of(TargetingRule.SELF)),
            "Ability constructor must default null targetingRules to SELF");
    }

    @Test
    void abilityConstructorDefaultsEmptyTargetingRulesToSelf() {
        Ability constructedEmpty = Ability.withEffectIds(
            "empty-set-rules", "Empty Set Rules", AbilityType.ACTIVE, List.of(), Set.of(), List.of("defend")
        );
        check(constructedEmpty.targetingRules().equals(Set.of(TargetingRule.SELF)),
            "Ability constructor must default empty targetingRules to SELF");
    }

    // --- Reward pool CSV loader ---

    @Test
    void rewardLoaderInvalidRowsDoNotClaimIds() throws IOException {
        RewardCsvFixture fixture = loadRewardCsvFixture();
        check(fixture.pools().get(fixture.first()).size() == 2,
            "invalid rows must not claim IDs, while non-finite values are corrected");
    }

    @Test
    void rewardLoaderAcceptsNegativeElementalModifiers() throws IOException {
        RewardCsvFixture fixture = loadRewardCsvFixture();
        check(fixture.pools().get(fixture.first()).get(0).elementModifiers().get(Element.METAL) == -2,
            "negative elemental modifiers are valid");
    }

    @Test
    void rewardLoaderReplacesNonFiniteValuesWithFallbackMaximum() throws IOException {
        RewardCsvFixture fixture = loadRewardCsvFixture();
        check(fixture.pools().get(fixture.first()).get(1).baseDropRate() == Integer.MAX_VALUE,
            "non-finite reward values must use the fallback maximum");
    }

    @Test
    void rewardLoaderAllowsSameIdAcrossDifferentPoolFiles() throws IOException {
        RewardCsvFixture fixture = loadRewardCsvFixture();
        List<Reward> second = fixture.pools().get(fixture.second());
        check(second.size() == 1 && second.get(0).id().equals("shared"),
            "reward ID uniqueness is enforced per file, allowing shared IDs across different pool files");
    }

    @Test
    void rewardLoaderLogsInvalidRowsAndPerFileDuplicates() throws IOException {
        RewardCsvFixture fixture = loadRewardCsvFixture();
        String diagnostics = Files.readString(fixture.log().path());
        check(diagnostics.contains("base_drop_rate is not numeric")
                && diagnostics.contains("duplicate valid reward ID: shared"),
            "invalid rows and per-file duplicates must be logged");
    }

    private record RewardCsvFixture(Path first, Path second, Map<Path, List<Reward>> pools, WarningLog log) {}

    private RewardCsvFixture loadRewardCsvFixture() throws IOException {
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
        WarningLog log = newLog();
        return new RewardCsvFixture(first, second, new RewardPoolCsvLoader(log).loadPools(List.of(first, second)), log);
    }

    // --- Reward pool catalog ---

    @Test
    void rewardCatalogIndexesNamedPoolsByRealmAndQuality() throws IOException {
        RewardPoolCatalog catalog = loadCatalogFixture(newLog());
        check(catalog.poolFor(2, RewardQuality.MEDIUM).size() == 1
                && catalog.poolFor(2, RewardQuality.MEDIUM).get(0).id().equals("reward_a"),
            "named reward pools must be indexed by their Realm and quality");
    }

    @Test
    void rewardCatalogPopulatesBackupPoolFromPoolBackupCsv() throws IOException {
        RewardPoolCatalog catalog = loadCatalogFixture(newLog());
        check(catalog.backupPool().size() == 1
                && catalog.backupPool().get(0).id().equals("cultivation_small"),
            "pool_backup.csv must populate the shared backup pool");
    }

    @Test
    void rewardCatalogLeavesMissingPoolsEmpty() throws IOException {
        check(loadCatalogFixture(newLog()).poolFor(1, RewardQuality.LOW).isEmpty(),
            "missing reward pools must remain empty");
    }

    @Test
    void rewardCatalogReportsUnrecognizedPoolFilenames() throws IOException {
        WarningLog log = newLog();
        loadCatalogFixture(log);
        check(Files.readString(log.path()).contains("filename"),
            "unrecognized reward pool filenames must be reported");
    }

    private RewardPoolCatalog loadCatalogFixture(WarningLog log) throws IOException {
        String header = "reward_id,base_drop_rate,metal_mod,wood_mod,water_mod,fire_mod,earth_mod\n";
        Path mediumPool = directory.resolve("pool_realm2_medium.csv");
        Files.writeString(mediumPool, header + "reward_a,4,0,0,0,0,0\n");
        Path backupPool = directory.resolve("pool_backup.csv");
        Files.writeString(backupPool, header + "cultivation_small,10,0,0,0,0,0\n");
        Path unknownFile = directory.resolve("misc.csv");
        Files.writeString(unknownFile, header + "ignored,4,0,0,0,0,0\n");
        return new RewardPoolCsvLoader(log).loadCatalog(List.of(mediumPool, backupPool, unknownFile));
    }

    @Test
    void loadsAndValidatesNonAbilityRewards() throws IOException {
        Path rewardsFile = directory.resolve("rewards.json");
        Files.writeString(rewardsFile, """
            {
              "rewards": [
                {"id":"cultivation_small","name":"Cultivation","effects":[{"type":"add_cultivation","amount":3}]},
                {"id":"heal_small","name":"Heal","effects":[{"type":"heal_hp","amount":15}]},
                {"id":"bad_reward","name":"Bad","effects":[{"type":"heal_hp_percent","fraction":1.5}]}
              ]
            }
            """);

        WarningLog log = new WarningLog(directory.resolve("logs").resolve("warnings.log"));
        ContentLoadResult<EngineContracts.NonAbilityReward> loadedRewards = new ContentLoader(log).loadRewards(rewardsFile);
        check(loadedRewards.validEntries().size() == 2 && loadedRewards.invalidEntries().size() == 1,
            "valid non-ability rewards must load while invalid fractions are rejected");
    }

    @Test
    void rewardCatalogKeepsSameIdAcrossFilesAndSkipsUnknownIdsAndPerFileDuplicates() throws IOException {
        RewardPoolCatalog catalog = loadKnownIdCatalogFixture(newLog());
        check(catalog.poolFor(1, RewardQuality.LOW).size() == 1
                && catalog.poolFor(1, RewardQuality.MEDIUM).size() == 1
                && catalog.backupPool().size() == 1,
            "same reward_id may appear across files, while unknown IDs and per-file duplicates are skipped");
    }

    @Test
    void rewardCatalogLogsPerFileDuplicatesAndUnknownIds() throws IOException {
        WarningLog log = newLog();
        loadKnownIdCatalogFixture(log);
        String diagnostics = Files.readString(log.path());
        check(diagnostics.contains("duplicate valid reward ID: cultivation_small")
                && diagnostics.contains("unknown reward_id: unknown_reward"),
            "per-file duplicates and unknown reward IDs must be logged");
    }

    private RewardPoolCatalog loadKnownIdCatalogFixture(WarningLog log) throws IOException {
        String header = "reward_id,base_drop_rate,metal_mod,wood_mod,water_mod,fire_mod,earth_mod\n";
        Path lowPool = directory.resolve("pool_realm1_low.csv");
        Path mediumPool = directory.resolve("pool_realm1_medium.csv");
        Path backupPool = directory.resolve("pool_backup.csv");
        Files.writeString(lowPool, header
            + "cultivation_small,10,0,0,0,0,0\n"
            + "cultivation_small,5,0,0,0,0,0\n"
            + "unknown_reward,5,0,0,0,0,0\n");
        Files.writeString(mediumPool, header + "cultivation_small,8,0,0,0,0,0\n");
        Files.writeString(backupPool, header + "heal_small,10,0,0,0,0,0\n");
        Set<String> knownIds = Set.of("cultivation_small", "heal_small");
        return new RewardPoolCsvLoader(log).loadCatalog(List.of(lowPool, mediumPool, backupPool), knownIds);
    }

    // --- EffectRegistry ---

    @Test
    void effectRegistryBeginsUninitialized() {
        check(!new EffectRegistry<StubEffect>().isInitialized(), "registries begin uninitialized");
    }

    @Test
    void effectRegistryIndexesInitializedEffectsById() {
        check(registryWith("effect").find("effect").isPresent(), "initialized effects must be indexed by ID");
    }

    @Test
    void effectRegistryCanOnlyBeInitializedOnce() {
        EffectRegistry<StubEffect> registry = registryWith("effect");
        expectThrows(IllegalStateException.class, () -> registry.initialize(List.of()));
    }

    // --- Helpers ---

    private WarningLog newLog() throws IOException {
        return new WarningLog(Files.createTempDirectory(directory, "logs").resolve("warnings.log"));
    }

    private static EffectRegistry<StubEffect> registryWith(String... effectIds) {
        EffectRegistry<StubEffect> registry = new EffectRegistry<>();
        registry.initialize(java.util.Arrays.stream(effectIds).map(StubEffect::new).toList());
        return registry;
    }

    private VariablesConfig loadProjectVariables() throws IOException {
        return new VariablesLoader(newLog()).load(PROJECT_VARIABLES);
    }

    /** Copies data/variables.json with one literal replaced; fails loudly if the literal has drifted. */
    private Path writeModifiedVariables(String original, String replacement) throws IOException {
        String source = Files.readString(PROJECT_VARIABLES);
        check(source.contains(original),
            "data/variables.json no longer contains " + original + "; update this test's fixture");
        Path file = directory.resolve("variables.json");
        Files.writeString(file, source.replace(original, replacement));
        return file;
    }

    private VariablesConfig loadModifiedVariables(String original, String replacement) throws IOException {
        return new VariablesLoader(newLog()).load(writeModifiedVariables(original, replacement));
    }

    private static JsonNode rawJson(Path file) throws IOException {
        return new ObjectMapper(JsonFactory.builder().enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS).build())
            .readTree(file.toFile());
    }

    private static JsonNode findObjectWithFields(JsonNode root, Set<String> fields) {
        Deque<JsonNode> pending = new ArrayDeque<>(List.of(root));
        while (!pending.isEmpty()) {
            JsonNode node = pending.pop();
            if (node.isObject() && !fields.isEmpty() && fields.stream().allMatch(node::has)) {
                return node;
            }
            node.forEach(pending::add);
        }
        return null;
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

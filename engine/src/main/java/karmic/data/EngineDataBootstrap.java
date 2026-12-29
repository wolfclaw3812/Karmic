package karmic.data;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.NonAbilityReward;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.UpgradeAndModifierDefinition;
import karmic.engine.EffectRegistries;
import karmic.engine.EventDispatcher;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.combat.BuiltInCombatDifficultyEffects;
import karmic.combat.BuiltInCombatEffects;
import karmic.combat.CombatConfig;
import karmic.combat.CombatSession;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterPoolLoader;
import karmic.combat.EnemyTemplateLoader;
import karmic.localization.Localization;
import karmic.meta.DifficultyModifierNode;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.PermanentUpgradeNode;
import karmic.meta.PreRunUpgradeEffects;
import karmic.meta.UpgradeTree;
import karmic.run.BreakthroughEffect;
import karmic.run.CatalogRewardClaimHandler;
import karmic.run.EncounterOptionResolver;
import karmic.run.NodeContentGenerator;
import karmic.run.NonCombatEncounterModels.EncounterKey;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import karmic.run.NonCombatEncounterPoolLoader;
import karmic.run.RecoveryHealModifier;
import karmic.run.RewardClaimHandler;
import karmic.run.RewardPoolCatalog;
import karmic.run.RunConfig;
import karmic.run.RunSaveCoordinator;
import karmic.run.RunSession;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class EngineDataBootstrap {
    public static final String DEFAULT_PLAYER_NAME = "Player";

    private final Path dataDirectory;
    private final WarningLog warningLog;
    private final EffectRegistries effectRegistries;
    private final VariablesConfig variables;
    private final ContentLoadResult<Talent> talents;
    private final ContentLoadResult<Ability> abilities;
    private final ContentLoadResult<EnemyTemplate> enemies;
    private final ContentLoadResult<NonAbilityReward> rewards;
    private final ContentLoadResult<PermanentUpgradeNode> upgrades;
    private final ContentLoadResult<DifficultyModifierNode> difficultyModifiers;
    private final UpgradeTree upgradeTree;
    private final RewardPoolCatalog rewardPoolCatalog;
    private final RewardClaimHandler rewardClaimHandler;
    private final Localization localization;
    private final Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> enemyEncounterPools;
    private final Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> bossEncounterPools;
    private final Map<Integer, ContentLoadResult<NonCombatEncounterDefinition>> nonCombatEncounterPools;

    private EngineDataBootstrap(
        Path dataDirectory,
        WarningLog warningLog,
        EffectRegistries effectRegistries,
        VariablesConfig variables,
        ContentLoadResult<Talent> talents,
        ContentLoadResult<Ability> abilities,
        ContentLoadResult<EnemyTemplate> enemies,
        ContentLoadResult<NonAbilityReward> rewards,
        ContentLoadResult<PermanentUpgradeNode> upgrades,
        ContentLoadResult<DifficultyModifierNode> difficultyModifiers,
        UpgradeTree upgradeTree,
        RewardPoolCatalog rewardPoolCatalog,
        RewardClaimHandler rewardClaimHandler,
        Localization localization,
        Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> enemyEncounterPools,
        Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> bossEncounterPools,
        Map<Integer, ContentLoadResult<NonCombatEncounterDefinition>> nonCombatEncounterPools
    ) {
        this.dataDirectory = dataDirectory;
        this.warningLog = warningLog;
        this.effectRegistries = effectRegistries;
        this.variables = variables;
        this.talents = talents;
        this.abilities = abilities;
        this.enemies = enemies;
        this.rewards = rewards;
        this.upgrades = upgrades;
        this.difficultyModifiers = difficultyModifiers;
        this.upgradeTree = upgradeTree;
        this.rewardPoolCatalog = rewardPoolCatalog;
        this.rewardClaimHandler = rewardClaimHandler;
        this.localization = localization;
        this.enemyEncounterPools = enemyEncounterPools;
        this.bossEncounterPools = bossEncounterPools;
        this.nonCombatEncounterPools = nonCombatEncounterPools;
    }

    public static EffectRegistries.Definitions defaultDefinitions() {
        return BuiltInCombatEffects.defaultDefinitions();
    }

    public static EngineDataBootstrap start(Path projectRoot) throws IOException {
        return start(projectRoot, defaultDefinitions(), Locale.ENGLISH);
    }

    public static EngineDataBootstrap start(Path projectRoot, EffectRegistries.Definitions definitions)
        throws IOException {
        return start(projectRoot, definitions, Locale.ENGLISH);
    }

    public static EngineDataBootstrap start(
        Path projectRoot,
        EffectRegistries.Definitions definitions,
        Locale locale
    ) throws IOException {
        Objects.requireNonNull(projectRoot, "projectRoot must not be null");
        Objects.requireNonNull(definitions, "definitions must not be null");
        Objects.requireNonNull(locale, "locale must not be null");

        WarningLog warningLog = new WarningLog(projectRoot.resolve("logs").resolve("warnings.log"));
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(withRequiredBuiltInUpgradeEffects(definitions));
        Path dataDirectory = projectRoot.resolve("data");
        VariablesConfig variables = new VariablesLoader(warningLog)
            .load(dataDirectory.resolve("variables.json"));
        ContentLoader contentLoader = new ContentLoader(warningLog);
        ContentLoadResult<Talent> talents = contentLoader.loadTalents(
            dataDirectory.resolve("talents.json"),
            registries.runStart()
        );
        ContentLoadResult<Ability> abilities = contentLoader.loadAbilities(
            dataDirectory.resolve("abilities.json"),
            registries.ability()
        );
        ContentLoadResult<EnemyTemplate> enemies = new EnemyTemplateLoader(warningLog)
            .loadEnemies(dataDirectory.resolve("enemies.json"), abilities.validEntries());
        ContentLoadResult<NonAbilityReward> rewards = contentLoader.loadRewards(
            dataDirectory.resolve("rewards.json")
        );
        ContentLoadResult<PermanentUpgradeNode> upgrades = contentLoader.loadUpgrades(
            dataDirectory.resolve("upgrades.json"),
            registries.upgradeAndModifier()
        );
        ContentLoadResult<DifficultyModifierNode> difficultyModifiers = contentLoader.loadDifficultyModifiers(
            dataDirectory.resolve("upgrades.json"),
            registries.upgradeAndModifier()
        );
        UpgradeTree upgradeTree = new UpgradeTree(upgrades.validEntries(), difficultyModifiers.validEntries());
        Localization localization = Localization.loadForBootstrap(
            dataDirectory.resolve("localization"),
            locale,
            Localization.contentNames(enemies.validEntries(), abilities.validEntries(), talents.validEntries()),
            warningLog
        );
        Set<String> knownRewardIds = new HashSet<>();
        abilities.validEntries().forEach(ability -> knownRewardIds.add(ability.id()));
        rewards.validEntries().forEach(reward -> knownRewardIds.add(reward.id()));
        List<Path> csvFiles = rewardPoolFiles(dataDirectory.resolve("pools"), warningLog);
        if (csvFiles.isEmpty()) {
            warningLog.record(dataDirectory.resolve("pools").toString(), null,
                "no reward-pool CSV files found; reward pools are unavailable");
        }
        RewardPoolCatalog rewardPoolCatalog = new RewardPoolCsvLoader(warningLog).loadCatalog(csvFiles, knownRewardIds);
        RewardClaimHandler rewardClaimHandler = new CatalogRewardClaimHandler(rewards.validEntries());

        Set<Integer> knownEnemyIds = new LinkedHashSet<>();
        enemies.validEntries().forEach(enemy -> knownEnemyIds.add(enemy.enemyId()));
        int totalFloors = variables.requireInt("total_floors");
        int maxEnemiesPerCombat = variables.requireInt("max_enemies_per_combat");
        EnemyEncounterPoolLoader enemyPoolLoader = new EnemyEncounterPoolLoader(warningLog);
        Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> enemyEncounterPools =
            enemyPoolLoader.loadFloorPools(
                dataDirectory.resolve("pools"),
                totalFloors,
                knownEnemyIds,
                maxEnemiesPerCombat
            );
        Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> bossEncounterPools =
            enemyPoolLoader.loadBossFloorPools(
                dataDirectory.resolve("pools"),
                totalFloors,
                knownEnemyIds,
                maxEnemiesPerCombat
            );
        Map<Integer, ContentLoadResult<NonCombatEncounterDefinition>> nonCombatEncounterPools =
            new NonCombatEncounterPoolLoader(warningLog)
                .loadFloorPools(dataDirectory.resolve("pools"), totalFloors);
        return new EngineDataBootstrap(
            dataDirectory, warningLog, registries, variables, talents, abilities, enemies, rewards, upgrades,
            difficultyModifiers, upgradeTree, rewardPoolCatalog, rewardClaimHandler, localization,
            enemyEncounterPools, bossEncounterPools, nonCombatEncounterPools
        );
    }

    public ContentLoadResult<Talent> talents() {
        return talents;
    }

    public ContentLoadResult<Ability> abilities() {
        return abilities;
    }

    public Map<String, Ability> abilitiesById() {
        Map<String, Ability> indexed = new LinkedHashMap<>();
        for (Ability ability : abilities.validEntries()) {
            indexed.put(ability.id(), ability);
        }
        return Collections.unmodifiableMap(indexed);
    }

    public ContentLoadResult<EnemyTemplate> enemies() {
        return enemies;
    }

    public ContentLoadResult<NonAbilityReward> rewards() {
        return rewards;
    }

    public Set<String> knownRewardIds() {
        Set<String> ids = new LinkedHashSet<>();
        abilities.validEntries().forEach(ability -> ids.add(ability.id()));
        rewards.validEntries().forEach(reward -> ids.add(reward.id()));
        return Collections.unmodifiableSet(ids);
    }

    public ContentLoadResult<PermanentUpgradeNode> upgrades() {
        return upgrades;
    }

    public ContentLoadResult<DifficultyModifierNode> difficultyModifiers() {
        return difficultyModifiers;
    }

    public UpgradeTree upgradeTree() {
        return upgradeTree;
    }

    public RewardPoolCatalog rewardPoolCatalog() {
        return rewardPoolCatalog;
    }

    public RewardClaimHandler rewardClaimHandler() {
        return rewardClaimHandler;
    }

    public Localization localization() {
        return localization;
    }

    public Localization loadLocalization(Locale locale) throws IOException {
        Objects.requireNonNull(locale, "locale must not be null");
        return Localization.loadForBootstrap(
            dataDirectory.resolve("localization"),
            locale,
            Localization.contentNames(enemies.validEntries(), abilities.validEntries(), talents.validEntries()),
            warningLog
        );
    }

    public Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> enemyEncounterPools() {
        return enemyEncounterPools;
    }

    public Map<Integer, List<EnemyEncounterDefinition>> validEnemyEncounterPools() {
        Map<Integer, List<EnemyEncounterDefinition>> valid = new LinkedHashMap<>();
        for (Map.Entry<Integer, ContentLoadResult<EnemyEncounterDefinition>> entry : enemyEncounterPools.entrySet()) {
            valid.put(entry.getKey(), entry.getValue().validEntries());
        }
        return Collections.unmodifiableMap(valid);
    }

    public Map<Integer, ContentLoadResult<EnemyEncounterDefinition>> bossEncounterPools() {
        return bossEncounterPools;
    }

    public Map<Integer, List<EnemyEncounterDefinition>> validBossEncounterPools() {
        Map<Integer, List<EnemyEncounterDefinition>> valid = new LinkedHashMap<>();
        for (Map.Entry<Integer, ContentLoadResult<EnemyEncounterDefinition>> entry : bossEncounterPools.entrySet()) {
            valid.put(entry.getKey(), entry.getValue().validEntries());
        }
        return Collections.unmodifiableMap(valid);
    }

    public boolean isFloorCombatAvailable(int floor) {
        List<EnemyEncounterDefinition> pool = validEnemyEncounterPools().getOrDefault(floor, List.of());
        return EnemyEncounterPoolLoader.countSelectableEncounters(pool) > 0;
    }

    public boolean isFloorBossCombatAvailable(int floor) {
        List<EnemyEncounterDefinition> bossPool = validBossEncounterPools().getOrDefault(floor, List.of());
        return EnemyEncounterPoolLoader.countSelectableEncounters(bossPool) > 0 || isFloorCombatAvailable(floor);
    }

    public Map<Integer, EnemyTemplate> enemyTemplatesById() {
        Map<Integer, EnemyTemplate> indexed = new LinkedHashMap<>();
        for (EnemyTemplate enemy : enemies.validEntries()) {
            indexed.put(enemy.enemyId(), enemy);
        }
        return Collections.unmodifiableMap(indexed);
    }

    public RunConfig runConfig() {
        return RunConfig.fromVariables(variables);
    }

    public CombatConfig combatConfig() {
        return CombatConfig.fromVariables(variables);
    }

    public NodeContentGenerator nodeContentGenerator() {
        return NodeContentGenerator.weightedCombatEncounters(
            validEnemyEncounterPools(),
            validBossEncounterPools()
        );
    }

    public RunSaveCoordinator.RunDependencies runDependencies() {
        return runDependencies(RecoveryHealModifier.identity(), List.of());
    }

    public RunSaveCoordinator.RunDependencies runDependencies(
        RecoveryHealModifier recoveryHealModifier,
        List<BreakthroughEffect> breakthroughEffects
    ) {
        return new RunSaveCoordinator.RunDependencies(
            runConfig(),
            rewardPoolCatalog,
            abilitiesById(),
            validNonCombatEncounterPools(),
            nodeContentGenerator(),
            recoveryHealModifier,
            rewardClaimHandler,
            breakthroughEffects
        );
    }

    public RunSession createRunSession(
        String runId,
        InitializedRunState initialState,
        MetaProgressionState metaProgression,
        GameRandom random
    ) {
        return createRunSession(
            runId,
            initialState,
            metaProgression,
            random,
            runConfig(),
            Set.of(),
            RecoveryHealModifier.identity(),
            List.of()
        );
    }

    public RunSession createRunSession(
        String runId,
        InitializedRunState initialState,
        MetaProgressionState metaProgression,
        GameRandom random,
        RunConfig config,
        Set<EncounterKey> initialOccurredEncounters,
        RecoveryHealModifier recoveryHealModifier,
        List<BreakthroughEffect> breakthroughEffects
    ) {
        return new RunSession(
            runId,
            initialState,
            metaProgression,
            random,
            config,
            rewardPoolCatalog,
            abilitiesById(),
            validNonCombatEncounterPools(),
            initialOccurredEncounters,
            nodeContentGenerator(),
            recoveryHealModifier,
            rewardClaimHandler,
            breakthroughEffects
        );
    }

    public EncounterOptionResolver encounterOptionResolver() {
        return encounterOptionResolver(Map.of());
    }

    public EncounterOptionResolver encounterOptionResolver(
        Map<String, EncounterOptionResolver.EncounterEffectHandler> customHandlers
    ) {
        return new EncounterOptionResolver(validEnemyEncounterPools(), knownRewardIds(), customHandlers);
    }

    public CombatSession createCombatSession(RunSession run) {
        return createCombatSession(run, DEFAULT_PLAYER_NAME);
    }

    public CombatSession createCombatSession(RunSession run, String playerName) {
        Objects.requireNonNull(run, "run must not be null");
        return run.createCombatSession(
            playerName,
            combatConfig(),
            effectRegistries,
            enemyTemplatesById(),
            validEnemyEncounterPools(),
            warningLog
        );
    }

    public CombatSession startCombatForCurrentNode(RunSession run) {
        return startCombatForCurrentNode(run, DEFAULT_PLAYER_NAME);
    }

    public CombatSession startCombatForCurrentNode(RunSession run, String playerName) {
        Objects.requireNonNull(run, "run must not be null");
        return run.startCombatSession(
            playerName,
            combatConfig(),
            effectRegistries,
            enemyTemplatesById(),
            validEnemyEncounterPools(),
            warningLog
        );
    }

    public Map<Integer, ContentLoadResult<NonCombatEncounterDefinition>> nonCombatEncounterPools() {
        return nonCombatEncounterPools;
    }

    public Map<Integer, List<NonCombatEncounterDefinition>> validNonCombatEncounterPools() {
        Map<Integer, List<NonCombatEncounterDefinition>> valid = new LinkedHashMap<>();
        for (Map.Entry<Integer, ContentLoadResult<NonCombatEncounterDefinition>> entry : nonCombatEncounterPools.entrySet()) {
            valid.put(entry.getKey(), entry.getValue().validEntries());
        }
        return Collections.unmodifiableMap(valid);
    }

    public VariablesConfig variables() {
        return variables;
    }

    public EffectRegistries effectRegistries() {
        return effectRegistries;
    }

    public EventDispatcher eventDispatcher() {
        return new EventDispatcher(variables.requireInt("max_nested_trigger_depth"));
    }

    public WarningLog warningLog() {
        return warningLog;
    }

    private static EffectRegistries.Definitions withRequiredBuiltInUpgradeEffects(
        EffectRegistries.Definitions definitions
    ) {
        Objects.requireNonNull(definitions, "definitions must not be null");
        List<UpgradeAndModifierDefinition> upgradeAndModifierDefinitions =
            new ArrayList<>(definitions.upgradeAndModifier());
        Set<String> registeredIds = new HashSet<>();
        for (UpgradeAndModifierDefinition definition : upgradeAndModifierDefinitions) {
            registeredIds.add(definition.id());
        }
        List<UpgradeAndModifierDefinition> required = new ArrayList<>();
        required.addAll(PreRunUpgradeEffects.all());
        required.addAll(BuiltInCombatDifficultyEffects.all());
        for (UpgradeAndModifierDefinition definition : required) {
            if (registeredIds.add(definition.id())) {
                upgradeAndModifierDefinitions.add(definition);
            }
        }
        return new EffectRegistries.Definitions(
            definitions.immediate(),
            definitions.lingering(),
            definitions.status(),
            definitions.runStart(),
            upgradeAndModifierDefinitions
        );
    }

    private static List<Path> rewardPoolFiles(Path poolsDirectory, WarningLog warningLog) throws IOException {
        if (!Files.isDirectory(poolsDirectory)) {
            warningLog.record(poolsDirectory.toString(), null, "reward pool directory is missing; pools are disabled");
            return List.of();
        }
        try (var files = Files.list(poolsDirectory)) {
            return files
                .filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().toLowerCase().endsWith(".csv"))
                .sorted()
                .toList();
        } catch (IOException exception) {
            warningLog.record(poolsDirectory.toString(), null,
                "could not enumerate reward pool files: " + exception.getMessage());
            return List.of();
        }
    }
}

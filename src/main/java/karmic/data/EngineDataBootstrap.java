package karmic.data;

import karmic.engine.EngineContracts;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EffectRegistries;
import karmic.engine.EventDispatcher;
import karmic.engine.WarningLog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public final class EngineDataBootstrap {
    private final WarningLog warningLog;
    private final EffectRegistries effectRegistries;
    private final VariablesConfig variables;
    private final ContentLoadResult<Talent> talents;
    private final ContentLoadResult<Ability> abilities;
    private final Map<Path, List<EngineContracts.Reward>> rewardPools;

    private EngineDataBootstrap(
        WarningLog warningLog,
        EffectRegistries effectRegistries,
        VariablesConfig variables,
        ContentLoadResult<Talent> talents,
        ContentLoadResult<Ability> abilities,
        Map<Path, List<EngineContracts.Reward>> rewardPools
    ) {
        this.warningLog = warningLog;
        this.effectRegistries = effectRegistries;
        this.variables = variables;
        this.talents = talents;
        this.abilities = abilities;
        this.rewardPools = Map.copyOf(rewardPools);
    }

    public static EngineDataBootstrap start(Path projectRoot, EffectRegistries.Definitions definitions)
        throws IOException {
        WarningLog warningLog = new WarningLog(projectRoot.resolve("logs").resolve("warnings.log"));
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(definitions);
        VariablesConfig variables = new VariablesLoader(warningLog)
            .load(projectRoot.resolve("data").resolve("variables.json"));
        Path dataDirectory = projectRoot.resolve("data");
        ContentLoader contentLoader = new ContentLoader(warningLog);
        ContentLoadResult<Talent> talents = contentLoader.loadTalents(
            dataDirectory.resolve("talents.json"),
            registries.runStart()
        );
        ContentLoadResult<Ability> abilities = contentLoader.loadAbilities(
            dataDirectory.resolve("abilities.json"),
            registries.ability()
        );
        List<Path> csvFiles = rewardPoolFiles(dataDirectory.resolve("pools"), warningLog);
        if (csvFiles.isEmpty()) {
            warningLog.record(dataDirectory.resolve("pools").toString(), null,
                "no reward-pool CSV files found; reward pools are unavailable");
        }
        Map<Path, List<EngineContracts.Reward>> rewards = new RewardPoolCsvLoader(warningLog).loadPools(csvFiles);
        return new EngineDataBootstrap(
            warningLog, registries, variables, talents, abilities, rewards
        );
    }

    public ContentLoadResult<Talent> talents() {
        return talents;
    }

    public ContentLoadResult<Ability> abilities() {
        return abilities;
    }

    public Map<Path, List<EngineContracts.Reward>> rewardPools() {
        return rewardPools;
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

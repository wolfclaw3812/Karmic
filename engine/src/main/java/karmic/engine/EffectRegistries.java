package karmic.engine;

import karmic.engine.EngineContracts.AbilityEffectDefinition;
import karmic.engine.EngineContracts.ImmediateEffectDefinition;
import karmic.engine.EngineContracts.LingeringEffectDefinition;
import karmic.engine.EngineContracts.RunStartEffectDefinition;
import karmic.engine.EngineContracts.StatusEffectDefinition;
import karmic.engine.EngineContracts.UpgradeAndModifierDefinition;

import java.util.ArrayList;
import java.util.List;

public final class EffectRegistries {
    private final EffectRegistry<ImmediateEffectDefinition> immediate = new EffectRegistry<>();
    private final EffectRegistry<AbilityEffectDefinition> ability = new EffectRegistry<>();
    private final EffectRegistry<LingeringEffectDefinition> lingering = new EffectRegistry<>();
    private final EffectRegistry<StatusEffectDefinition> status = new EffectRegistry<>();
    private final EffectRegistry<RunStartEffectDefinition> runStart = new EffectRegistry<>();
    private final EffectRegistry<UpgradeAndModifierDefinition> upgradeAndModifier = new EffectRegistry<>();
    private boolean initialized;

    public synchronized void initialize(Definitions definitions) {
        if (initialized) {
            throw new IllegalStateException("Effect registries are already initialized");
        }
        immediate.initialize(definitions.immediate());
        ability.initialize(combineAbilityEffects(definitions));
        lingering.initialize(definitions.lingering());
        status.initialize(definitions.status());
        runStart.initialize(definitions.runStart());
        upgradeAndModifier.initialize(definitions.upgradeAndModifier());
        initialized = true;
    }

    public EffectRegistry<ImmediateEffectDefinition> immediate() {
        return immediate;
    }

    public EffectRegistry<AbilityEffectDefinition> ability() {
        return ability;
    }

    public EffectRegistry<LingeringEffectDefinition> lingering() {
        return lingering;
    }

    public EffectRegistry<StatusEffectDefinition> status() {
        return status;
    }

    public EffectRegistry<RunStartEffectDefinition> runStart() {
        return runStart;
    }

    public EffectRegistry<UpgradeAndModifierDefinition> upgradeAndModifier() {
        return upgradeAndModifier;
    }

    public boolean isInitialized() {
        return initialized;
    }

    private static List<AbilityEffectDefinition> combineAbilityEffects(Definitions definitions) {
        List<AbilityEffectDefinition> result = new ArrayList<>();
        result.addAll(definitions.immediate());
        result.addAll(definitions.lingering());
        return result;
    }

    public record Definitions(
        List<ImmediateEffectDefinition> immediate,
        List<LingeringEffectDefinition> lingering,
        List<StatusEffectDefinition> status,
        List<RunStartEffectDefinition> runStart,
        List<UpgradeAndModifierDefinition> upgradeAndModifier
    ) {
        public Definitions {
            immediate = List.copyOf(immediate);
            lingering = List.copyOf(lingering);
            status = List.copyOf(status);
            runStart = List.copyOf(runStart);
            upgradeAndModifier = List.copyOf(upgradeAndModifier);
        }

        public static Definitions empty() {
            return new Definitions(List.of(), List.of(), List.of(), List.of(), List.of());
        }
    }
}

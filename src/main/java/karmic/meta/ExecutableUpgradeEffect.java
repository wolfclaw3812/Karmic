package karmic.meta;

import karmic.engine.EngineContracts.UpgradeAndModifierDefinition;

public interface ExecutableUpgradeEffect extends UpgradeAndModifierDefinition {
    void apply(RunInitializationContext context);
}

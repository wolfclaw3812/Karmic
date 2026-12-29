package karmic.meta;

import karmic.engine.EngineContracts.UpgradeAndModifierDefinition;

import java.util.Map;

public interface ExecutableUpgradeEffect extends UpgradeAndModifierDefinition {
    void apply(RunInitializationContext context);

    default void apply(RunInitializationContext context, Map<String, Object> params) {
        apply(context);
    }
}

package karmic.meta;

import karmic.engine.EngineContracts.RunStartEffectDefinition;

import java.util.Map;

public interface ExecutableRunStartEffect extends RunStartEffectDefinition {
    void apply(RunInitializationContext context);

    default void apply(RunInitializationContext context, Map<String, Object> params) {
        apply(context);
    }
}

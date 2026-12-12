package karmic.meta;

import karmic.engine.EngineContracts.RunStartEffectDefinition;

public interface ExecutableRunStartEffect extends RunStartEffectDefinition {
    void apply(RunInitializationContext context);
}

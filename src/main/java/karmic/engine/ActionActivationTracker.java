package karmic.engine;

import java.util.HashSet;
import java.util.Set;

public final class ActionActivationTracker {
    private final Set<String> activatedInstances = new HashSet<>();

    EventDispatcher.ActivationResult activate(
        String instanceId,
        String sourceInstanceId,
        int depth,
        int maximumDepth,
        Runnable activation,
        Runnable consumeCharge
    ) {
        if (depth > maximumDepth) {
            return EventDispatcher.ActivationResult.DEPTH_LIMIT;
        }
        if (instanceId.equals(sourceInstanceId)) {
            return EventDispatcher.ActivationResult.SELF_TRIGGER;
        }
        if (!activatedInstances.add(instanceId)) {
            return EventDispatcher.ActivationResult.ALREADY_ACTIVATED;
        }
        activation.run();
        consumeCharge.run();
        return EventDispatcher.ActivationResult.ACTIVATED;
    }
}

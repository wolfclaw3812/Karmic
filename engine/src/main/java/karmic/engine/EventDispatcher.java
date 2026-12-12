package karmic.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

public final class EventDispatcher {
    private final int maximumDepth;
    private final Map<String, List<LingeringEffectHandler>> handlersByEvent = new HashMap<>();

    public EventDispatcher(int maximumDepth) {
        if (maximumDepth < 1) {
            throw new IllegalArgumentException("maximumDepth must be at least one");
        }
        this.maximumDepth = maximumDepth;
    }

    public synchronized void register(String event, LingeringEffectHandler handler) {
        if (event == null || event.isBlank()) {
            throw new IllegalArgumentException("event must not be blank");
        }
        if (handler == null) {
            throw new IllegalArgumentException("handler must not be null");
        }
        handlersByEvent.computeIfAbsent(event, ignored -> new ArrayList<>()).add(handler);
    }

    public synchronized boolean unregister(String event, String instanceId) {
        if (event == null || instanceId == null) {
            return false;
        }
        List<LingeringEffectHandler> handlers = handlersByEvent.get(event);
        if (handlers == null) {
            return false;
        }
        return handlers.removeIf(handler -> handler.instanceId().equals(instanceId));
    }

    public synchronized void clear() {
        handlersByEvent.clear();
    }

    public List<ActivationResult> dispatch(String event, Object payload, ActionActivationTracker action) {
        return dispatch(event, payload, action, null, 1);
    }

    private List<ActivationResult> dispatch(
        String event,
        Object payload,
        ActionActivationTracker action,
        String sourceInstanceId,
        int depth
    ) {
        List<LingeringEffectHandler> handlers;
        synchronized (this) {
            handlers = List.copyOf(handlersByEvent.getOrDefault(event, List.of()));
        }

        List<ActivationResult> results = new ArrayList<>(handlers.size());
        for (LingeringEffectHandler handler : handlers) {
            if (!handler.condition().test(payload)) {
                results.add(ActivationResult.CONDITION_FALSE);
                continue;
            }
            ActivationResult result = action.activate(
                handler.instanceId(),
                sourceInstanceId,
                depth,
                maximumDepth,
                () -> handler.activation().activate(
                    new TriggerContext(this, action, payload, handler.instanceId(), depth)
                ),
                handler.consumeCharge()
            );
            results.add(result);
        }
        return List.copyOf(results);
    }

    public enum ActivationResult {
        ACTIVATED,
        CONDITION_FALSE,
        SELF_TRIGGER,
        ALREADY_ACTIVATED,
        DEPTH_LIMIT
    }

    public record LingeringEffectHandler(
        String instanceId,
        Predicate<Object> condition,
        EffectAction activation,
        Runnable consumeCharge
    ) {
        public LingeringEffectHandler {
            if (instanceId == null || instanceId.isBlank()) {
                throw new IllegalArgumentException("instanceId must not be blank");
            }
            if (condition == null || activation == null || consumeCharge == null) {
                throw new IllegalArgumentException("handler callbacks must not be null");
            }
        }
    }

    @FunctionalInterface
    public interface EffectAction {
        void activate(TriggerContext context);
    }

    public record TriggerContext(
        EventDispatcher dispatcher,
        ActionActivationTracker action,
        Object payload,
        String sourceInstanceId,
        int depth
    ) {
        public List<ActivationResult> dispatch(String event, Object nextPayload) {
            return dispatcher.dispatch(event, nextPayload, action, sourceInstanceId, depth + 1);
        }
    }
}

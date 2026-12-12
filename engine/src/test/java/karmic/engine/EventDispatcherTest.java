package karmic.engine;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class EventDispatcherTest {
    public static void main(String[] args) {
        activationIsTrackedPerActionAndChargeOnlyDecrementsWhenActivated();
        selfTriggerAndDepthLimitPreserveCharges();
        initialActivationCountsAsDepthOne();
    }

    private static void activationIsTrackedPerActionAndChargeOnlyDecrementsWhenActivated() {
        EventDispatcher dispatcher = new EventDispatcher(10);
        AtomicInteger activations = new AtomicInteger();
        AtomicInteger charges = new AtomicInteger();
        dispatcher.register("ON_TURN_START", handler("effect-a", payload -> false, ignored -> {
            activations.incrementAndGet();
        }, charges));
        dispatcher.register("ON_TURN_END", handler("effect-a", payload -> true, ignored -> {
            activations.incrementAndGet();
        }, charges));

        ActionActivationTracker action = new ActionActivationTracker();
        check(dispatcher.dispatch("ON_TURN_START", null, action)
                .equals(List.of(EventDispatcher.ActivationResult.CONDITION_FALSE)),
            "false conditions must prevent activation");
        check(dispatcher.dispatch("ON_TURN_END", null, action)
                .equals(List.of(EventDispatcher.ActivationResult.ACTIVATED)),
            "conditions may allow activation later in the same action");
        check(dispatcher.dispatch("ON_TURN_END", null, action)
                .equals(List.of(EventDispatcher.ActivationResult.ALREADY_ACTIVATED)),
            "one lingering instance may activate at most once per action");
        check(activations.get() == 1 && charges.get() == 1,
            "cancelled activations must not consume charges");
    }

    private static void selfTriggerAndDepthLimitPreserveCharges() {
        EventDispatcher dispatcher = new EventDispatcher(10);
        AtomicInteger charges = new AtomicInteger();
        dispatcher.register("SELF", handler("self", payload -> true,
            context -> context.dispatch("SELF", null), charges));
        check(dispatcher.dispatch("SELF", null, new ActionActivationTracker())
                .equals(List.of(EventDispatcher.ActivationResult.ACTIVATED)),
            "the initial activation should execute");
        check(charges.get() == 1, "self-trigger cancellation must not consume another charge");

        EventDispatcher chain = new EventDispatcher(2);
        AtomicInteger chainCharges = new AtomicInteger();
        chain.register("A", handler("a", payload -> true, context -> context.dispatch("B", null), chainCharges));
        chain.register("B", handler("b", payload -> true, context -> context.dispatch("C", null), chainCharges));
        chain.register("C", handler("c", payload -> true, ignored -> {}, chainCharges));
        ActionActivationTracker action = new ActionActivationTracker();
        check(chain.dispatch("A", null, action).equals(List.of(EventDispatcher.ActivationResult.ACTIVATED)),
            "the first activation must run");
        check(chainCharges.get() == 2, "the activation beyond the depth limit must not consume a charge");
    }

    private static void initialActivationCountsAsDepthOne() {
        EventDispatcher dispatcher = new EventDispatcher(1);
        AtomicInteger charges = new AtomicInteger();
        dispatcher.register("A", handler("a", payload -> true, context -> context.dispatch("B", null), charges));
        dispatcher.register("B", handler("b", payload -> true, ignored -> {}, charges));
        check(dispatcher.dispatch("A", null, new ActionActivationTracker())
                .equals(List.of(EventDispatcher.ActivationResult.ACTIVATED)),
            "the top-level activation must count as depth one");
        check(charges.get() == 1, "a child at depth two must exceed a depth-one limit");
    }

    private static EventDispatcher.LingeringEffectHandler handler(
        String id,
        java.util.function.Predicate<Object> condition,
        EventDispatcher.EffectAction action,
        AtomicInteger charges
    ) {
        return new EventDispatcher.LingeringEffectHandler(id, condition, action, charges::incrementAndGet);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}

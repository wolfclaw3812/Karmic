package karmic.engine;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class EventDispatcherTest {
    public static void main(String[] args) {
        new EventDispatcherTest().falseConditionPreventsActivation();
        new EventDispatcherTest().sameEffectMayActivateLaterInActionAfterConditionFails();
        new EventDispatcherTest().lingeringInstanceActivatesAtMostOncePerAction();
        new EventDispatcherTest().onlySuccessfulActivationsConsumeCharges();
        new EventDispatcherTest().selfTriggerIsCancelledWithoutConsumingCharge();
        new EventDispatcherTest().activationBeyondDepthLimitDoesNotConsumeCharge();
        new EventDispatcherTest().initialActivationCountsAsDepthOne();
    }

    private final AtomicInteger activations = new AtomicInteger();
    private final AtomicInteger charges = new AtomicInteger();

    /** effect-a is registered on ON_TURN_START (condition false) and ON_TURN_END (condition true). */
    private EventDispatcher conditionalDispatcher() {
        EventDispatcher dispatcher = new EventDispatcher(10);
        dispatcher.register("ON_TURN_START", handler("effect-a", payload -> false, ignored -> {
            activations.incrementAndGet();
        }, charges));
        dispatcher.register("ON_TURN_END", handler("effect-a", payload -> true, ignored -> {
            activations.incrementAndGet();
        }, charges));
        return dispatcher;
    }

    @Test
    void falseConditionPreventsActivation() {
        EventDispatcher dispatcher = conditionalDispatcher();
        check(dispatcher.dispatch("ON_TURN_START", null, new ActionActivationTracker())
                .equals(List.of(EventDispatcher.ActivationResult.CONDITION_FALSE)),
            "false conditions must prevent activation");
        check(activations.get() == 0, "a false condition must not run the effect");
    }

    @Test
    void sameEffectMayActivateLaterInActionAfterConditionFails() {
        EventDispatcher dispatcher = conditionalDispatcher();
        ActionActivationTracker action = new ActionActivationTracker();
        dispatcher.dispatch("ON_TURN_START", null, action);
        check(dispatcher.dispatch("ON_TURN_END", null, action)
                .equals(List.of(EventDispatcher.ActivationResult.ACTIVATED)),
            "conditions may allow activation later in the same action");
    }

    @Test
    void lingeringInstanceActivatesAtMostOncePerAction() {
        EventDispatcher dispatcher = conditionalDispatcher();
        ActionActivationTracker action = new ActionActivationTracker();
        dispatcher.dispatch("ON_TURN_END", null, action);
        check(dispatcher.dispatch("ON_TURN_END", null, action)
                .equals(List.of(EventDispatcher.ActivationResult.ALREADY_ACTIVATED)),
            "one lingering instance may activate at most once per action");
    }

    @Test
    void onlySuccessfulActivationsConsumeCharges() {
        EventDispatcher dispatcher = conditionalDispatcher();
        ActionActivationTracker action = new ActionActivationTracker();
        dispatcher.dispatch("ON_TURN_START", null, action);
        dispatcher.dispatch("ON_TURN_END", null, action);
        dispatcher.dispatch("ON_TURN_END", null, action);
        check(activations.get() == 1 && charges.get() == 1,
            "cancelled activations must not consume charges");
    }

    @Test
    void selfTriggerIsCancelledWithoutConsumingCharge() {
        EventDispatcher dispatcher = new EventDispatcher(10);
        dispatcher.register("SELF", handler("self", payload -> true,
            context -> context.dispatch("SELF", null), charges));
        check(dispatcher.dispatch("SELF", null, new ActionActivationTracker())
                .equals(List.of(EventDispatcher.ActivationResult.ACTIVATED)),
            "the initial activation should execute");
        check(charges.get() == 1, "self-trigger cancellation must not consume another charge");
    }

    @Test
    void activationBeyondDepthLimitDoesNotConsumeCharge() {
        EventDispatcher chain = new EventDispatcher(2);
        chain.register("A", handler("a", payload -> true, context -> context.dispatch("B", null), charges));
        chain.register("B", handler("b", payload -> true, context -> context.dispatch("C", null), charges));
        chain.register("C", handler("c", payload -> true, ignored -> {}, charges));
        check(chain.dispatch("A", null, new ActionActivationTracker())
                .equals(List.of(EventDispatcher.ActivationResult.ACTIVATED)),
            "the first activation must run");
        check(charges.get() == 2, "the activation beyond the depth limit must not consume a charge");
    }

    @Test
    void initialActivationCountsAsDepthOne() {
        EventDispatcher dispatcher = new EventDispatcher(1);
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

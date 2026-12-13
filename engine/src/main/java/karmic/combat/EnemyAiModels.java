package karmic.combat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Data-driven enemy AI contracts supporting Slay-the-Spire-style state machines,
 * priority/weighted/random action selection, multi-card combos, declarative conditions,
 * and targeting policies.
 */
public final class EnemyAiModels {
    private EnemyAiModels() {}

    public enum SelectionMode {
        RANDOM,
        PRIORITY,
        WEIGHTED
    }

    public enum TargetPolicy {
        RANDOM,
        PLAYER,
        LOWEST_HP,
        HIGHEST_HP,
        SELF
    }

    public enum TransitionTrigger {
        TURN_START,
        AFTER_ACTION,
        TURN_END
    }

    public record StatusCondition(String statusId, int minStacks) {
        public StatusCondition {
            if (statusId == null || statusId.isBlank()) {
                throw new IllegalArgumentException("statusId must not be blank");
            }
            if (minStacks < 1) {
                throw new IllegalArgumentException("minStacks must be >= 1");
            }
        }
    }

    /**
     * Composable condition evaluated against the acting participant, candidate target,
     * battlefield state, and per-rule usage history. All non-null predicates must hold.
     */
    public record AiCondition(
        Double selfHpPercentBelow,
        Double selfHpPercentAbove,
        StatusCondition selfHasStatus,
        String selfMissingStatus,
        Boolean selfHasNegativeStatus,
        Integer selfBlockBelow,
        Double targetHpPercentBelow,
        StatusCondition targetHasStatus,
        String targetMissingStatus,
        Boolean targetHasBlock,
        Integer turnAtLeast,
        Integer turnMultipleOf,
        Integer livingAlliesAtLeast,
        Integer livingAlliesBelow,
        Integer maxUsesPerTurn,
        Integer maxUsesPerCombat,
        Integer cooldownTurns
    ) {
        public static final AiCondition EMPTY = new AiCondition(
            null, null, null, null, null, null,
            null, null, null, null,
            null, null, null, null,
            null, null, null
        );

        public AiCondition {
            validatePercent("selfHpPercentBelow", selfHpPercentBelow);
            validatePercent("selfHpPercentAbove", selfHpPercentAbove);
            validatePercent("targetHpPercentBelow", targetHpPercentBelow);
            if (selfMissingStatus != null && selfMissingStatus.isBlank()) {
                throw new IllegalArgumentException("selfMissingStatus must not be blank");
            }
            if (targetMissingStatus != null && targetMissingStatus.isBlank()) {
                throw new IllegalArgumentException("targetMissingStatus must not be blank");
            }
            if (selfBlockBelow != null && selfBlockBelow < 0) {
                throw new IllegalArgumentException("selfBlockBelow must be >= 0");
            }
            if (turnAtLeast != null && turnAtLeast < 1) {
                throw new IllegalArgumentException("turnAtLeast must be >= 1");
            }
            if (turnMultipleOf != null && turnMultipleOf < 1) {
                throw new IllegalArgumentException("turnMultipleOf must be >= 1");
            }
            if (livingAlliesAtLeast != null && livingAlliesAtLeast < 0) {
                throw new IllegalArgumentException("livingAlliesAtLeast must be >= 0");
            }
            if (livingAlliesBelow != null && livingAlliesBelow < 0) {
                throw new IllegalArgumentException("livingAlliesBelow must be >= 0");
            }
            if (maxUsesPerTurn != null && maxUsesPerTurn < 1) {
                throw new IllegalArgumentException("maxUsesPerTurn must be >= 1");
            }
            if (maxUsesPerCombat != null && maxUsesPerCombat < 1) {
                throw new IllegalArgumentException("maxUsesPerCombat must be >= 1");
            }
            if (cooldownTurns != null && cooldownTurns < 1) {
                throw new IllegalArgumentException("cooldownTurns must be >= 1");
            }
        }

        public boolean hasTargetPredicates() {
            return targetHpPercentBelow != null
                || targetHasStatus != null
                || targetMissingStatus != null
                || targetHasBlock != null;
        }

        private static void validatePercent(String name, Double value) {
            if (value != null && (!Double.isFinite(value) || value < 0.0 || value > 100.0)) {
                throw new IllegalArgumentException(name + " must be finite and in [0, 100]");
            }
        }
    }

    /**
     * Single-ability rule or multi-card combo rule within an AI state.
     */
    public record AiRule(
        List<String> abilities,
        AiCondition when,
        int weight,
        TargetPolicy targetPolicy,
        boolean requireFullQiUpfront,
        boolean reserveQi,
        Integer maxConsecutive
    ) {
        public AiRule {
            Objects.requireNonNull(abilities, "abilities must not be null");
            if (abilities.isEmpty()) {
                throw new IllegalArgumentException("abilities must contain at least one ability ID");
            }
            for (String abilityId : abilities) {
                if (abilityId == null || abilityId.isBlank()) {
                    throw new IllegalArgumentException("ability ID in AI rule must not be blank");
                }
            }
            abilities = List.copyOf(abilities);
            when = when == null ? AiCondition.EMPTY : when;
            if (weight < 1) {
                throw new IllegalArgumentException("weight must be >= 1");
            }
            targetPolicy = targetPolicy == null ? TargetPolicy.RANDOM : targetPolicy;
            if (maxConsecutive != null && maxConsecutive < 1) {
                throw new IllegalArgumentException("maxConsecutive must be >= 1");
            }
        }

        public boolean isCombo() {
            return abilities.size() > 1;
        }

        public static AiRule ability(String abilityId) {
            return new AiRule(List.of(abilityId), AiCondition.EMPTY, 1, TargetPolicy.RANDOM, true, false, null);
        }

        public static AiRule combo(List<String> abilityIds) {
            return new AiRule(abilityIds, AiCondition.EMPTY, 1, TargetPolicy.RANDOM, true, false, null);
        }
    }

    /**
     * State transition evaluated on TURN_START, AFTER_ACTION, or TURN_END.
     */
    public record AiTransition(
        TransitionTrigger trigger,
        String afterAbility,
        AiCondition when,
        String toState
    ) {
        public AiTransition {
            trigger = trigger == null ? TransitionTrigger.TURN_END : trigger;
            if (afterAbility != null && afterAbility.isBlank()) {
                throw new IllegalArgumentException("afterAbility must not be blank");
            }
            when = when == null ? AiCondition.EMPTY : when;
            if (toState == null || toState.isBlank()) {
                throw new IllegalArgumentException("toState must not be blank");
            }
        }
    }

    public record AiState(
        SelectionMode mode,
        List<AiRule> rules,
        List<AiTransition> transitions
    ) {
        public AiState {
            mode = mode == null ? SelectionMode.RANDOM : mode;
            rules = rules == null ? List.of() : List.copyOf(rules);
            transitions = transitions == null ? List.of() : List.copyOf(transitions);
        }
    }

    /**
     * Complete AI profile for an enemy template.
     * {@link #EMPTY} indicates baseline random valid-ability selection.
     */
    public record EnemyAiProfile(
        String initialState,
        Map<String, AiState> states
    ) {
        public static final String DEFAULT_STATE = "default";
        public static final EnemyAiProfile EMPTY = new EnemyAiProfile(null, Map.of());

        public EnemyAiProfile {
            if (states == null || states.isEmpty()) {
                initialState = null;
                states = Map.of();
            } else {
                Map<String, AiState> copy = new LinkedHashMap<>();
                for (Map.Entry<String, AiState> entry : states.entrySet()) {
                    if (entry.getKey() == null || entry.getKey().isBlank()) {
                        throw new IllegalArgumentException("AI state name must not be blank");
                    }
                    Objects.requireNonNull(entry.getValue(), "AI state must not be null");
                    copy.put(entry.getKey(), entry.getValue());
                }
                states = Map.copyOf(copy);
                if (initialState == null || initialState.isBlank()) {
                    initialState = states.containsKey(DEFAULT_STATE)
                        ? DEFAULT_STATE
                        : states.keySet().iterator().next();
                } else if (!states.containsKey(initialState)) {
                    throw new IllegalArgumentException("initialState '" + initialState + "' is not defined in states");
                }
                for (Map.Entry<String, AiState> entry : states.entrySet()) {
                    for (AiTransition transition : entry.getValue().transitions()) {
                        if (!states.containsKey(transition.toState())) {
                            throw new IllegalArgumentException(
                                "Transition in state '" + entry.getKey() + "' targets unknown state '"
                                    + transition.toState() + "'"
                            );
                        }
                    }
                }
            }
        }

        public boolean isEmpty() {
            return states.isEmpty();
        }

        public static EnemyAiProfile singleState(SelectionMode mode, List<AiRule> rules) {
            return new EnemyAiProfile(DEFAULT_STATE, Map.of(DEFAULT_STATE, new AiState(mode, rules, List.of())));
        }
    }
}

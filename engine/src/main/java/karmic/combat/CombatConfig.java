package karmic.combat;

import karmic.data.VariablesConfig;
import karmic.run.RealmProgression;

import java.util.List;
import java.util.Objects;

/**
 * Global combat rules configuration sourced from variables.json.
 */
public record CombatConfig(
    int maxNestedTriggerDepth,
    int maxEnemiesPerCombat,
    int maxQiPerElement,
    int maxStatusStacks,
    List<Integer> baseQiDrawnByRealm
) {
    private static final int REALM_COUNT = RealmProgression.MAX_REALM - RealmProgression.MIN_REALM + 1;
    private static final List<Integer> DEFAULT_BASE_QI_DRAWN_BY_REALM = List.of(0, 0, 0, 0, 0);

    public CombatConfig {
        if (maxNestedTriggerDepth < 1) {
            throw new IllegalArgumentException("maxNestedTriggerDepth must be at least 1");
        }
        if (maxEnemiesPerCombat < 1) {
            throw new IllegalArgumentException("maxEnemiesPerCombat must be at least 1");
        }
        if (maxQiPerElement < 1) {
            throw new IllegalArgumentException("maxQiPerElement must be at least 1");
        }
        if (maxStatusStacks < 1) {
            throw new IllegalArgumentException("maxStatusStacks must be at least 1");
        }
        Objects.requireNonNull(baseQiDrawnByRealm, "baseQiDrawnByRealm must not be null");
        if (baseQiDrawnByRealm.size() != REALM_COUNT) {
            throw new IllegalArgumentException(
                "baseQiDrawnByRealm must contain " + REALM_COUNT + " values for Realms 1 through 5"
            );
        }
        for (Integer drawCount : baseQiDrawnByRealm) {
            if (drawCount == null || drawCount < 0) {
                throw new IllegalArgumentException("baseQiDrawnByRealm values must be non-negative");
            }
        }
        baseQiDrawnByRealm = List.copyOf(baseQiDrawnByRealm);
    }

    public CombatConfig(
        int maxNestedTriggerDepth,
        int maxEnemiesPerCombat,
        int maxQiPerElement,
        int maxStatusStacks
    ) {
        this(
            maxNestedTriggerDepth,
            maxEnemiesPerCombat,
            maxQiPerElement,
            maxStatusStacks,
            DEFAULT_BASE_QI_DRAWN_BY_REALM
        );
    }

    public int baseQiDrawnForRealm(int realmLevel) {
        if (realmLevel < RealmProgression.MIN_REALM || realmLevel > RealmProgression.MAX_REALM) {
            throw new IllegalArgumentException("realmLevel must be in 1..5");
        }
        return baseQiDrawnByRealm.get(realmLevel - RealmProgression.MIN_REALM);
    }

    public static CombatConfig fromVariables(VariablesConfig variables) {
        Objects.requireNonNull(variables, "variables must not be null");
        return new CombatConfig(
            variables.requireInt("max_nested_trigger_depth"),
            variables.requireInt("max_enemies_per_combat"),
            variables.requireInt("max_qi_per_element"),
            variables.requireInt("max_status_stacks"),
            variables.baseQiDrawnByRealm()
        );
    }
}

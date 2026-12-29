package karmic.combat;

import karmic.engine.EngineContracts.UpgradeAndModifierDefinition;

import java.util.Map;

/**
 * Difficulty modifier effect applied once to each initial enemy at the start of combat
 * (after {@code CombatStarted}, before passives and {@code ON_COMBAT_START}).
 */
public interface CombatStartDifficultyEffect extends UpgradeAndModifierDefinition {
    void applyToEnemyAtCombatStart(CombatParticipant enemy, Map<String, Object> params);

    record Invocation(String effectId, Map<String, Object> params) {
        public Invocation {
            if (effectId == null || effectId.isBlank()) {
                throw new IllegalArgumentException("effectId must not be blank");
            }
            params = params == null ? Map.of() : Map.copyOf(params);
        }

        public Invocation(String effectId) {
            this(effectId, Map.of());
        }
    }
}

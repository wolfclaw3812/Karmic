package karmic.combat;

import karmic.engine.EngineContracts.UpgradeAndModifierDefinition;

import java.util.List;
import java.util.Map;

/**
 * Built-in battle-start difficulty modifier effects applied once to all initial enemies
 * when combat is initiated.
 */
public final class BuiltInCombatDifficultyEffects {
    public static final String ENEMY_MAX_HP_PERCENT = "enemy_max_hp_percent";
    public static final String ENEMY_SPEED_PERCENT = "enemy_speed_percent";

    private BuiltInCombatDifficultyEffects() {}

    public static List<UpgradeAndModifierDefinition> all() {
        return List.of(
            effect(ENEMY_MAX_HP_PERCENT, (enemy, params) -> {
                double percent = requirePercent(ENEMY_MAX_HP_PERCENT, params);
                double multiplier = 1.0 + percent;
                int updatedMaxHp = Math.max(1, (int) Math.floor(enemy.maxHp() * multiplier));
                int updatedCurrentHp = Math.max(1, Math.min(updatedMaxHp, (int) Math.floor(enemy.currentHp() * multiplier)));
                enemy.setMaxHp(updatedMaxHp);
                enemy.setCurrentHp(updatedCurrentHp);
            }),
            effect(ENEMY_SPEED_PERCENT, (enemy, params) -> {
                double percent = requirePercent(ENEMY_SPEED_PERCENT, params);
                double updatedSpeed = Math.max(0.0, enemy.speed() * (1.0 + percent));
                enemy.setSpeed(updatedSpeed);
            })
        );
    }

    @FunctionalInterface
    private interface EnemyEffectHandler {
        void apply(CombatParticipant enemy, Map<String, Object> params);
    }

    private static CombatStartDifficultyEffect effect(String id, EnemyEffectHandler handler) {
        return new CombatStartDifficultyEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void applyToEnemyAtCombatStart(CombatParticipant enemy, Map<String, Object> params) {
                handler.apply(enemy, params == null ? Map.of() : params);
            }
        };
    }

    private static double requirePercent(String effectId, Map<String, Object> params) {
        Object raw = params.get("percent");
        if (raw instanceof Number number && Double.isFinite(number.doubleValue())) {
            return number.doubleValue();
        }
        throw new IllegalArgumentException(
            "Difficulty effect '" + effectId + "' requires finite numeric parameter 'percent'"
        );
    }
}

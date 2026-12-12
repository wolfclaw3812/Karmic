package karmic.run;

import java.util.Set;

/**
 * Injectable hook for future Difficulty Modifiers affecting Recovery node healing.
 * Defaults to identity while Difficulty Modifier effects remain deferred.
 */
@FunctionalInterface
public interface RecoveryHealModifier {
    int adjustHealAmount(int baseHealAmount, int currentHp, int maxHp, Set<String> activeDifficultyModifierIds);

    static RecoveryHealModifier identity() {
        return (baseHealAmount, currentHp, maxHp, activeDifficultyModifierIds) -> baseHealAmount;
    }
}

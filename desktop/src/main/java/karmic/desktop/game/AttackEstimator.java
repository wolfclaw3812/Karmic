package karmic.desktop.game;

import karmic.combat.CombatConfig;
import karmic.combat.CombatSnapshot.LingeringEffectSnapshot;
import karmic.combat.CombatSnapshot.ParticipantSnapshot;
import karmic.combat.CombatSnapshot.StatusSnapshot;

/**
 * Estimates outgoing Attack damage for live ability numbers and target previews using the 3-zone formula
 * with the common modifiers: Strength and next_attack_damage ({@code baseAdd}), Sharpness ({@code bonusAdd}),
 * Ferocity ({@code bonusMult}), Weak and target Vulnerable ({@code finalMult}). Other lingering hooks are ignored.
 */
public final class AttackEstimator {
    private AttackEstimator() {}

    public static int estimate(
        double baseAmount,
        double potencyMultiplier,
        ParticipantSnapshot attacker,
        ParticipantSnapshot target,
        CombatConfig config
    ) {
        double base = baseAmount * potencyMultiplier;
        double baseAdd = statusStacks(attacker, "strength") + lingeringStacks(attacker, "next_attack_damage");
        double bonusAdd = lingeringStacks(attacker, "sharpness");
        double bonusMult = 1.0 + (config.ferocityAttackMultiplier() - 1.0) * lingeringStacks(attacker, "ferocity");
        double finalMult = 1.0;
        if (statusStacks(attacker, "weak") > 0) {
            finalMult *= config.weakAttackMultiplier();
        }
        if (target != null && statusStacks(target, "vulnerable") > 0) {
            finalMult *= config.vulnerableAttackMultiplier();
        }
        return (int) Math.max(0, Math.floor(((base + baseAdd) + bonusAdd) * bonusMult * finalMult));
    }

    static int statusStacks(ParticipantSnapshot participant, String statusId) {
        if (participant == null) {
            return 0;
        }
        int total = 0;
        for (StatusSnapshot status : participant.statuses()) {
            if (status.statusId().equals(statusId)) {
                total += status.stacks();
            }
        }
        return total;
    }

    static int lingeringStacks(ParticipantSnapshot participant, String effectId) {
        if (participant == null) {
            return 0;
        }
        int total = 0;
        for (LingeringEffectSnapshot effect : participant.lingeringEffects()) {
            if (effect.effectId().equals(effectId)) {
                total += effect.stacks();
            }
        }
        return total;
    }
}

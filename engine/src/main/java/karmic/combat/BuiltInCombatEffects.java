package karmic.combat;

import karmic.combat.CombatEffects.CombatImmediateEffect;
import karmic.combat.CombatEffects.CombatStatusContext;
import karmic.combat.CombatEffects.CombatStatusEffect;
import karmic.combat.CombatEvents.MutableModifierZones;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.StatusPolarity;

import java.util.Objects;

/**
 * Built-in factory methods for standard immediate combat effects and core statuses
 * (Attack, Defend, EffectDamage, DirectHpChange, ApplyStatus, RemoveStatus, GainQi, DrawQi,
 * ApplyLingering, Poison, Vulnerable).
 */
public final class BuiltInCombatEffects {
    private BuiltInCombatEffects() {}

    public static CombatImmediateEffect attack(String id, double baseDamage) {
        Objects.requireNonNull(id, "id must not be null");
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                for (int targetId : context.targetEntityIds()) {
                    context.dealAttackDamage(context.sourceEntityId(), targetId, baseDamage);
                }
            }
        };
    }

    public static CombatImmediateEffect defend(String id, double baseBlock) {
        Objects.requireNonNull(id, "id must not be null");
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                if (context.targetEntityIds().isEmpty()) {
                    context.grantDefendBlock(context.sourceEntityId(), context.sourceEntityId(), baseBlock);
                    return;
                }
                for (int targetId : context.targetEntityIds()) {
                    context.grantDefendBlock(context.sourceEntityId(), targetId, baseBlock);
                }
            }
        };
    }

    public static CombatImmediateEffect effectDamage(String id, double flatDamage) {
        Objects.requireNonNull(id, "id must not be null");
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                for (int targetId : context.targetEntityIds()) {
                    context.dealEffectDamage(context.sourceEntityId(), targetId, flatDamage);
                }
            }
        };
    }

    public static CombatImmediateEffect directHpChange(String id, int deltaHp) {
        Objects.requireNonNull(id, "id must not be null");
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                for (int targetId : context.targetEntityIds()) {
                    context.applyDirectHpChange(context.sourceEntityId(), targetId, deltaHp);
                }
            }
        };
    }

    public static CombatImmediateEffect applyStatus(String id, String statusId, int stacks) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(statusId, "statusId must not be null");
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                for (int targetId : context.targetEntityIds()) {
                    context.applyStatus(context.sourceEntityId(), targetId, statusId, stacks);
                }
            }
        };
    }

    public static CombatImmediateEffect removeStatus(String id, String statusId, Integer stacksToRemove) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(statusId, "statusId must not be null");
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                for (int targetId : context.targetEntityIds()) {
                    context.removeStatus(targetId, statusId, stacksToRemove);
                }
            }
        };
    }

    public static CombatImmediateEffect gainQi(String id, Element element, int amount) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(element, "element must not be null");
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                for (int targetId : context.targetEntityIds()) {
                    context.gainQi(targetId, element, amount);
                }
            }
        };
    }

    public static CombatImmediateEffect drawQi(String id, int count) {
        Objects.requireNonNull(id, "id must not be null");
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                for (int targetId : context.targetEntityIds()) {
                    context.drawQi(targetId, count);
                }
            }
        };
    }

    public static CombatImmediateEffect applyLingering(String id, String lingeringEffectId, int stacks) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(lingeringEffectId, "lingeringEffectId must not be null");
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                for (int targetId : context.targetEntityIds()) {
                    context.applyLingeringEffect(targetId, lingeringEffectId, stacks);
                }
            }
        };
    }

    /**
     * Potency-scaling negative status: deals 1 HP damage per stack at turn start, bypassing Block.
     */
    public static CombatStatusEffect poisonStatus() {
        return new CombatStatusEffect() {
            @Override
            public String id() {
                return "poison";
            }

            @Override
            public StatusPolarity polarity() {
                return StatusPolarity.NEGATIVE;
            }

            @Override
            public void onTurnStart(CombatStatusContext context) {
                context.dealStatusDamage(context.ownerEntityId(), context.stacks());
            }
        };
    }

    /**
     * Duration-scaling negative status: +40% incoming Attack damage regardless of stack count,
     * decaying by 1 stack at turn end.
     */
    public static CombatStatusEffect vulnerableStatus() {
        return new CombatStatusEffect() {
            @Override
            public String id() {
                return "vulnerable";
            }

            @Override
            public StatusPolarity polarity() {
                return StatusPolarity.NEGATIVE;
            }

            @Override
            public void onBeforeIncomingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {
                if (stacks > 0) {
                    zones.multiplyFinal(1.4);
                }
            }

            @Override
            public int turnEndStackDecay(int currentStacks) {
                return 1;
            }
        };
    }
}

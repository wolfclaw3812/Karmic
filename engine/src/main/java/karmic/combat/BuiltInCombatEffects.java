package karmic.combat;

import karmic.combat.CombatEffects.CombatImmediateEffect;
import karmic.combat.CombatEffects.CombatLingeringEffect;
import karmic.combat.CombatEffects.CombatStatusContext;
import karmic.combat.CombatEffects.CombatStatusEffect;
import karmic.combat.CombatEvents.AbilityResolvedPayload;
import karmic.combat.CombatEvents.MutableModifierZones;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.StatusPolarity;

import java.util.List;
import java.util.Objects;

/**
 * Built-in factory methods for standard immediate combat effects and core statuses
 * (Attack, Defend, EffectDamage, DirectHpChange, ApplyStatus, RemoveStatus, GainQi, DrawQi,
 * ApplyLingering, next-attack damage, Poison, Vulnerable).
 */
public final class BuiltInCombatEffects {
    private BuiltInCombatEffects() {}

    /**
     * Default startup registry definitions for reusable parameterized combat primitives and core statuses.
     */
    public static EffectRegistries.Definitions defaultDefinitions() {
        return new EffectRegistries.Definitions(
            List.of(
                attackPrimitive(),
                defendPrimitive(),
                effectDamagePrimitive(),
                directHpChangePrimitive(),
                applyStatusPrimitive(),
                removeStatusPrimitive(),
                gainQiPrimitive(),
                drawQiPrimitive(),
                applyLingeringPrimitive()
            ),
            List.of(nextAttackDamage()),
            List.of(poisonStatus(), vulnerableStatus()),
            List.of(),
            List.of()
        );
    }

    public static CombatLingeringEffect nextAttackDamage() {
        return new CombatLingeringEffect() {
            @Override
            public String id() {
                return "next_attack_damage";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_ABILITY_RESOLVED;
            }

            @Override
            public boolean testCondition(CombatEffects.CombatTriggerView view, Object payload) {
                return payload instanceof AbilityResolvedPayload resolved
                    && resolved.actorEntityId() == view.ownerEntityId()
                    && resolved.performedAttack();
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {}

            @Override
            public Integer initialCharges() {
                return 1;
            }

            @Override
            public void onBeforeOutgoingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {
                zones.addFinal(stacks);
            }
        };
    }

    /** Parameterized primitive: {@code { "id": "attack", "amount": <number> }}. */
    public static CombatImmediateEffect attackPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "attack";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                double amount = context.paramDouble("amount");
                for (int targetId : context.targetEntityIds()) {
                    context.dealAttackDamage(context.sourceEntityId(), targetId, amount);
                }
            }
        };
    }

    /** Parameterized primitive: {@code { "id": "defend", "amount": <number> }}. */
    public static CombatImmediateEffect defendPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "defend";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                double amount = context.paramDouble("amount");
                if (context.targetEntityIds().isEmpty()) {
                    context.grantDefendBlock(context.sourceEntityId(), context.sourceEntityId(), amount);
                    return;
                }
                for (int targetId : context.targetEntityIds()) {
                    context.grantDefendBlock(context.sourceEntityId(), targetId, amount);
                }
            }
        };
    }

    /** Parameterized primitive: {@code { "id": "effect_damage", "amount": <number> }}. */
    public static CombatImmediateEffect effectDamagePrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "effect_damage";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                double amount = context.paramDouble("amount");
                for (int targetId : context.targetEntityIds()) {
                    context.dealEffectDamage(context.sourceEntityId(), targetId, amount);
                }
            }
        };
    }

    /** Parameterized primitive: {@code { "id": "direct_hp", "amount": <int> }}. */
    public static CombatImmediateEffect directHpChangePrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "direct_hp";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                int amount = context.paramInt("amount");
                for (int targetId : context.targetEntityIds()) {
                    context.applyDirectHpChange(context.sourceEntityId(), targetId, amount);
                }
            }
        };
    }

    /** Parameterized primitive: {@code { "id": "apply_status", "statusId": <string>, "stacks": <int> }}. */
    public static CombatImmediateEffect applyStatusPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "apply_status";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                String statusId = context.paramString("statusId");
                int stacks = context.paramInt("stacks");
                for (int targetId : context.targetEntityIds()) {
                    context.applyStatus(context.sourceEntityId(), targetId, statusId, stacks);
                }
            }
        };
    }

    /** Parameterized primitive: {@code { "id": "remove_status", "statusId": <string>, "stacks": <optional int> }}. */
    public static CombatImmediateEffect removeStatusPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "remove_status";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                String statusId = context.paramString("statusId");
                Integer stacks = context.optionalParamInt("stacks");
                for (int targetId : context.targetEntityIds()) {
                    context.removeStatus(targetId, statusId, stacks);
                }
            }
        };
    }

    /** Parameterized primitive: {@code { "id": "gain_qi", "element": <element>, "amount": <int> }}. */
    public static CombatImmediateEffect gainQiPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "gain_qi";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                Element element = context.paramElement("element");
                int amount = context.paramInt("amount");
                for (int targetId : context.targetEntityIds()) {
                    context.gainQi(targetId, element, amount);
                }
            }
        };
    }

    /** Parameterized primitive: {@code { "id": "draw_qi", "amount": <int> }}. */
    public static CombatImmediateEffect drawQiPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "draw_qi";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                int amount = context.paramInt("amount");
                for (int targetId : context.targetEntityIds()) {
                    context.drawQi(targetId, amount);
                }
            }
        };
    }

    /** Parameterized primitive: {@code { "id": "apply_lingering", "lingeringId": <string>, "stacks": <optional int> }}. */
    public static CombatImmediateEffect applyLingeringPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "apply_lingering";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                String lingeringId = context.paramString("lingeringId");
                Integer stacks = context.optionalParamInt("stacks");
                int count = stacks == null ? 1 : stacks;
                for (int targetId : context.targetEntityIds()) {
                    context.applyLingeringEffect(targetId, lingeringId, count);
                }
            }
        };
    }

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

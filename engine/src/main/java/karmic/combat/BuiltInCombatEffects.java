package karmic.combat;

import karmic.combat.CombatEffects.CombatImmediateEffect;
import karmic.combat.CombatEffects.CombatLingeringEffect;
import karmic.combat.CombatEffects.CombatStatusContext;
import karmic.combat.CombatEffects.CombatStatusEffect;
import karmic.combat.CombatEvents.AbilityResolvedPayload;
import karmic.combat.CombatEvents.HealPayload;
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
                applyLingeringPrimitive(),
                transferRandomDebuffPrimitive()
            ),
            List.of(nextAttackDamage(), nextHealDamage(), ferocity(), sharpness()),
            List.of(poisonStatus(), vulnerableStatus(), weakStatus(), strengthStatus()),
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
                    && resolved.attackEffectStacks().getOrDefault(view.instanceId(), 0) > 0;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                AbilityResolvedPayload resolved = (AbilityResolvedPayload) payload;
                context.consumeStacks(resolved.attackEffectStacks().get(context.instanceId()));
            }

            @Override
            public void onBeforeOutgoingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {
                zones.addBase(stacks);
            }
        };
    }

    /**
     * Lingering effect: increases outgoing Attack damage in the bonusMult zone additively per stack
     * ({@code 1 + (ferocity_attack_multiplier - 1) * stacks}) and consumes 1 stack after an Attack ability resolves.
     */
    public static CombatLingeringEffect ferocity() {
        return new CombatLingeringEffect() {
            @Override
            public String id() {
                return "ferocity";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_ABILITY_RESOLVED;
            }

            @Override
            public boolean testCondition(CombatEffects.CombatTriggerView view, Object payload) {
                return payload instanceof AbilityResolvedPayload resolved
                    && resolved.actorEntityId() == view.ownerEntityId()
                    && resolved.attackEffectStacks().getOrDefault(view.instanceId(), 0) > 0;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                context.consumeStacks(1);
            }

            @Override
            public void onBeforeOutgoingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {
                if (stacks > 0) {
                    double bonusPerStack = CombatConfig.DEFAULT_FEROCITY_ATTACK_MULTIPLIER - 1.0;
                    zones.multiplyBonus(1.0 + bonusPerStack * stacks);
                }
            }

            @Override
            public void onBeforeOutgoingAttack(
                CombatParticipant owner,
                int stacks,
                MutableModifierZones zones,
                CombatConfig config
            ) {
                if (stacks > 0) {
                    double bonusPerStack = config.ferocityAttackMultiplier() - 1.0;
                    zones.multiplyBonus(1.0 + bonusPerStack * stacks);
                }
            }
        };
    }

    /**
     * Lingering effect: adds +1 bonusAdd per stack to the next singular outgoing Attack and expires immediately
     * after that single attack (only the first hit of a multi-hit card benefits).
     */
    public static CombatLingeringEffect sharpness() {
        return new CombatLingeringEffect() {
            @Override
            public String id() {
                return "sharpness";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_BEFORE_ATTACK_CALC;
            }

            @Override
            public boolean testCondition(CombatEffects.CombatTriggerView view, Object payload) {
                return false;
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                // Applied via onBeforeOutgoingAttack and consumed via stacksConsumedAfterOutgoingAttack.
            }

            @Override
            public void onBeforeOutgoingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {
                if (stacks > 0) {
                    zones.addBonus(stacks);
                }
            }

            @Override
            public int stacksConsumedAfterOutgoingAttack(int currentStacks) {
                return currentStacks;
            }
        };
    }

    public static CombatLingeringEffect nextHealDamage() {
        return new CombatLingeringEffect() {
            @Override
            public String id() {
                return "next_heal_damage";
            }

            @Override
            public String triggerEvent() {
                return CombatEvents.ON_HEALED;
            }

            @Override
            public boolean testCondition(CombatEffects.CombatTriggerView view, Object payload) {
                if (!(payload instanceof HealPayload heal)
                    || heal.targetEntityId() != view.ownerEntityId()
                    || heal.attemptedAmount() <= 0
                    || view.stacks() <= 0) {
                    return false;
                }
                return view.aliveParticipants().stream()
                    .anyMatch(p -> p.side() != view.owner().side());
            }

            @Override
            public void onTrigger(CombatEffects.CombatTriggerContext context, Object payload) {
                HealPayload heal = (HealPayload) payload;
                List<CombatParticipant> enemies = context.aliveParticipants().stream()
                    .filter(p -> p.side() != context.owner().side())
                    .toList();
                if (enemies.isEmpty()) {
                    return;
                }
                CombatParticipant target = enemies.get(context.random().nextInt(enemies.size()));
                context.consumeStacks(1);
                context.dealEffectDamage(context.ownerEntityId(), target.entityId(), heal.attemptedAmount());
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

    /**
     * Parameterized primitive: {@code { "id": "transfer_random_debuff", "stacks": <optional int> }}.
     * Repeats {@code stacks} times (default 1): chooses a random active NEGATIVE status on the target,
     * removes 1 stack, and applies 1 stack to an opposing-side combatant (preferring the card's chosen
     * opposing target when the effect targets SELF, otherwise a random living opponent).
     */
    public static CombatImmediateEffect transferRandomDebuffPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "transfer_random_debuff";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                Integer stacksParam = context.optionalParamInt("stacks");
                int count = stacksParam == null ? 1 : stacksParam;
                if (count <= 0) {
                    return;
                }
                for (int sourceTargetId : context.targetEntityIds()) {
                    for (int i = 0; i < count; i++) {
                        CombatParticipant sourceTarget = context.participant(sourceTargetId);
                        if (sourceTarget == null || !sourceTarget.isAlive()) {
                            break;
                        }
                        List<String> debuffIds = sourceTarget.statusesByPolarity(StatusPolarity.NEGATIVE).stream()
                            .filter(status -> status.stacks() > 0)
                            .map(CombatParticipant.ActiveStatus::statusId)
                            .toList();
                        if (debuffIds.isEmpty()) {
                            break;
                        }
                        CombatParticipant recipient = resolveTransferRecipient(context, sourceTarget);
                        if (recipient == null) {
                            break;
                        }
                        String chosenStatusId = debuffIds.get(context.random().nextInt(debuffIds.size()));
                        context.removeStatus(sourceTargetId, chosenStatusId, 1);
                        context.applyStatus(context.sourceEntityId(), recipient.entityId(), chosenStatusId, 1);
                    }
                }
            }

            private CombatParticipant resolveTransferRecipient(
                CombatEffects.CombatEffectContext context,
                CombatParticipant sourceTarget
            ) {
                if (sourceTarget.entityId() == context.sourceEntityId()) {
                    List<CombatParticipant> preferred = context.cardTargetEntityIds().stream()
                        .map(context::participant)
                        .filter(p -> p != null && p.isAlive() && p.side() != sourceTarget.side())
                        .toList();
                    if (!preferred.isEmpty()) {
                        return preferred.size() == 1
                            ? preferred.getFirst()
                            : preferred.get(context.random().nextInt(preferred.size()));
                    }
                }
                List<CombatParticipant> opponents = context.aliveParticipants().stream()
                    .filter(p -> p.side() != sourceTarget.side())
                    .toList();
                if (opponents.isEmpty()) {
                    return null;
                }
                return opponents.get(context.random().nextInt(opponents.size()));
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
     * Duration-scaling negative status: incoming Attack damage multiplied by
     * {@code vulnerable_attack_multiplier} in variables.json while stacks > 0, decaying by 1 stack at turn end.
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
                    zones.multiplyFinal(CombatConfig.DEFAULT_VULNERABLE_ATTACK_MULTIPLIER);
                }
            }

            @Override
            public void onBeforeIncomingAttack(
                CombatParticipant owner,
                int stacks,
                MutableModifierZones zones,
                CombatConfig config
            ) {
                if (stacks > 0) {
                    zones.multiplyFinal(config.vulnerableAttackMultiplier());
                }
            }

            @Override
            public int turnEndStackDecay(int currentStacks) {
                return 1;
            }
        };
    }

    /**
     * Duration-scaling negative status: outgoing Attack damage multiplied by
     * {@code weak_attack_multiplier} in variables.json while stacks > 0, decaying by 1 stack at turn end.
     */
    public static CombatStatusEffect weakStatus() {
        return new CombatStatusEffect() {
            @Override
            public String id() {
                return "weak";
            }

            @Override
            public StatusPolarity polarity() {
                return StatusPolarity.NEGATIVE;
            }

            @Override
            public void onBeforeOutgoingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {
                if (stacks > 0) {
                    zones.multiplyFinal(CombatConfig.DEFAULT_WEAK_ATTACK_MULTIPLIER);
                }
            }

            @Override
            public void onBeforeOutgoingAttack(
                CombatParticipant owner,
                int stacks,
                MutableModifierZones zones,
                CombatConfig config
            ) {
                if (stacks > 0) {
                    zones.multiplyFinal(config.weakAttackMultiplier());
                }
            }

            @Override
            public int turnEndStackDecay(int currentStacks) {
                return 1;
            }
        };
    }

    /**
     * Potency-scaling positive status: adds +1 baseAdd outgoing Attack damage per stack for the rest of combat.
     */
    public static CombatStatusEffect strengthStatus() {
        return new CombatStatusEffect() {
            @Override
            public String id() {
                return "strength";
            }

            @Override
            public StatusPolarity polarity() {
                return StatusPolarity.POSITIVE;
            }

            @Override
            public void onBeforeOutgoingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {
                if (stacks > 0) {
                    zones.addBase(stacks);
                }
            }
        };
    }
}

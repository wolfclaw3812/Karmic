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
import karmic.engine.EngineContracts.UpgradeAndModifierDefinition;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.StatusPolarity;
import karmic.meta.BuiltInRunStartEffects;
import karmic.meta.PreRunUpgradeEffects;

import java.util.List;
import java.util.Objects;
import java.util.ArrayList;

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
                modifyMaxHpPrimitive(),
                permanentMaxHpPrimitive(),
                applyStatusPrimitive(),
                removeStatusPrimitive(),
                removeBlockPrimitive(),
                gainQiPrimitive(),
                loseQiPrimitive(),
                drawQiPrimitive(),
                applyLingeringPrimitive(),
                removeLingeringPrimitive(),
                transferRandomDebuffPrimitive(),
                triggerTurnEffectsPrimitive(),
                scaledEffectPrimitive()
            ),
            List.of(
                nextAttackDamage(),
                nextHealDamage(),
                ferocity(),
                sharpness(),
                pierce(),
                guardbreak(),
                attackToDrain()
            ),
            List.of(poisonStatus(), vulnerableStatus(), weakStatus(), strengthStatus()),
            BuiltInRunStartEffects.all(),
            combineUpgradeAndModifierDefinitions(
                PreRunUpgradeEffects.all(),
                BuiltInCombatDifficultyEffects.all()
            )
        );
    }

    private static List<UpgradeAndModifierDefinition> combineUpgradeAndModifierDefinitions(
        List<UpgradeAndModifierDefinition> first,
        List<UpgradeAndModifierDefinition> second
    ) {
        ArrayList<UpgradeAndModifierDefinition> definitions = new ArrayList<>(first);
        definitions.addAll(second);
        return List.copyOf(definitions);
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

    /**
     * Lingering effect: the next outgoing Attack ignores target Block, then consumes 1 stack.
     */
    public static CombatLingeringEffect pierce() {
        return new CombatLingeringEffect() {
            @Override
            public String id() {
                return "pierce";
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
                // Applied via ignoresBlockOnOutgoingAttack and consumed via stacksConsumedAfterOutgoingAttack.
            }

            @Override
            public boolean ignoresBlockOnOutgoingAttack(CombatParticipant owner, int stacks) {
                return stacks > 0;
            }

            @Override
            public int stacksConsumedAfterOutgoingAttack(int currentStacks) {
                return currentStacks > 0 ? 1 : 0;
            }
        };
    }

    /**
     * Lingering effect: the next outgoing Attack deals doubled damage against target Block, then consumes 1 stack.
     */
    public static CombatLingeringEffect guardbreak() {
        return new CombatLingeringEffect() {
            @Override
            public String id() {
                return "guardbreak";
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
                // Applied via outgoingAttackBlockDamageMultiplier and consumed via stacksConsumedAfterOutgoingAttack.
            }

            @Override
            public double outgoingAttackBlockDamageMultiplier(CombatParticipant owner, int stacks) {
                return stacks > 0 ? 2.0 : 1.0;
            }

            @Override
            public int stacksConsumedAfterOutgoingAttack(int currentStacks) {
                return currentStacks > 0 ? 1 : 0;
            }
        };
    }

    /**
     * Lingering effect: converts the next outgoing Attack's calculated 3-zone damage into Direct HP drain
     * (bypassing Block and firing ON_HP_DRAINED), then consumes 1 stack.
     */
    public static CombatLingeringEffect attackToDrain() {
        return new CombatLingeringEffect() {
            @Override
            public String id() {
                return "attack_to_drain";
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
                // Applied via convertsOutgoingAttackToDirectHp and consumed via stacksConsumedAfterOutgoingAttack.
            }

            @Override
            public boolean convertsOutgoingAttackToDirectHp(CombatParticipant owner, int stacks) {
                return stacks > 0;
            }

            @Override
            public int stacksConsumedAfterOutgoingAttack(int currentStacks) {
                return currentStacks > 0 ? 1 : 0;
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

    /** Parameterized primitive: {@code { "id": "lose_qi", "amount": <int>, "element": <optional element or "random"> }}. */
    public static CombatImmediateEffect loseQiPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "lose_qi";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                Element element = parseOptionalLoseElement(context.optionalParamString("element"));
                int amount = context.paramInt("amount");
                for (int targetId : context.targetEntityIds()) {
                    context.loseQi(targetId, element, amount);
                }
            }
        };
    }

    private static Element parseOptionalLoseElement(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || "RANDOM".equalsIgnoreCase(trimmed)) {
            return null;
        }
        return Element.valueOf(trimmed.toUpperCase(java.util.Locale.ROOT));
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

    /**
     * Parameterized primitive: {@code { "id": "modify_max_hp", "amount": <int> }}.
     */
    public static CombatImmediateEffect modifyMaxHpPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "modify_max_hp";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                int amount = context.paramInt("amount");
                for (int targetId : context.targetEntityIds()) {
                    context.modifyMaxHp(context.sourceEntityId(), targetId, amount);
                }
            }
        };
    }

    /**
     * Parameterized primitive: {@code { "id": "permanent_max_hp", "amount": <int> }}.
     * Flat (non-potency-scaled) max HP and current HP gain that persists for the rest of the run
     * when applied to the player.
     */
    public static CombatImmediateEffect permanentMaxHpPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "permanent_max_hp";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                int amount = context.paramInt("amount");
                for (int targetId : context.targetEntityIds()) {
                    context.gainPermanentMaxHp(context.sourceEntityId(), targetId, amount);
                }
            }
        };
    }

    /**
     * Parameterized primitive: {@code { "id": "remove_block", "amount": <optional int> }}.
     * Removes {@code amount} Block from each target, or all Block when {@code amount} is omitted.
     */
    public static CombatImmediateEffect removeBlockPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "remove_block";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                Integer amount = context.optionalParamInt("amount");
                for (int targetId : context.targetEntityIds()) {
                    context.removeBlock(targetId, amount);
                }
            }
        };
    }

    /**
     * Parameterized primitive: {@code { "id": "remove_lingering", "lingeringId": <string>, "stacks": <optional int> }}.
     * Removes {@code stacks} of {@code lingeringId} from each target, or all stacks when {@code stacks} is omitted.
     */
    public static CombatImmediateEffect removeLingeringPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "remove_lingering";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                String lingeringId = context.paramString("lingeringId");
                Integer stacks = context.optionalParamInt("stacks");
                for (int targetId : context.targetEntityIds()) {
                    context.removeLingeringEffect(targetId, lingeringId, stacks);
                }
            }
        };
    }

    /**
     * Parameterized primitive: {@code { "id": "trigger_turn_effects", "phase": "TURN_START" | "TURN_END", "statusId": <optional string> }}.
     */
    public static CombatImmediateEffect triggerTurnEffectsPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "trigger_turn_effects";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                String phase = context.paramString("phase");
                String statusId = context.optionalParamString("statusId");
                for (int targetId : context.targetEntityIds()) {
                    context.triggerTurnEffects(targetId, phase, statusId);
                }
            }
        };
    }

    /**
     * Parameterized primitive:
     * {@code { "id": "scaled_effect", "effect": <effectId>, "source": <SELF|TARGET|ALL_ENEMIES|ALL_ALLIES>, "metric": <metric>, "percent": <optional number>, "multiplier": <optional number>, "base": <optional number>, "cap": <optional number>, "consumeMetric": <optional boolean>, "repeatMetric": <optional metric>, "repeatMultiplier": <optional number> }}.
     */
    public static CombatImmediateEffect scaledEffectPrimitive() {
        return new CombatImmediateEffect() {
            @Override
            public String id() {
                return "scaled_effect";
            }

            @Override
            public void execute(CombatEffects.CombatEffectContext context) {
                String effect = context.paramString("effect").trim().toLowerCase(java.util.Locale.ROOT);
                String source = context.paramString("source").trim().toUpperCase(java.util.Locale.ROOT);
                String metric = context.paramString("metric").trim().toUpperCase(java.util.Locale.ROOT);

                Double percent = context.optionalParamDouble("percent");
                Double multiplier = context.optionalParamDouble("multiplier");
                double scale = 1.0;
                if (percent != null && multiplier != null) {
                    scale = (percent / 100.0) * multiplier;
                } else if (percent != null) {
                    scale = percent / 100.0;
                } else if (multiplier != null) {
                    scale = multiplier;
                }

                Double baseParam = context.optionalParamDouble("base");
                double base = baseParam == null ? 0.0 : baseParam;
                Double cap = context.optionalParamDouble("cap");
                boolean consumeMetric = Boolean.TRUE.equals(context.optionalParamBoolean("consumeMetric"));

                int repeats = resolveRepeatCount(context);

                if ("TARGET".equals(source)) {
                    List<Integer> targetIds = context.targetEntityIds();
                    if (targetIds.size() == 1
                        && targetIds.getFirst() == context.sourceEntityId()
                        && !context.cardTargetEntityIds().equals(targetIds)
                        && !context.cardTargetEntityIds().isEmpty()) {
                        double metricSum = 0.0;
                        for (int cardTargetId : context.cardTargetEntityIds()) {
                            CombatParticipant cardTarget = context.participant(cardTargetId);
                            if (cardTarget != null && cardTarget.isAlive()) {
                                metricSum += measureParticipantMetric(context, cardTarget, metric);
                                if (consumeMetric) {
                                    consumeParticipantMetric(context, cardTarget, metric);
                                }
                            }
                        }
                        double raw = computeScaledAmount(base, metricSum, scale, cap);
                        for (int r = 0; r < repeats; r++) {
                            applyScaledEffectToTarget(context, effect, context.sourceEntityId(), raw);
                        }
                        return;
                    }
                    for (int targetId : targetIds) {
                        CombatParticipant target = context.participant(targetId);
                        if (target == null || !target.isAlive()) {
                            continue;
                        }
                        double measured = measureParticipantMetric(context, target, metric);
                        if (consumeMetric) {
                            consumeParticipantMetric(context, target, metric);
                        }
                        double raw = computeScaledAmount(base, measured, scale, cap);
                        for (int r = 0; r < repeats; r++) {
                            CombatParticipant liveTarget = context.participant(targetId);
                            if (liveTarget == null || !liveTarget.isAlive()) {
                                break;
                            }
                            applyScaledEffectToTarget(context, effect, targetId, raw);
                        }
                    }
                    return;
                }

                double metricTotal = measureSourceMetric(context, source, metric);
                if (consumeMetric) {
                    consumeSourceMetric(context, source, metric);
                }
                double raw = computeScaledAmount(base, metricTotal, scale, cap);

                if ("defend".equals(effect) && context.targetEntityIds().isEmpty()) {
                    for (int r = 0; r < repeats; r++) {
                        applyScaledEffectToTarget(context, effect, context.sourceEntityId(), raw);
                    }
                    return;
                }
                for (int r = 0; r < repeats; r++) {
                    for (int targetId : context.targetEntityIds()) {
                        CombatParticipant liveTarget = context.participant(targetId);
                        if (liveTarget == null || !liveTarget.isAlive()) {
                            continue;
                        }
                        applyScaledEffectToTarget(context, effect, targetId, raw);
                    }
                }
            }

            private int resolveRepeatCount(CombatEffects.CombatEffectContext context) {
                String repeatMetric = context.optionalParamString("repeatMetric");
                if (repeatMetric == null) {
                    return 1;
                }
                Double repeatMultParam = context.optionalParamDouble("repeatMultiplier");
                double repeatMult = repeatMultParam == null ? 1.0 : repeatMultParam;
                CombatParticipant actor = context.participant(context.sourceEntityId());
                double val = actor == null
                    ? 0.0
                    : measureParticipantMetric(context, actor, repeatMetric.trim().toUpperCase(java.util.Locale.ROOT));
                return Math.max(0, (int) Math.floor(val * repeatMult));
            }

            private double computeScaledAmount(double base, double metricValue, double scale, Double cap) {
                double raw = base + metricValue * scale;
                if (cap != null) {
                    raw = Math.min(raw, cap);
                }
                return raw;
            }

            private double measureSourceMetric(CombatEffects.CombatEffectContext context, String source, String metric) {
                if ("MAX_ENEMY_HP_LOSS".equals(metric)) {
                    if (!"SELF".equals(source) && !"ALL_ENEMIES".equals(source) && !"ALL_ALLIES".equals(source)) {
                        throw new IllegalArgumentException("Unsupported scaled_effect source: " + source);
                    }
                    return context.maxSingleEnemyHpLoss();
                }
                if ("EVENT_AMOUNT".equals(metric)) {
                    if (!"SELF".equals(source) && !"ALL_ENEMIES".equals(source) && !"ALL_ALLIES".equals(source)) {
                        throw new IllegalArgumentException("Unsupported scaled_effect source: " + source);
                    }
                    return CombatEvents.payloadAmount(context.triggerPayload());
                }
                CombatParticipant actor = context.participant(context.sourceEntityId());
                return switch (source) {
                    case "SELF" -> actor == null ? 0.0 : measureParticipantMetric(context, actor, metric);
                    case "ALL_ENEMIES" -> {
                        if (actor == null) {
                            yield 0.0;
                        }
                        double sum = 0.0;
                        for (CombatParticipant p : context.aliveParticipants()) {
                            if (p.side() != actor.side()) {
                                sum += measureParticipantMetric(context, p, metric);
                            }
                        }
                        yield sum;
                    }
                    case "ALL_ALLIES" -> {
                        if (actor == null) {
                            yield 0.0;
                        }
                        double sum = 0.0;
                        for (CombatParticipant p : context.aliveParticipants()) {
                            if (p.side() == actor.side()) {
                                sum += measureParticipantMetric(context, p, metric);
                            }
                        }
                        yield sum;
                    }
                    default -> throw new IllegalArgumentException("Unsupported scaled_effect source: " + source);
                };
            }

            private void consumeSourceMetric(CombatEffects.CombatEffectContext context, String source, String metric) {
                CombatParticipant actor = context.participant(context.sourceEntityId());
                if (actor == null) {
                    return;
                }
                switch (source) {
                    case "SELF" -> consumeParticipantMetric(context, actor, metric);
                    case "ALL_ENEMIES" -> {
                        for (CombatParticipant p : context.aliveParticipants()) {
                            if (p.side() != actor.side()) {
                                consumeParticipantMetric(context, p, metric);
                            }
                        }
                    }
                    case "ALL_ALLIES" -> {
                        for (CombatParticipant p : context.aliveParticipants()) {
                            if (p.side() == actor.side()) {
                                consumeParticipantMetric(context, p, metric);
                            }
                        }
                    }
                    default -> {}
                }
            }

            private void consumeParticipantMetric(
                CombatEffects.CombatEffectContext context,
                CombatParticipant participant,
                String metric
            ) {
                switch (metric) {
                    case "BLOCK" -> context.removeBlock(participant.entityId(), null);
                    case "STATUS_STACKS" -> {
                        String statusId = context.optionalParamString("metricStatusId");
                        if (statusId == null) {
                            statusId = context.paramString("statusId");
                        }
                        context.removeStatus(participant.entityId(), statusId, null);
                    }
                    case "LINGERING_STACKS" -> {
                        String lingeringId = context.optionalParamString("metricLingeringId");
                        if (lingeringId == null) {
                            lingeringId = context.paramString("lingeringId");
                        }
                        context.removeLingeringEffect(participant.entityId(), lingeringId, null);
                    }
                    case "ELEMENT_QI" -> {
                        String elementStr = context.optionalParamString("metricElement");
                        Element element = elementStr != null
                            ? Element.valueOf(elementStr.trim().toUpperCase(java.util.Locale.ROOT))
                            : context.paramElement("element");
                        context.consumeQi(participant.entityId(), element, null);
                    }
                    case "TOTAL_QI" -> context.consumeQi(participant.entityId(), null, null);
                    default -> throw new IllegalArgumentException("Metric cannot be consumed: " + metric);
                }
            }

            private double measureParticipantMetric(
                CombatEffects.CombatEffectContext context,
                CombatParticipant participant,
                String metric
            ) {
                return switch (metric) {
                    case "ONE" -> 1.0;
                    case "BLOCK" -> participant.block();
                    case "CURRENT_HP" -> participant.currentHp();
                    case "MAX_HP" -> participant.maxHp();
                    case "MISSING_HP" -> Math.max(0, participant.maxHp() - participant.currentHp());
                    case "CURRENT_HP_DIFF" -> {
                        CombatParticipant actor = context.participant(context.sourceEntityId());
                        yield actor == null ? 0 : Math.abs(actor.currentHp() - participant.currentHp());
                    }
                    case "MAX_HP_DIFF" -> {
                        CombatParticipant actor = context.participant(context.sourceEntityId());
                        yield actor == null ? 0 : Math.abs(actor.maxHp() - participant.maxHp());
                    }
                    case "MAX_ENEMY_HP_LOSS" -> context.maxSingleEnemyHpLoss();
                    case "EVENT_AMOUNT" -> CombatEvents.payloadAmount(context.triggerPayload());
                    case "SUBLIMITY" -> participant.spiritStacks(SpiritCategory.SUBLIMITY);
                    case "ADAMANCE" -> participant.spiritStacks(SpiritCategory.ADAMANCE);
                    case "TRANSCENDANCE" -> participant.spiritStacks(SpiritCategory.TRANSCENDANCE);
                    case "TOTAL_QI" -> participant.qiPool().total();
                    case "ELEMENT_QI" -> {
                        String elementStr = context.optionalParamString("metricElement");
                        Element element = elementStr != null
                            ? Element.valueOf(elementStr.trim().toUpperCase(java.util.Locale.ROOT))
                            : context.paramElement("element");
                        yield participant.qiPool().amount(element);
                    }
                    case "STATUS_STACKS" -> {
                        String statusId = context.optionalParamString("metricStatusId");
                        if (statusId == null) {
                            statusId = context.paramString("statusId");
                        }
                        CombatParticipant.ActiveStatus status = participant.status(statusId);
                        yield status == null ? 0 : status.stacks();
                    }
                    case "POSITIVE_STATUS_TYPES" -> participant.statusesByPolarity(StatusPolarity.POSITIVE).stream()
                        .filter(s -> s.stacks() > 0)
                        .count();
                    case "NEGATIVE_STATUS_TYPES" -> participant.statusesByPolarity(StatusPolarity.NEGATIVE).stream()
                        .filter(s -> s.stacks() > 0)
                        .count();
                    case "POSITIVE_STATUS_STACKS" -> participant.statusesByPolarity(StatusPolarity.POSITIVE).stream()
                        .mapToInt(CombatParticipant.ActiveStatus::stacks)
                        .filter(s -> s > 0)
                        .sum();
                    case "NEGATIVE_STATUS_STACKS" -> participant.statusesByPolarity(StatusPolarity.NEGATIVE).stream()
                        .mapToInt(CombatParticipant.ActiveStatus::stacks)
                        .filter(s -> s > 0)
                        .sum();
                    case "LINGERING_STACKS" -> {
                        String lingeringId = context.optionalParamString("metricLingeringId");
                        if (lingeringId == null) {
                            lingeringId = context.paramString("lingeringId");
                        }
                        String targetLingeringId = lingeringId;
                        yield participant.lingeringEffects().stream()
                            .filter(l -> l.effectId().equals(targetLingeringId) && l.stacks() > 0)
                            .mapToInt(CombatParticipant.ActiveLingeringEffect::stacks)
                            .sum();
                    }
                    default -> throw new IllegalArgumentException("Unsupported scaled_effect metric: " + metric);
                };
            }

            private void applyScaledEffectToTarget(
                CombatEffects.CombatEffectContext context,
                String effect,
                int targetId,
                double raw
            ) {
                switch (effect) {
                    case "attack" -> {
                        if (raw > 0) {
                            context.dealAttackDamage(context.sourceEntityId(), targetId, raw);
                        }
                    }
                    case "defend" -> {
                        if (raw > 0) {
                            context.grantDefendBlock(context.sourceEntityId(), targetId, raw);
                        }
                    }
                    case "effect_damage" -> {
                        if (raw > 0) {
                            context.dealEffectDamage(context.sourceEntityId(), targetId, raw);
                        }
                    }
                    case "direct_hp" -> {
                        int amount = (int) Math.round(raw);
                        if (amount != 0) {
                            context.applyDirectHpChange(context.sourceEntityId(), targetId, amount);
                        }
                    }
                    case "modify_max_hp" -> {
                        int amount = (int) Math.round(raw);
                        if (amount != 0) {
                            context.modifyMaxHp(context.sourceEntityId(), targetId, amount);
                        }
                    }
                    case "permanent_max_hp" -> {
                        int amount = (int) Math.round(raw);
                        if (amount > 0) {
                            context.gainPermanentMaxHp(context.sourceEntityId(), targetId, amount);
                        }
                    }
                    case "apply_status" -> {
                        int stacks = (int) Math.round(raw);
                        if (stacks > 0) {
                            context.applyStatus(context.sourceEntityId(), targetId, context.paramString("statusId"), stacks);
                        }
                    }
                    case "remove_status" -> {
                        int stacks = (int) Math.round(raw);
                        if (stacks > 0) {
                            context.removeStatus(targetId, context.paramString("statusId"), stacks);
                        }
                    }
                    case "remove_block" -> {
                        int amount = (int) Math.round(raw);
                        if (amount > 0) {
                            context.removeBlock(targetId, amount);
                        }
                    }
                    case "remove_lingering" -> {
                        int stacks = (int) Math.round(raw);
                        if (stacks > 0) {
                            context.removeLingeringEffect(targetId, context.paramString("lingeringId"), stacks);
                        }
                    }
                    case "gain_qi" -> {
                        int amount = (int) Math.round(raw);
                        if (amount > 0) {
                            context.gainQi(targetId, context.paramElement("element"), amount);
                        }
                    }
                    case "lose_qi" -> {
                        int amount = (int) Math.round(raw);
                        if (amount > 0) {
                            context.loseQi(targetId, parseOptionalLoseElement(context.optionalParamString("element")), amount);
                        }
                    }
                    case "draw_qi" -> {
                        int amount = (int) Math.round(raw);
                        if (amount > 0) {
                            context.drawQi(targetId, amount);
                        }
                    }
                    case "apply_lingering" -> {
                        int stacks = (int) Math.round(raw);
                        if (stacks > 0) {
                            context.applyLingeringEffect(targetId, context.paramString("lingeringId"), stacks);
                        }
                    }
                    default -> throw new IllegalArgumentException("Unsupported scaled_effect target effect: " + effect);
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

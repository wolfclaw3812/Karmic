package karmic.combat;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.StatusPolarity;
import karmic.engine.ModifierZones;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Lifecycle event identifiers, typed payloads, and mutable 3-zone modifier accumulators for combat.
 */
public final class CombatEvents {
    private CombatEvents() {}

    public static final String ON_COMBAT_START = "ON_COMBAT_START";
    public static final String ON_TURN_START = "ON_TURN_START";
    public static final String ON_TURN_END = "ON_TURN_END";
    public static final String ON_ABILITY_ACTIVATED = "ON_ABILITY_ACTIVATED";
    public static final String ON_ABILITY_RESOLVED = "ON_ABILITY_RESOLVED";
    public static final String ON_BEFORE_ATTACK_CALC = "ON_BEFORE_ATTACK_CALC";
    public static final String ON_BEFORE_DEFEND_CALC = "ON_BEFORE_DEFEND_CALC";
    public static final String ON_DAMAGE_DEALT = "ON_DAMAGE_DEALT";
    public static final String ON_DAMAGE_TAKEN = "ON_DAMAGE_TAKEN";
    public static final String ON_DAMAGE_TAKEN_BLOCK = "ON_DAMAGE_TAKEN_BLOCK";
    public static final String ON_HEALED = "ON_HEALED";
    public static final String ON_HP_DRAINED = "ON_HP_DRAINED";
    public static final String ON_BLOCK_GAINED = "ON_BLOCK_GAINED";
    public static final String ON_BLOCK_LOST = "ON_BLOCK_LOST";
    public static final String ON_STATUS_APPLIED = "ON_STATUS_APPLIED";
    public static final String ON_QI_GAINED = "ON_QI_GAINED";
    public static final String ON_QI_DRAWN = "ON_QI_DRAWN";
    public static final String ON_PARTICIPANT_DEFEATED = "ON_PARTICIPANT_DEFEATED";
    public static final String ON_ANY_PARTICIPANT_DEFEATED = "ON_ANY_PARTICIPANT_DEFEATED";

    public static final List<String> ALL_LIFECYCLE_EVENTS = List.of(
        ON_COMBAT_START,
        ON_TURN_START,
        ON_TURN_END,
        ON_ABILITY_ACTIVATED,
        ON_ABILITY_RESOLVED,
        ON_BEFORE_ATTACK_CALC,
        ON_BEFORE_DEFEND_CALC,
        ON_DAMAGE_DEALT,
        ON_DAMAGE_TAKEN,
        ON_DAMAGE_TAKEN_BLOCK,
        ON_HEALED,
        ON_HP_DRAINED,
        ON_BLOCK_GAINED,
        ON_BLOCK_LOST,
        ON_STATUS_APPLIED,
        ON_QI_GAINED,
        ON_QI_DRAWN,
        ON_PARTICIPANT_DEFEATED,
        ON_ANY_PARTICIPANT_DEFEATED
    );

    public static final java.util.Set<String> ALL_LIFECYCLE_EVENT_SET = java.util.Set.copyOf(ALL_LIFECYCLE_EVENTS);

    public enum DamageKind {
        ATTACK,
        EFFECT,
        STATUS,
        DIRECT_HP
    }

    public static final class MutableModifierZones {
        private double baseAdd = 0.0;
        private double baseMult = 1.0;
        private double bonusAdd = 0.0;
        private double bonusMult = 1.0;
        private double finalMult = 1.0;
        private double finalAdd = 0.0;

        public void addBase(double delta) {
            baseAdd += delta;
        }

        public void multiplyBase(double factor) {
            baseMult *= factor;
        }

        public void addBonus(double delta) {
            bonusAdd += delta;
        }

        public void multiplyBonus(double factor) {
            bonusMult *= factor;
        }

        public void multiplyFinal(double factor) {
            finalMult *= factor;
        }

        public void addFinal(double delta) {
            finalAdd += delta;
        }

        public ModifierZones toModifierZones() {
            return new ModifierZones(baseAdd, baseMult, bonusAdd, bonusMult, finalMult, finalAdd);
        }
    }

    public record CombatStartPayload(int participantCount) {}

    public record TurnPayload(int actorEntityId) {}

    public record AbilityActivatedPayload(
        int actorEntityId,
        Ability ability,
        List<Integer> targetEntityIds
    ) {
        public AbilityActivatedPayload {
            Objects.requireNonNull(ability, "ability must not be null");
            targetEntityIds = List.copyOf(targetEntityIds);
        }
    }

    public record AbilityResolvedPayload(
        int actorEntityId, Ability ability, boolean performedAttack, Map<String, Integer> attackEffectStacks
    ) {
        public AbilityResolvedPayload {
            Objects.requireNonNull(ability, "ability must not be null");
            attackEffectStacks = Map.copyOf(attackEffectStacks);
        }

        public AbilityResolvedPayload(int actorEntityId, Ability ability, boolean performedAttack) {
            this(actorEntityId, ability, performedAttack, Map.of());
        }
    }

    public record ModifierCalcPayload(
        int sourceEntityId,
        int targetEntityId,
        double baseValue,
        MutableModifierZones zones
    ) {
        public ModifierCalcPayload {
            Objects.requireNonNull(zones, "zones must not be null");
        }
    }

    public record DamagePayload(
        int sourceEntityId,
        int targetEntityId,
        DamageKind kind,
        int amount
    ) {
        public DamagePayload {
            Objects.requireNonNull(kind, "kind must not be null");
        }
    }

    public record HealPayload(
        int sourceEntityId,
        int targetEntityId,
        int attemptedAmount,
        int actualHealed
    ) {}

    public record HpDrainedPayload(
        int sourceEntityId,
        int targetEntityId,
        int amount
    ) {}

    public record BlockGainedPayload(int targetEntityId, int amount) {}

    public record BlockLostPayload(int targetEntityId, int amount) {}

    public record StatusAppliedPayload(
        int sourceEntityId,
        int targetEntityId,
        String statusId,
        StatusPolarity polarity,
        int addedStacks,
        int totalStacks
    ) {
        public StatusAppliedPayload {
            Objects.requireNonNull(statusId, "statusId must not be null");
            Objects.requireNonNull(polarity, "polarity must not be null");
        }
    }

    public record QiGainedPayload(
        int participantEntityId,
        Element element,
        int attemptedAmount,
        int actualAdded,
        int newTotal
    ) {
        public QiGainedPayload {
            Objects.requireNonNull(element, "element must not be null");
        }
    }

    public record QiDrawnPayload(
        int participantEntityId,
        List<Element> drawSequence,
        Map<Element, Integer> drawnCounts
    ) {
        public QiDrawnPayload {
            drawSequence = List.copyOf(drawSequence);
            drawnCounts = Map.copyOf(drawnCounts);
        }
    }

    public record ParticipantDefeatedPayload(int defeatedEntityId, int killerEntityId) {}

    public static int payloadAmount(Object payload) {
        if (payload instanceof DamagePayload d) {
            return d.amount();
        }
        if (payload instanceof HealPayload h) {
            return h.attemptedAmount();
        }
        if (payload instanceof HpDrainedPayload hp) {
            return hp.amount();
        }
        if (payload instanceof BlockGainedPayload b) {
            return b.amount();
        }
        if (payload instanceof BlockLostPayload b) {
            return b.amount();
        }
        if (payload instanceof StatusAppliedPayload s) {
            return s.addedStacks();
        }
        if (payload instanceof QiGainedPayload q) {
            return q.actualAdded();
        }
        if (payload instanceof QiDrawnPayload q) {
            return q.drawSequence().size();
        }
        return 0;
    }
}

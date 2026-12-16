package karmic.combat;

import karmic.combat.CombatEvents.DamageKind;
import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.StatusPolarity;

import java.util.List;
import java.util.Map;

/**
 * Ordered immutable presentation events emitted by CombatSession so the libGDX frontend
 * can animate combat step-by-step while keeping core combat headless and deterministic.
 */
public sealed interface CombatPresentationEvent {

    record CombatStarted(int encounterId, String encounterName, List<Integer> participantEntityIds)
        implements CombatPresentationEvent {
        public CombatStarted {
            participantEntityIds = List.copyOf(participantEntityIds);
        }
    }

    record TimeGaugeAdvanced(long ticksAdvanced, double threshold, Map<Integer, Double> accumulatedSpeeds)
        implements CombatPresentationEvent {
        public TimeGaugeAdvanced {
            accumulatedSpeeds = Map.copyOf(accumulatedSpeeds);
        }
    }

    record TurnStarted(int turnNumber, int actorEntityId) implements CombatPresentationEvent {}

    record StatusTriggered(int targetEntityId, String statusId, StatusPolarity polarity, int stacks)
        implements CombatPresentationEvent {}

    record StatusApplied(
        int sourceEntityId,
        int targetEntityId,
        String statusId,
        StatusPolarity polarity,
        int addedStacks,
        int totalStacks
    ) implements CombatPresentationEvent {}

    record StatusDecayed(int targetEntityId, String statusId, int removedStacks, int remainingStacks)
        implements CombatPresentationEvent {}

    record BlockHalved(int targetEntityId, int beforeBlock, int afterBlock)
        implements CombatPresentationEvent {}

    record BlockGained(int targetEntityId, int amount, int newBlock)
        implements CombatPresentationEvent {}

    record QiGained(
        int participantEntityId,
        Element element,
        int attemptedAmount,
        int actualAdded,
        int newTotal
    ) implements CombatPresentationEvent {}

    record QiDrawn(
        int participantEntityId,
        List<Element> drawSequence,
        Map<Element, Integer> drawnCounts
    ) implements CombatPresentationEvent {
        public QiDrawn {
            drawSequence = List.copyOf(drawSequence);
            drawnCounts = Map.copyOf(drawnCounts);
        }
    }

    record QiDiscarded(int participantEntityId, Map<Element, Integer> discardedByElement)
        implements CombatPresentationEvent {
        public QiDiscarded {
            discardedByElement = Map.copyOf(discardedByElement);
        }
    }

    record AbilityActivated(
        int actorEntityId,
        String abilityId,
        String abilityName,
        List<Integer> targetEntityIds,
        Map<Element, Integer> qiSpent
    ) implements CombatPresentationEvent {
        public AbilityActivated {
            targetEntityIds = List.copyOf(targetEntityIds);
            qiSpent = Map.copyOf(qiSpent);
        }
    }

    record DamageApplied(
        int sourceEntityId,
        int targetEntityId,
        DamageKind kind,
        int incomingDamage,
        int blockedDamage,
        int hpDamage,
        int remainingHp,
        int remainingBlock
    ) implements CombatPresentationEvent {}

    record Healed(int targetEntityId, int amount, int newHp) implements CombatPresentationEvent {}

    record LingeringEffectApplied(
        int ownerEntityId,
        String instanceId,
        String effectId,
        int stacks
    ) implements CombatPresentationEvent {}

    record LingeringEffectTriggered(
        int ownerEntityId,
        String instanceId,
        String effectId,
        String triggerEvent,
        int depth
    ) implements CombatPresentationEvent {}

    record LingeringEffectStacksChanged(
        int ownerEntityId,
        String instanceId,
        String effectId,
        int stacks
    ) implements CombatPresentationEvent {}

    record LingeringEffectExpired(
        int ownerEntityId,
        String instanceId,
        String effectId
    ) implements CombatPresentationEvent {}

    record ParticipantSummoned(
        int entityId,
        int slot,
        CombatSide side,
        String name
    ) implements CombatPresentationEvent {}

    record ParticipantRevived(int entityId, int restoredHp) implements CombatPresentationEvent {}

    record ParticipantDefeated(int entityId, int killerEntityId) implements CombatPresentationEvent {}

    record TurnEnded(int turnNumber, int actorEntityId) implements CombatPresentationEvent {}

    record CombatEnded(CombatOutcome outcome, String reason) implements CombatPresentationEvent {}
}

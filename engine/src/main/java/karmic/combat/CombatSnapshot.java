package karmic.combat;

import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.DialogueLine;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.StatusPolarity;

import java.util.List;
import java.util.Map;

/**
 * Immutable snapshot of combat state for inspection, testing, and libGDX frontend rendering.
 */
public record CombatSnapshot(
    int encounterId,
    String encounterName,
    CombatPhase phase,
    CombatOutcome outcome,
    int turnNumber,
    Integer activeActorEntityId,
    double currentThreshold,
    List<ParticipantSnapshot> participants,
    List<DialogueLine> preDialogue,
    List<DialogueLine> postDialogue
) {
    public CombatSnapshot {
        participants = List.copyOf(participants);
        preDialogue = List.copyOf(preDialogue);
        postDialogue = List.copyOf(postDialogue);
    }

    public enum CombatPhase {
        NOT_STARTED,
        AWAITING_PLAYER_ACTION,
        ENEMY_TURN,
        ENDED
    }

    public enum CombatOutcome {
        ONGOING,
        VICTORY,
        DEFEAT
    }

    public record StatusSnapshot(
        String statusId,
        StatusPolarity polarity,
        int stacks
    ) {}

    public record LingeringEffectSnapshot(
        String instanceId,
        String effectId,
        String triggerEvent,
        int stacks,
        Integer remainingCharges,
        Integer remainingTurns,
        boolean persistAfterCombat
    ) {}

    public record ParticipantSnapshot(
        int entityId,
        int slot,
        CombatSide side,
        boolean player,
        String name,
        Integer enemyTemplateId,
        int currentHp,
        int maxHp,
        int block,
        double speed,
        double accumulatedSpeed,
        boolean alive,
        Map<Element, Integer> spiritRoots,
        Map<Element, Integer> qiPool,
        List<Ability> activeAbilities,
        List<Ability> passiveAbilities,
        List<StatusSnapshot> statuses,
        List<LingeringEffectSnapshot> lingeringEffects
    ) {
        public ParticipantSnapshot {
            spiritRoots = Map.copyOf(spiritRoots);
            qiPool = Map.copyOf(qiPool);
            activeAbilities = List.copyOf(activeAbilities);
            passiveAbilities = List.copyOf(passiveAbilities);
            statuses = List.copyOf(statuses);
            lingeringEffects = List.copyOf(lingeringEffects);
        }
    }
}

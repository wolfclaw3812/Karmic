package karmic.combat;

import karmic.combat.CombatEvents.MutableModifierZones;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.ImmediateEffectDefinition;
import karmic.engine.EngineContracts.LingeringEffectDefinition;
import karmic.engine.EngineContracts.StatusEffectDefinition;
import karmic.engine.EngineContracts.StatusPolarity;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Executable combat effect contracts extending the core EngineContracts registry definitions.
 */
public final class CombatEffects {
    private CombatEffects() {}

    public enum ActivationRestriction {
        NONE,
        ONCE_PER_TURN,
        ONCE_PER_COMBAT,
        FIRST_ACTION_ONLY
    }

    public interface CombatImmediateEffect extends ImmediateEffectDefinition {
        void execute(CombatEffectContext context);
    }

    public interface CombatLingeringEffect extends LingeringEffectDefinition {
        String triggerEvent();

        default boolean testCondition(CombatTriggerView view, Object payload) {
            return true;
        }

        void onTrigger(CombatTriggerContext context, Object payload);

        default Integer initialCharges() {
            return null;
        }

        default Integer initialTurns() {
            return null;
        }

        default boolean persistAfterCombat() {
            return false;
        }

        default Set<Element> preservedQiElements(CombatParticipant owner, int stacks) {
            return Set.of();
        }

        default int qiDrawCountModifier(CombatParticipant owner, int stacks) {
            return 0;
        }

        default Map<Element, Integer> spiritWeightModifiers(CombatParticipant owner, int stacks) {
            return Map.of();
        }

        /**
         * Optional override for turn-start Block decay multiplier (default is 0.5).
         * Return null to leave default halving unchanged.
         */
        default Double blockDecayMultiplier(CombatParticipant owner, int stacks) {
            return null;
        }

        default boolean canRevive(CombatParticipant owner, int stacks) {
            return false;
        }

        default int reviveHp(CombatParticipant owner, int stacks) {
            return 0;
        }
    }

    public interface CombatStatusEffect extends StatusEffectDefinition {
        StatusPolarity polarity();

        default void onTurnStart(CombatStatusContext context) {}

        default void onBeforeIncomingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {}

        default int turnStartStackDecay(int currentStacks) {
            return 0;
        }

        default int turnEndStackDecay(int currentStacks) {
            return 0;
        }
    }

    public interface CombatTriggerView {
        int ownerEntityId();

        int stacks();

        CombatParticipant owner();

        CombatParticipant participant(int entityId);

        List<CombatParticipant> aliveParticipants();
    }

    public interface CombatActions {
        CombatParticipant participant(int entityId);

        List<CombatParticipant> aliveParticipants();

        void dealAttackDamage(int sourceEntityId, int targetEntityId, double baseDamage);

        void grantDefendBlock(int sourceEntityId, int targetEntityId, double baseBlock);

        void dealEffectDamage(int sourceEntityId, int targetEntityId, double flatDamage);

        void applyDirectHpChange(int sourceEntityId, int targetEntityId, int deltaHp);

        void applyStatus(int sourceEntityId, int targetEntityId, String statusId, int stacks);

        void removeStatus(int targetEntityId, String statusId, Integer stacksToRemove);

        void gainQi(int participantEntityId, Element element, int amount);

        void drawQi(int participantEntityId, int count);

        void applyLingeringEffect(int ownerEntityId, String lingeringEffectId, int stacks);

        void modifySpeed(int participantEntityId, double newSpeed);

        CombatParticipant summonParticipant(CombatSide side, int slot, EnemyTemplate template);

        void triggerExplicitWinCondition(String reason);
    }

    public interface CombatEffectContext extends CombatActions {
        int sourceEntityId();

        List<Integer> targetEntityIds();
    }

    public interface CombatTriggerContext extends CombatActions, CombatTriggerView {
        String instanceId();

        int depth();
    }

    public interface CombatStatusContext extends CombatActions {
        int ownerEntityId();

        String statusId();

        int stacks();

        void dealStatusDamage(int targetEntityId, int amount);
    }
}

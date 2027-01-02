package karmic.combat;

import karmic.combat.CombatEvents.MutableModifierZones;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.ImmediateEffectDefinition;
import karmic.engine.EngineContracts.LingeringEffectDefinition;
import karmic.engine.EngineContracts.StatusEffectDefinition;
import karmic.engine.EngineContracts.StatusPolarity;
import karmic.engine.GameRandom;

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

        default void onBeforeOutgoingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {}

        default void onBeforeOutgoingAttack(
            CombatParticipant owner,
            int stacks,
            MutableModifierZones zones,
            CombatConfig config
        ) {
            onBeforeOutgoingAttack(owner, stacks, zones);
        }

        /**
         * Optional number of stacks to consume immediately after a single outgoing Attack resolves.
         */
        default int stacksConsumedAfterOutgoingAttack(int currentStacks) {
            return 0;
        }

        /**
         * Whether outgoing Attack damage ignores target Block while this lingering effect is active.
         */
        default boolean ignoresBlockOnOutgoingAttack(CombatParticipant owner, int stacks) {
            return false;
        }

        /**
         * Multiplier applied to outgoing Attack damage against target Block while this lingering effect is active.
         */
        default double outgoingAttackBlockDamageMultiplier(CombatParticipant owner, int stacks) {
            return 1.0;
        }

        /**
         * Whether outgoing calculated Attack damage is converted into Direct HP drain instead of hitting Block.
         */
        default boolean convertsOutgoingAttackToDirectHp(CombatParticipant owner, int stacks) {
            return false;
        }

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
         * Optional override for turn-start excess Block decay multiplier (default is 0.5).
         * Applies only to Block above the participant's current HP.
         * Return null to leave default excess halving unchanged.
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

        default void onBeforeOutgoingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {}

        default void onBeforeOutgoingAttack(
            CombatParticipant owner,
            int stacks,
            MutableModifierZones zones,
            CombatConfig config
        ) {
            onBeforeOutgoingAttack(owner, stacks, zones);
        }

        default void onBeforeIncomingAttack(CombatParticipant owner, int stacks, MutableModifierZones zones) {}

        default void onBeforeIncomingAttack(
            CombatParticipant owner,
            int stacks,
            MutableModifierZones zones,
            CombatConfig config
        ) {
            onBeforeIncomingAttack(owner, stacks, zones);
        }

        default int turnStartStackDecay(int currentStacks) {
            return 0;
        }

        default int turnEndStackDecay(int currentStacks) {
            return 0;
        }
    }

    public interface CombatTriggerView {
        String instanceId();

        int ownerEntityId();

        int stacks();

        CombatParticipant owner();

        CombatParticipant participant(int entityId);

        List<CombatParticipant> aliveParticipants();
    }

    public interface CombatActions {
        CombatParticipant participant(int entityId);

        List<CombatParticipant> aliveParticipants();

        GameRandom random();

        void dealAttackDamage(int sourceEntityId, int targetEntityId, double baseDamage);

        void grantDefendBlock(int sourceEntityId, int targetEntityId, double baseBlock);

        void dealEffectDamage(int sourceEntityId, int targetEntityId, double flatDamage);

        void applyDirectHpChange(int sourceEntityId, int targetEntityId, int deltaHp);

        void applyStatus(int sourceEntityId, int targetEntityId, String statusId, int stacks);

        void removeStatus(int targetEntityId, String statusId, Integer stacksToRemove);

        void gainQi(int participantEntityId, Element element, int amount);

        default void loseQi(int participantEntityId, Element element, int amount) {}

        void drawQi(int participantEntityId, int count);

        void applyLingeringEffect(int ownerEntityId, String lingeringEffectId, int stacks);

        default void removeLingeringEffect(int ownerEntityId, String lingeringEffectId, Integer stacksToRemove) {}

        default void modifyMaxHp(int sourceEntityId, int targetEntityId, int deltaMaxHp) {}

        default void gainPermanentMaxHp(int sourceEntityId, int targetEntityId, int deltaMaxHp) {}

        default void removeBlock(int targetEntityId, Integer amountToRemove) {}

        default void consumeQi(int participantEntityId, Element element, Integer amountToConsume) {}

        default void triggerTurnEffects(int targetEntityId, String phase, String optionalStatusId) {}

        default int maxSingleEnemyHpLoss() {
            return 0;
        }

        void modifySpeed(int participantEntityId, double newSpeed);

        CombatParticipant summonParticipant(CombatSide side, int slot, EnemyTemplate template);

        void triggerExplicitWinCondition(String reason);
    }

    public interface CombatEffectContext extends CombatActions {
        int sourceEntityId();

        List<Integer> targetEntityIds();

        default List<Integer> cardTargetEntityIds() {
            return targetEntityIds();
        }

        default Map<String, Object> params() {
            return Map.of();
        }

        default Object triggerPayload() {
            return null;
        }

        default Boolean optionalParamBoolean(String key) {
            Object value = params().get(key);
            if (value == null) {
                return null;
            }
            if (value instanceof Boolean b) {
                return b;
            }
            throw new IllegalArgumentException("Non-boolean effect parameter: " + key);
        }

        default double paramDouble(String key) {
            Object value = params().get(key);
            if (value instanceof Number number) {
                return number.doubleValue();
            }
            throw new IllegalArgumentException("Missing or non-numeric effect parameter: " + key);
        }

        default Double optionalParamDouble(String key) {
            Object value = params().get(key);
            if (value == null) {
                return null;
            }
            if (value instanceof Number number) {
                return number.doubleValue();
            }
            throw new IllegalArgumentException("Non-numeric effect parameter: " + key);
        }

        default int paramInt(String key) {
            Object value = params().get(key);
            if (value instanceof Number number) {
                return number.intValue();
            }
            throw new IllegalArgumentException("Missing or non-numeric effect parameter: " + key);
        }

        default Integer optionalParamInt(String key) {
            Object value = params().get(key);
            if (value == null) {
                return null;
            }
            if (value instanceof Number number) {
                return number.intValue();
            }
            throw new IllegalArgumentException("Non-numeric effect parameter: " + key);
        }

        default String paramString(String key) {
            Object value = params().get(key);
            if (value instanceof String str && !str.isBlank()) {
                return str;
            }
            throw new IllegalArgumentException("Missing or non-string effect parameter: " + key);
        }

        default String optionalParamString(String key) {
            Object value = params().get(key);
            if (value == null) {
                return null;
            }
            if (value instanceof String str) {
                return str.isBlank() ? null : str;
            }
            throw new IllegalArgumentException("Non-string effect parameter: " + key);
        }

        default Element paramElement(String key) {
            Object value = params().get(key);
            if (value instanceof Element element) {
                return element;
            }
            if (value instanceof String str && !str.isBlank()) {
                return Element.valueOf(str.trim().toUpperCase(java.util.Locale.ROOT));
            }
            throw new IllegalArgumentException("Missing or invalid element parameter: " + key);
        }
    }

    public interface CombatTriggerContext extends CombatActions, CombatTriggerView {
        int depth();

        void consumeStacks(int stacks);
    }

    public interface CombatStatusContext extends CombatActions {
        int ownerEntityId();

        String statusId();

        int stacks();

        void dealStatusDamage(int targetEntityId, int amount);
    }
}

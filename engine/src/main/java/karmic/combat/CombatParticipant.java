package karmic.combat;

import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.CombatantConditionView;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.HybridLingeringDefinition;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.StatusPolarity;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Mutable combat state for a single participant (player, ally, or enemy).
 * Keeps combat {@code slot} separate from runtime {@code entityId}.
 */
public final class CombatParticipant implements CombatantConditionView {
    private final int entityId;
    private final int slot;
    private final CombatSide side;
    private final boolean player;
    private final String name;
    private final Integer enemyTemplateId;

    private int currentHp;
    private int maxHp;
    private int block;
    private double speed;
    private double accumulatedSpeed;
    private final EnumMap<Element, Integer> spiritRoots = new EnumMap<>(Element.class);
    private final EnumMap<SpiritCategory, Integer> spiritStacks = new EnumMap<>(SpiritCategory.class);
    private final Map<String, Double> abilityPotencyBonusPercent = new HashMap<>();
    private final int baseQiDrawCount;
    private final QiPool qiPool;

    private final List<Ability> activeAbilities;
    private final List<Ability> passiveAbilities;
    private final EnemyAiModels.EnemyAiProfile aiProfile;
    private final AiRuntimeState aiState;
    private final LinkedHashMap<String, ActiveStatus> statuses = new LinkedHashMap<>();
    private final List<ActiveLingeringEffect> lingeringEffects = new ArrayList<>();

    private boolean alive;
    private final Map<String, Integer> abilityUsesThisTurn = new HashMap<>();
    private final Map<String, Integer> abilityUsesThisCombat = new HashMap<>();
    private int actionsTakenThisTurn;
    private int healthHealedThisTurn;
    private int healthHealedThisCombat;
    private int damageDealtThisTurn;
    private int damageDealtThisCombat;
    private int attacksMadeThisTurn;
    private int attacksMadeThisCombat;
    private String previousActiveAbilityId;

    public CombatParticipant(
        int entityId,
        int slot,
        CombatSide side,
        boolean player,
        String name,
        Integer enemyTemplateId,
        int currentHp,
        int maxHp,
        double speed,
        Map<Element, Integer> spiritRoots,
        int baseQiDrawCount,
        int maxQiPerElement,
        List<Ability> activeAbilities,
        List<Ability> passiveAbilities
    ) {
        this(
            entityId,
            slot,
            side,
            player,
            name,
            enemyTemplateId,
            currentHp,
            maxHp,
            speed,
            spiritRoots,
            baseQiDrawCount,
            maxQiPerElement,
            activeAbilities,
            passiveAbilities,
            EnemyAiModels.EnemyAiProfile.EMPTY
        );
    }

    public CombatParticipant(
        int entityId,
        int slot,
        CombatSide side,
        boolean player,
        String name,
        Integer enemyTemplateId,
        int currentHp,
        int maxHp,
        double speed,
        Map<Element, Integer> spiritRoots,
        int baseQiDrawCount,
        int maxQiPerElement,
        List<Ability> activeAbilities,
        List<Ability> passiveAbilities,
        EnemyAiModels.EnemyAiProfile aiProfile
    ) {
        this.entityId = entityId;
        this.slot = slot;
        this.side = Objects.requireNonNull(side, "side must not be null");
        this.player = player;
        this.name = Objects.requireNonNull(name, "name must not be null");
        this.enemyTemplateId = enemyTemplateId;
        this.currentHp = currentHp;
        this.maxHp = maxHp;
        this.block = 0;
        this.speed = speed;
        this.accumulatedSpeed = 0.0;
        for (Element element : Element.values()) {
            int value = spiritRoots == null ? 0 : spiritRoots.getOrDefault(element, 0);
            this.spiritRoots.put(element, Math.max(0, value));
        }
        this.baseQiDrawCount = baseQiDrawCount;
        this.qiPool = new QiPool(maxQiPerElement);
        this.activeAbilities = new ArrayList<>(activeAbilities == null ? List.of() : activeAbilities);
        this.passiveAbilities = new ArrayList<>(passiveAbilities == null ? List.of() : passiveAbilities);
        this.aiProfile = aiProfile == null ? EnemyAiModels.EnemyAiProfile.EMPTY : aiProfile;
        this.aiState = new AiRuntimeState(this.aiProfile.initialState());
        this.alive = currentHp > 0;
    }

    public EnemyAiModels.EnemyAiProfile aiProfile() {
        return aiProfile;
    }

    public String currentAiState() {
        return aiState.currentState();
    }

    AiRuntimeState aiStateInternal() {
        return aiState;
    }

    public int entityId() {
        return entityId;
    }

    public int slot() {
        return slot;
    }

    public CombatSide side() {
        return side;
    }

    public boolean isPlayer() {
        return player;
    }

    public String name() {
        return name;
    }

    public Integer enemyTemplateId() {
        return enemyTemplateId;
    }

    public int currentHp() {
        return currentHp;
    }

    public int maxHp() {
        return maxHp;
    }

    public int block() {
        return block;
    }

    public double speed() {
        return speed;
    }

    public double accumulatedSpeed() {
        return accumulatedSpeed;
    }

    public Map<Element, Integer> spiritRoots() {
        return Map.copyOf(spiritRoots);
    }

    public int baseQiDrawCount() {
        return baseQiDrawCount;
    }

    public QiPool qiPool() {
        return qiPool;
    }

    public List<Ability> activeAbilities() {
        return List.copyOf(activeAbilities);
    }

    public List<Ability> passiveAbilities() {
        return List.copyOf(passiveAbilities);
    }

    public boolean isAlive() {
        return alive;
    }

    public void setCurrentHp(int hp) {
        this.currentHp = Math.max(0, Math.min(maxHp, hp));
    }

    public void setMaxHp(int maxHp) {
        if (maxHp < 1) {
            throw new IllegalArgumentException("maxHp must be >= 1");
        }
        this.maxHp = maxHp;
        if (this.currentHp > maxHp) {
            this.currentHp = maxHp;
        }
    }

    public void setBlock(int block) {
        this.block = Math.max(0, block);
    }

    public void addBlock(int amount) {
        if (amount > 0) {
            this.block = (int) Math.min(Integer.MAX_VALUE, (long) this.block + amount);
        }
    }

    public void setSpeed(double speed) {
        if (!Double.isFinite(speed)) {
            throw new IllegalArgumentException("speed must be finite");
        }
        this.speed = speed;
    }

    public void setAccumulatedSpeed(double accumulatedSpeed) {
        this.accumulatedSpeed = accumulatedSpeed;
    }

    public void addAccumulatedSpeed(double delta) {
        this.accumulatedSpeed += delta;
    }

    public void setAlive(boolean alive) {
        this.alive = alive;
    }

    public void setSpiritRoot(Element element, int value, int maxSpiritRoot) {
        Objects.requireNonNull(element, "element must not be null");
        spiritRoots.put(element, Math.max(0, Math.min(maxSpiritRoot, value)));
    }

    public void setSpiritStacks(SpiritCategory category, int value) {
        Objects.requireNonNull(category, "category must not be null");
        if (value < 0) {
            throw new IllegalArgumentException("spiritStacks must be >= 0");
        }
        if (value == 0) {
            spiritStacks.remove(category);
        } else {
            spiritStacks.put(category, value);
        }
    }

    public void reorderAbilities(AbilityType type, int fromIndex, int toIndex) {
        Objects.requireNonNull(type, "type must not be null");
        List<Ability> list = type == AbilityType.ACTIVE ? activeAbilities : passiveAbilities;
        if (fromIndex < 0 || fromIndex >= list.size() || toIndex < 0 || toIndex >= list.size()) {
            throw new IllegalArgumentException("Reorder indices out of bounds");
        }
        if (fromIndex == toIndex) {
            return;
        }
        Ability moved = list.remove(fromIndex);
        list.add(toIndex, moved);
    }

    public Ability findActiveAbility(String abilityId) {
        for (Ability ability : activeAbilities) {
            if (ability.id().equals(abilityId)) {
                return ability;
            }
        }
        return null;
    }

    public LinkedHashMap<String, ActiveStatus> statusesInternal() {
        return statuses;
    }

    public ActiveStatus status(String statusId) {
        return statuses.get(statusId);
    }

    public List<ActiveStatus> statusesByPolarity(StatusPolarity polarity) {
        List<ActiveStatus> result = new ArrayList<>();
        for (ActiveStatus status : statuses.values()) {
            if (status.polarity() == polarity) {
                result.add(status);
            }
        }
        return result;
    }

    public List<ActiveLingeringEffect> lingeringEffectsInternal() {
        return lingeringEffects;
    }

    public List<ActiveLingeringEffect> lingeringEffects() {
        return List.copyOf(lingeringEffects);
    }

    @Override
    public int statusStacks(String statusId) {
        if (statusId == null) {
            return 0;
        }
        ActiveStatus active = statuses.get(statusId);
        return active == null ? 0 : Math.max(0, active.stacks());
    }

    @Override
    public int statusTypeCount(StatusPolarity polarity) {
        if (polarity == null) {
            return 0;
        }
        int count = 0;
        for (ActiveStatus status : statuses.values()) {
            if (status.polarity() == polarity && status.stacks() > 0) {
                count++;
            }
        }
        return count;
    }

    @Override
    public int lingeringStacks(String lingeringId) {
        if (lingeringId == null) {
            return 0;
        }
        int sum = 0;
        for (ActiveLingeringEffect effect : lingeringEffects) {
            if (!effect.isExpired() && lingeringId.equals(effect.effectId()) && effect.stacks() > 0) {
                sum += effect.stacks();
            }
        }
        return sum;
    }

    public int spiritStacks(SpiritCategory category) {
        return category == null ? 0 : spiritStacks.getOrDefault(category, 0);
    }

    public void setSpiritStacks(Map<SpiritCategory, Integer> values) {
        spiritStacks.clear();
        if (values != null) {
            for (Map.Entry<SpiritCategory, Integer> entry : values.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0) {
                    spiritStacks.put(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    public double abilityPotencyBonusPercent(String abilityId) {
        return abilityId == null ? 0.0 : abilityPotencyBonusPercent.getOrDefault(abilityId, 0.0);
    }

    public double abilityPotencyMultiplier(String abilityId) {
        double pct = abilityPotencyBonusPercent(abilityId);
        return pct > 0.0 ? (1.0 + pct / 100.0) : 1.0;
    }

    public void setAbilityPotencyBonusPercent(Map<String, Double> bonuses) {
        abilityPotencyBonusPercent.clear();
        if (bonuses != null) {
            for (Map.Entry<String, Double> entry : bonuses.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && Double.isFinite(entry.getValue())
                    && entry.getValue() > 0.0) {
                    abilityPotencyBonusPercent.put(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    public void resetTurnUsage() {
        abilityUsesThisTurn.clear();
        actionsTakenThisTurn = 0;
        healthHealedThisTurn = 0;
        damageDealtThisTurn = 0;
        attacksMadeThisTurn = 0;
    }

    public int abilityUsesThisTurn(String abilityId) {
        return abilityUsesThisTurn.getOrDefault(abilityId, 0);
    }

    public int abilityUsesThisCombat(String abilityId) {
        return abilityUsesThisCombat.getOrDefault(abilityId, 0);
    }

    public int actionsTakenThisTurn() {
        return actionsTakenThisTurn;
    }

    public int healthHealedThisTurn() {
        return healthHealedThisTurn;
    }

    public int healthHealedThisCombat() {
        return healthHealedThisCombat;
    }

    public int damageDealtThisTurn() {
        return damageDealtThisTurn;
    }

    public int damageDealtThisCombat() {
        return damageDealtThisCombat;
    }

    public int attacksMadeThisTurn() {
        return attacksMadeThisTurn;
    }

    public int attacksMadeThisCombat() {
        return attacksMadeThisCombat;
    }

    void recordHealthHealed(int amount) {
        if (amount > 0) {
            healthHealedThisTurn += amount;
            healthHealedThisCombat += amount;
        }
    }

    void recordDamageDealt(int amount) {
        if (amount > 0) {
            damageDealtThisTurn += amount;
            damageDealtThisCombat += amount;
        }
    }

    void recordAttackMade() {
        attacksMadeThisTurn++;
        attacksMadeThisCombat++;
    }

    String previousActiveAbilityId() {
        return previousActiveAbilityId;
    }

    void setPreviousActiveAbilityId(String abilityId) {
        previousActiveAbilityId = abilityId;
    }

    public void recordAbilityUse(String abilityId) {
        abilityUsesThisTurn.merge(abilityId, 1, Integer::sum);
        abilityUsesThisCombat.merge(abilityId, 1, Integer::sum);
        actionsTakenThisTurn++;
    }

    public CombatSnapshot.ParticipantSnapshot toSnapshot() {
        List<CombatSnapshot.StatusSnapshot> statusSnapshots = new ArrayList<>(statuses.size());
        for (ActiveStatus status : statuses.values()) {
            statusSnapshots.add(new CombatSnapshot.StatusSnapshot(
                status.statusId(),
                status.polarity(),
                status.stacks()
            ));
        }
        List<CombatSnapshot.LingeringEffectSnapshot> lingeringSnapshots = new ArrayList<>(lingeringEffects.size());
        for (ActiveLingeringEffect effect : lingeringEffects) {
            lingeringSnapshots.add(new CombatSnapshot.LingeringEffectSnapshot(
                effect.instanceId(),
                effect.effectId(),
                effect.triggerEvent(),
                effect.stacks(),
                effect.remainingCharges(),
                effect.remainingTurns(),
                effect.persistAfterCombat()
            ));
        }
        return new CombatSnapshot.ParticipantSnapshot(
            entityId,
            slot,
            side,
            player,
            name,
            enemyTemplateId,
            currentHp,
            maxHp,
            block,
            speed,
            accumulatedSpeed,
            alive,
            spiritRoots(),
            qiPool.snapshot(),
            activeAbilities(),
            passiveAbilities(),
            statusSnapshots,
            lingeringSnapshots
        );
    }

    public static final class ActiveStatus {
        private final String statusId;
        private final StatusPolarity polarity;
        private int stacks;

        public ActiveStatus(String statusId, StatusPolarity polarity, int stacks) {
            this.statusId = Objects.requireNonNull(statusId, "statusId must not be null");
            this.polarity = Objects.requireNonNull(polarity, "polarity must not be null");
            this.stacks = stacks;
        }

        public String statusId() {
            return statusId;
        }

        public StatusPolarity polarity() {
            return polarity;
        }

        public int stacks() {
            return stacks;
        }

        public void setStacks(int stacks) {
            this.stacks = Math.max(0, stacks);
        }
    }

    public static final class ActiveLingeringEffect {
        private final String instanceId;
        private final String effectId;
        private final String triggerEvent;
        private final int ownerEntityId;
        private final boolean persistAfterCombat;
        private final HybridLingeringDefinition hybridDefinition;
        private int stacks;
        private Integer remainingCharges;
        private Integer remainingTurns;

        public ActiveLingeringEffect(
            String instanceId,
            String effectId,
            String triggerEvent,
            int ownerEntityId,
            int stacks,
            Integer remainingCharges,
            Integer remainingTurns,
            boolean persistAfterCombat
        ) {
            this(
                instanceId,
                effectId,
                triggerEvent,
                ownerEntityId,
                stacks,
                remainingCharges,
                remainingTurns,
                persistAfterCombat,
                null
            );
        }

        public ActiveLingeringEffect(
            String instanceId,
            String effectId,
            String triggerEvent,
            int ownerEntityId,
            int stacks,
            Integer remainingCharges,
            Integer remainingTurns,
            boolean persistAfterCombat,
            HybridLingeringDefinition hybridDefinition
        ) {
            this.instanceId = Objects.requireNonNull(instanceId, "instanceId must not be null");
            this.effectId = Objects.requireNonNull(effectId, "effectId must not be null");
            this.triggerEvent = Objects.requireNonNull(triggerEvent, "triggerEvent must not be null");
            this.ownerEntityId = ownerEntityId;
            this.stacks = stacks;
            this.remainingCharges = remainingCharges;
            this.remainingTurns = remainingTurns;
            this.persistAfterCombat = persistAfterCombat;
            this.hybridDefinition = hybridDefinition;
        }

        public HybridLingeringDefinition hybridDefinition() {
            return hybridDefinition;
        }

        public String instanceId() {
            return instanceId;
        }

        public String effectId() {
            return effectId;
        }

        public String triggerEvent() {
            return triggerEvent;
        }

        public int ownerEntityId() {
            return ownerEntityId;
        }

        public int stacks() {
            return stacks;
        }

        public void addStacks(int delta) {
            this.stacks = Math.max(0, this.stacks + delta);
        }

        public Integer remainingCharges() {
            return remainingCharges;
        }

        public void decrementCharge() {
            if (remainingCharges != null && remainingCharges > 0) {
                remainingCharges = remainingCharges - 1;
            }
        }

        public Integer remainingTurns() {
            return remainingTurns;
        }

        public void decrementTurn() {
            if (remainingTurns != null && remainingTurns > 0) {
                remainingTurns = remainingTurns - 1;
            }
        }

        public boolean persistAfterCombat() {
            return persistAfterCombat;
        }

        public boolean isExpired() {
            return stacks <= 0
                || (remainingCharges != null && remainingCharges <= 0)
                || (remainingTurns != null && remainingTurns <= 0);
        }
    }

    static final class AiRuntimeState {
        private String currentState;
        private int actorTurnCount;
        private final Map<String, Integer> ruleUsesThisTurn = new HashMap<>();
        private final Map<String, Integer> ruleUsesThisCombat = new HashMap<>();
        private final Map<String, Integer> ruleLastUsedTurn = new HashMap<>();
        private String lastRuleKey;
        private int consecutiveRuleCount;

        AiRuntimeState(String initialState) {
            this.currentState = initialState;
        }

        String currentState() {
            return currentState;
        }

        void setCurrentState(String nextState) {
            if (!Objects.equals(this.currentState, nextState)) {
                this.currentState = nextState;
                this.lastRuleKey = null;
                this.consecutiveRuleCount = 0;
            }
        }

        int actorTurnCount() {
            return actorTurnCount;
        }

        void beginTurn() {
            actorTurnCount++;
            ruleUsesThisTurn.clear();
        }

        int usesThisTurn(String ruleKey) {
            return ruleUsesThisTurn.getOrDefault(ruleKey, 0);
        }

        int usesThisCombat(String ruleKey) {
            return ruleUsesThisCombat.getOrDefault(ruleKey, 0);
        }

        Integer lastUsedTurn(String ruleKey) {
            return ruleLastUsedTurn.get(ruleKey);
        }

        int consecutiveCount(String ruleKey) {
            return Objects.equals(lastRuleKey, ruleKey) ? consecutiveRuleCount : 0;
        }

        void recordRuleExecution(String ruleKey) {
            ruleUsesThisTurn.merge(ruleKey, 1, Integer::sum);
            ruleUsesThisCombat.merge(ruleKey, 1, Integer::sum);
            ruleLastUsedTurn.put(ruleKey, actorTurnCount);
            if (Objects.equals(lastRuleKey, ruleKey)) {
                consecutiveRuleCount++;
            } else {
                lastRuleKey = ruleKey;
                consecutiveRuleCount = 1;
            }
        }
    }
}

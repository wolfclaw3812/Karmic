package karmic.combat;

import karmic.combat.CombatEffects.ActivationRestriction;
import karmic.combat.CombatEffects.CombatEffectContext;
import karmic.combat.CombatEffects.CombatImmediateEffect;
import karmic.combat.CombatEffects.CombatLingeringEffect;
import karmic.combat.CombatEffects.CombatStatusContext;
import karmic.combat.CombatEffects.CombatStatusEffect;
import karmic.combat.CombatEffects.CombatTriggerContext;
import karmic.combat.CombatEffects.CombatTriggerView;
import karmic.combat.CombatEvents.AbilityActivatedPayload;
import karmic.combat.CombatEvents.AbilityResolvedPayload;
import karmic.combat.CombatEvents.BlockGainedPayload;
import karmic.combat.CombatEvents.BlockLostPayload;
import karmic.combat.CombatEvents.CombatStartPayload;
import karmic.combat.CombatEvents.DamageKind;
import karmic.combat.CombatEvents.DamagePayload;
import karmic.combat.CombatEvents.HealPayload;
import karmic.combat.CombatEvents.HpDrainedPayload;
import karmic.combat.CombatEvents.ModifierCalcPayload;
import karmic.combat.CombatEvents.MutableModifierZones;
import karmic.combat.CombatEvents.ParticipantDefeatedPayload;
import karmic.combat.CombatEvents.QiDrawnPayload;
import karmic.combat.CombatEvents.QiGainedPayload;
import karmic.combat.CombatEvents.StatusAppliedPayload;
import karmic.combat.CombatEvents.TurnPayload;
import karmic.combat.CombatParticipant.ActiveLingeringEffect;
import karmic.combat.CombatParticipant.ActiveStatus;
import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.combat.CombatSnapshot.CombatPhase;
import karmic.combat.EnemyAiModels.AiCondition;
import karmic.combat.EnemyAiModels.AiRule;
import karmic.combat.EnemyAiModels.AiState;
import karmic.combat.EnemyAiModels.AiTransition;
import karmic.combat.EnemyAiModels.EnemyAiProfile;
import karmic.combat.EnemyAiModels.SelectionMode;
import karmic.combat.EnemyAiModels.StatusCondition;
import karmic.combat.EnemyAiModels.TargetPolicy;
import karmic.combat.EnemyAiModels.TransitionTrigger;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.engine.ActionActivationTracker;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityEffectDefinition;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.ConditionEvaluationContext;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.HybridChildEffect;
import karmic.engine.EngineContracts.HybridChildTargeting;
import karmic.engine.EngineContracts.HybridLingeringDefinition;
import karmic.engine.EngineContracts.HybridScalingMode;
import karmic.engine.EngineContracts.HybridStackLossKind;
import karmic.engine.EngineContracts.HybridStackLossRule;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.StatusEffectDefinition;
import karmic.engine.EngineContracts.StatusPolarity;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.EngineContracts.UseCondition;
import karmic.engine.EventDispatcher;
import karmic.engine.EventDispatcher.LingeringEffectHandler;
import karmic.engine.EventDispatcher.TriggerContext;
import karmic.engine.GameRandom;
import karmic.engine.ModifierZones;
import karmic.engine.WarningLog;
import karmic.run.CombatResolution;

import java.io.IOException;
import java.io.UncheckedIOException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Headless, deterministic combat resolution engine.
 * Manages encounter instantiation, Action Value scheduling, strict turn-start/turn-end sequences,
 * Qi pools and Spirit Weighting, 3-zone Attack/Defend math, statuses, lingering effects with
 * trigger-chain safeguards, targeting rules, baseline enemy AI, immutable snapshots, and
 * ordered presentation events.
 */
public final class CombatSession {
    private static final int MAX_ENEMY_ACTIONS_PER_TURN = 100;

    private final CombatConfig config;
    private final EffectRegistries registries;
    private final GameRandom random;
    private final EnemyEncounterDefinition encounter;
    private final WarningLog warningLog;
    private final ActionValueScheduler scheduler = new ActionValueScheduler();
    private final EventDispatcher dispatcher;

    private final Map<Integer, CombatParticipant> participantsById = new LinkedHashMap<>();
    private final Map<String, ActivationRestriction> abilityRestrictions = new HashMap<>();
    private final List<CombatStartDifficultyEffect.Invocation> combatStartEnemyEffects;

    private final List<CombatPresentationEvent> allPresentationEvents = new ArrayList<>();
    private int drainedEventIndex = 0;

    private final Deque<ActionActivationTracker> actionStack = new ArrayDeque<>();
    private final Deque<TriggerContext> triggerContextStack = new ArrayDeque<>();
    private final Deque<AbilityExecution> abilityExecutionStack = new ArrayDeque<>();

    private int nextEntityId;
    private int nextLingeringInstanceSeq = 1;
    private CombatPhase phase = CombatPhase.NOT_STARTED;
    private CombatOutcome outcome = CombatOutcome.ONGOING;
    private int turnNumber = 0;
    private Integer activeActorEntityId = null;
    private double currentThreshold = 0.0;
    private int maxSingleEnemyHpLoss = 0;
    private int permanentPlayerMaxHpGain = 0;
    private final Set<String> abilitiesThatDefeatedEnemy = new LinkedHashSet<>();

    public CombatSession(
        CombatConfig config,
        EffectRegistries registries,
        GameRandom random,
        PlayerCombatSetup playerSetup,
        EnemyEncounterDefinition encounter,
        Map<Integer, EnemyTemplate> enemyTemplates
    ) {
        this(config, registries, random, playerSetup, encounter, enemyTemplates, Map.of(), null);
    }

    public CombatSession(
        CombatConfig config,
        EffectRegistries registries,
        GameRandom random,
        PlayerCombatSetup playerSetup,
        EnemyEncounterDefinition encounter,
        Map<Integer, EnemyTemplate> enemyTemplates,
        Map<String, ActivationRestriction> abilityRestrictions
    ) {
        this(config, registries, random, playerSetup, encounter, enemyTemplates, abilityRestrictions, null);
    }

    public CombatSession(
        CombatConfig config,
        EffectRegistries registries,
        GameRandom random,
        PlayerCombatSetup playerSetup,
        EnemyEncounterDefinition encounter,
        Map<Integer, EnemyTemplate> enemyTemplates,
        Map<String, ActivationRestriction> abilityRestrictions,
        WarningLog warningLog
    ) {
        this(
            config,
            registries,
            random,
            playerSetup,
            encounter,
            enemyTemplates,
            abilityRestrictions,
            warningLog,
            List.of()
        );
    }

    public CombatSession(
        CombatConfig config,
        EffectRegistries registries,
        GameRandom random,
        PlayerCombatSetup playerSetup,
        EnemyEncounterDefinition encounter,
        Map<Integer, EnemyTemplate> enemyTemplates,
        Map<String, ActivationRestriction> abilityRestrictions,
        WarningLog warningLog,
        List<CombatStartDifficultyEffect.Invocation> combatStartEnemyEffects
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.registries = Objects.requireNonNull(registries, "registries must not be null");
        this.random = Objects.requireNonNull(random, "random must not be null");
        Objects.requireNonNull(playerSetup, "playerSetup must not be null");
        this.encounter = Objects.requireNonNull(encounter, "encounter must not be null");
        Objects.requireNonNull(enemyTemplates, "enemyTemplates must not be null");
        this.warningLog = warningLog;
        this.combatStartEnemyEffects = combatStartEnemyEffects == null
            ? List.of()
            : List.copyOf(combatStartEnemyEffects);

        if (!registries.isInitialized()) {
            throw new IllegalStateException("EffectRegistries must be initialized before starting combat");
        }
        if (encounter.spawns().isEmpty()) {
            throw new IllegalArgumentException("Encounter must contain at least one enemy spawn");
        }
        if (encounter.spawns().size() > config.maxEnemiesPerCombat()) {
            throw new IllegalArgumentException(
                "Encounter spawns (" + encounter.spawns().size() + ") exceed max_enemies_per_combat ("
                    + config.maxEnemiesPerCombat() + ")"
            );
        }

        this.dispatcher = new EventDispatcher(config.maxNestedTriggerDepth());
        if (abilityRestrictions != null) {
            this.abilityRestrictions.putAll(abilityRestrictions);
        }

        // Player is always runtime entityId = 0, slot = 0.
        CombatParticipant player = new CombatParticipant(
            0,
            0,
            CombatSide.PLAYER_SIDE,
            true,
            playerSetup.name(),
            null,
            playerSetup.currentHp(),
            playerSetup.maxHp(),
            playerSetup.speed(),
            playerSetup.spiritRoots(),
            playerSetup.baseQiDrawCount(),
            config.maxQiPerElement(),
            playerSetup.activeAbilities(),
            playerSetup.passiveAbilities()
        );
        player.setSpiritStacks(playerSetup.spiritStacks());
        player.setAbilityPotencyBonusPercent(playerSetup.abilityPotencyBonusPercent());
        participantsById.put(0, player);

        // Initial enemies receive runtime entityId = 1..N in ascending slot order.
        List<EnemySpawn> sortedSpawns = new ArrayList<>(encounter.spawns());
        sortedSpawns.sort(Comparator.comparingInt(EnemySpawn::slot));
        int entityId = 1;
        for (EnemySpawn spawn : sortedSpawns) {
            EnemyTemplate template = enemyTemplates.get(spawn.enemyId());
            if (template == null) {
                throw new IllegalArgumentException("Missing EnemyTemplate for enemyID: " + spawn.enemyId());
            }
            CombatParticipant enemy = new CombatParticipant(
                entityId,
                spawn.slot(),
                CombatSide.ENEMY_SIDE,
                false,
                template.name(),
                template.enemyId(),
                template.maxHp(),
                template.maxHp(),
                template.speed(),
                template.spiritRoots(),
                template.baseQiDrawCount(),
                config.maxQiPerElement(),
                template.activeAbilities(),
                template.passiveAbilities(),
                template.ai()
            );
            participantsById.put(entityId, enemy);
            entityId++;
        }
        this.nextEntityId = entityId;
        this.currentThreshold = scheduler.calculateThreshold(allParticipantsList());
    }

    public CombatPhase phase() {
        return phase;
    }

    public CombatOutcome outcome() {
        return outcome;
    }

    public int maxSingleEnemyHpLoss() {
        return maxSingleEnemyHpLoss;
    }

    public Set<String> abilitiesThatDefeatedEnemy() {
        return Set.copyOf(abilitiesThatDefeatedEnemy);
    }

    public int turnNumber() {
        return turnNumber;
    }

    public Integer activeActorEntityId() {
        return activeActorEntityId;
    }

    public CombatParticipant player() {
        return participantsById.get(0);
    }

    /** Developer-mode helper: syncs the player's combat stats with edited out-of-combat run stats. */
    public void devSyncPlayerStats(
        int maxHp,
        int currentHp,
        double speed,
        Map<Element, Integer> spiritRoots,
        Map<SpiritCategory, Integer> spiritStacks
    ) {
        CombatParticipant player = player();
        player.setMaxHp(maxHp);
        player.setCurrentHp(currentHp);
        if (currentHp > 0 && !player.isAlive()) {
            player.setAlive(true);
        }
        player.setSpeed(speed);
        if (spiritRoots != null) {
            for (Element element : Element.values()) {
                player.setSpiritRoot(element, spiritRoots.getOrDefault(element, 0), Integer.MAX_VALUE);
            }
        }
        if (spiritStacks != null) {
            player.setSpiritStacks(spiritStacks);
        }
    }

    public CombatParticipant participant(int entityId) {
        return participantsById.get(entityId);
    }

    public List<CombatParticipant> participants() {
        return List.copyOf(participantsById.values());
    }

    public CombatSnapshot snapshot() {
        List<CombatSnapshot.ParticipantSnapshot> snapshots = new ArrayList<>(participantsById.size());
        for (CombatParticipant participant : participantsById.values()) {
            snapshots.add(participant.toSnapshot());
        }
        return new CombatSnapshot(
            encounter.id(),
            encounter.name(),
            phase,
            outcome,
            turnNumber,
            activeActorEntityId,
            currentThreshold,
            snapshots,
            encounter.preDialogue(),
            encounter.postDialogue()
        );
    }

    public List<CombatPresentationEvent> presentationEvents() {
        return List.copyOf(allPresentationEvents);
    }

    public List<CombatPresentationEvent> drainPresentationEvents() {
        if (drainedEventIndex >= allPresentationEvents.size()) {
            return List.of();
        }
        List<CombatPresentationEvent> batch = List.copyOf(
            allPresentationEvents.subList(drainedEventIndex, allPresentationEvents.size())
        );
        drainedEventIndex = allPresentationEvents.size();
        return batch;
    }

    public int permanentPlayerMaxHpGain() {
        return permanentPlayerMaxHpGain;
    }

    public CombatResolution toCombatResolution() {
        if (outcome == CombatOutcome.ONGOING) {
            throw new IllegalStateException("Combat has not ended yet");
        }
        if (outcome == CombatOutcome.VICTORY) {
            return CombatResolution.victory(
                player().currentHp(),
                abilitiesThatDefeatedEnemy,
                permanentPlayerMaxHpGain
            );
        }
        return CombatResolution.defeat();
    }

    /**
     * Starts combat: emits CombatStarted, auto-activates all Passive abilities at ON_COMBAT_START
     * for 0 cost, dispatches ON_COMBAT_START lingering effects, and advances to the first actor's turn.
     */
    public void startCombat() {
        if (phase != CombatPhase.NOT_STARTED) {
            throw new IllegalStateException("Combat has already started");
        }

        List<Integer> initialIds = new ArrayList<>(participantsById.keySet());
        emit(new CombatPresentationEvent.CombatStarted(encounter.id(), encounter.name(), initialIds));

        applyCombatStartEnemyEffects();

        // Auto-activate Passive abilities for all participants at 0 cost.
        for (CombatParticipant participant : List.copyOf(participantsById.values())) {
            if (isEnded() || !participant.isAlive()) {
                break;
            }
            activatePassives(participant);
        }

        if (!isEnded()) {
            runDiscreteAction(() -> dispatchEvent(
                CombatEvents.ON_COMBAT_START,
                new CombatStartPayload(aliveParticipants().size())
            ));
            checkCombatOutcome();
        }

        if (!isEnded()) {
            advanceToNextTurn();
        }
    }

    private void applyCombatStartEnemyEffects() {
        if (combatStartEnemyEffects.isEmpty()) {
            return;
        }
        List<CombatParticipant> initialEnemies = new ArrayList<>();
        for (CombatParticipant participant : participantsById.values()) {
            if (participant.side() == CombatSide.ENEMY_SIDE && participant.isAlive()) {
                initialEnemies.add(participant);
            }
        }
        if (initialEnemies.isEmpty()) {
            return;
        }
        for (CombatStartDifficultyEffect.Invocation invocation : combatStartEnemyEffects) {
            var definition = registries.upgradeAndModifier().find(invocation.effectId())
                .orElseThrow(() -> new IllegalStateException(
                    "Unregistered combat-start difficulty effect: " + invocation.effectId()
                ));
            if (definition instanceof CombatStartDifficultyEffect enemyEffect) {
                for (CombatParticipant enemy : initialEnemies) {
                    enemyEffect.applyToEnemyAtCombatStart(enemy, invocation.params());
                }
            }
        }
        this.currentThreshold = scheduler.calculateThreshold(allParticipantsList());
    }

    /**
     * Activates an equipped Active ability for the player during the player's turn.
     */
    public void activatePlayerAbility(String abilityId, Integer targetEntityId) {
        activatePlayerAbility(abilityId, targetEntityId, null);
    }

    /**
     * Activates an equipped Active ability for the player with an optional explicit generic Qi payment.
     */
    public void activatePlayerAbility(
        String abilityId,
        Integer targetEntityId,
        Map<Element, Integer> explicitGenericQiPayment
    ) {
        Objects.requireNonNull(abilityId, "abilityId must not be null");
        requirePlayerTurn();
        CombatParticipant player = player();
        Ability ability = player.findActiveAbility(abilityId);
        if (ability == null) {
            throw new IllegalArgumentException("Player does not have equipped ACTIVE ability: " + abilityId);
        }
        activateAbility(player, ability, targetEntityId, explicitGenericQiPayment);
    }

    /**
     * Freely reorders the player's equipped abilities mid-combat (spec 4.3.5).
     */
    public void reorderPlayerAbilities(AbilityType type, int fromIndex, int toIndex) {
        if (isEnded()) {
            throw new IllegalStateException("Cannot reorder abilities after combat has ended");
        }
        player().reorderAbilities(type, fromIndex, toIndex);
    }

    /**
     * Ends the player's current turn, executing the strict Turn End Sequence and advancing
     * the Action Value scheduler to the next actor.
     */
    public void endPlayerTurn() {
        requirePlayerTurn();
        finishActiveTurn();
    }

    /**
     * Read-only frontend query: whether the player's equipped Active ability is within its use limits
     * (once per turn/combat, first action only) right now, ignoring Qi affordability.
     */
    public boolean isPlayerAbilityWithinUseLimits(String abilityId) {
        Ability ability = player().findActiveAbility(Objects.requireNonNull(abilityId, "abilityId must not be null"));
        return ability != null && isRestrictionSatisfied(player(), ability);
    }

    /**
     * Read-only frontend query: legal target groups (each a list of entity IDs) for a player Active ability.
     */
    public List<List<Integer>> playerTargetOptions(String abilityId) {
        Ability ability = player().findActiveAbility(Objects.requireNonNull(abilityId, "abilityId must not be null"));
        return ability == null ? List.of() : List.copyOf(legalTargetOptions(player(), ability));
    }

    /**
     * Read-only frontend query: whether at least one of the ability's bonus-conditioned effects would
     * currently pass its conditions against {@code targetEntityId} (or the default target when null).
     */
    public boolean playerBonusConditionsSatisfied(String abilityId, Integer targetEntityId) {
        Ability ability = player().findActiveAbility(Objects.requireNonNull(abilityId, "abilityId must not be null"));
        if (ability == null) {
            return false;
        }
        CombatParticipant actor = player();
        CombatParticipant target = targetEntityId == null ? null : participant(targetEntityId);
        if (target == null) {
            List<Integer> defaults = resolveDefaultTargets(actor, ability);
            target = defaults.isEmpty() ? actor : participant(defaults.get(0));
        }
        ConditionEvaluationContext context = new ConditionEvaluationContext(
            actor.previousActiveAbilityId(), ability, actor, target
        );
        for (EffectInvocation invocation : ability.effects()) {
            if (invocation.hasBonusConditions() && invocation.bonusConditions().evaluate(context)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Executes one full turn for the currently active non-player actor.
     * When the actor's {@link EnemyAiProfile} is empty, uses baseline random valid-ability selection;
     * otherwise evaluates its data-driven state machine, priority/weighted rules, multi-card combos,
     * declarative {@code when} conditions, and targeting policies, then runs Turn End Sequence.
     */
    public void executeCurrentEnemyTurn() {
        if (isEnded()) {
            throw new IllegalStateException("Combat has already ended");
        }
        if (phase != CombatPhase.ENEMY_TURN || activeActorEntityId == null) {
            throw new IllegalStateException("Not currently on an enemy/AI turn (phase=" + phase + ")");
        }
        CombatParticipant actor = participant(activeActorEntityId);
        EnemyAiProfile profile = actor.aiProfile();
        if (profile.isEmpty()) {
            executeBaselineRandomEnemyTurn(actor);
        } else {
            executeProfiledEnemyTurn(actor, profile);
        }
        if (!isEnded() && activeActorEntityId != null && activeActorEntityId == actor.entityId()) {
            finishActiveTurn();
        }
    }

    private void executeBaselineRandomEnemyTurn(CombatParticipant actor) {
        int actionsExecuted = 0;
        while (canContinueAiTurn(actor, actionsExecuted)) {
            List<UsableAbilityChoice> choices = findUsableAbilities(actor);
            if (choices.isEmpty()) {
                break;
            }
            UsableAbilityChoice selected = choices.get(random.nextInt(choices.size()));
            List<Integer> chosenTargets = selected.targetOptions()
                .get(random.nextInt(selected.targetOptions().size()));
            activateAbilityWithResolvedTargets(actor, selected.ability(), chosenTargets, null);
            actionsExecuted++;
        }
    }

    private void executeProfiledEnemyTurn(CombatParticipant actor, EnemyAiProfile profile) {
        CombatParticipant.AiRuntimeState aiState = actor.aiStateInternal();
        aiState.beginTurn();
        evaluateAiTransitions(actor, profile, TransitionTrigger.TURN_START, null);

        int actionsExecuted = 0;
        while (canContinueAiTurn(actor, actionsExecuted)) {
            AiState state = profile.states().get(aiState.currentState());
            if (state == null) {
                break;
            }
            if (state.mode() == SelectionMode.RANDOM && state.rules().isEmpty()) {
                List<UsableAbilityChoice> choices = findUsableAbilities(actor);
                if (choices.isEmpty()) {
                    break;
                }
                UsableAbilityChoice selected = choices.get(random.nextInt(choices.size()));
                List<Integer> chosenTargets = selected.targetOptions()
                    .get(random.nextInt(selected.targetOptions().size()));
                activateAbilityWithResolvedTargets(actor, selected.ability(), chosenTargets, null);
                actionsExecuted++;
                evaluateAiTransitions(actor, profile, TransitionTrigger.AFTER_ACTION, selected.ability().id());
                continue;
            }

            List<CandidateAiRule> affordableCandidates = new ArrayList<>();
            boolean shouldReserveQi = false;

            for (int ruleIndex = 0; ruleIndex < state.rules().size(); ruleIndex++) {
                AiRule rule = state.rules().get(ruleIndex);
                String ruleKey = aiState.currentState() + "#" + ruleIndex;
                if (!isRuleUsageAllowed(aiState, ruleKey, rule)) {
                    continue;
                }
                if (!matchesActorAndBattlefieldConditions(actor, aiState, rule.when())) {
                    continue;
                }

                List<Ability> stepAbilities = resolveRuleAbilities(actor, rule);
                if (stepAbilities == null) {
                    continue;
                }
                Ability firstStep = stepAbilities.get(0);
                if (!isRestrictionSatisfied(actor, firstStep)) {
                    continue;
                }

                List<List<Integer>> firstStepTargets = legalTargetOptions(actor, firstStep);
                if (firstStepTargets.isEmpty()) {
                    continue;
                }
                List<List<Integer>> filteredFirstTargets = filterTargetOptionsForRule(
                    actor, stepAbilities, firstStepTargets, rule.when()
                );
                if (filteredFirstTargets.isEmpty()) {
                    continue;
                }

                List<Map<Element, Integer>> plannedPayments = resolveRulePayments(actor, rule, stepAbilities);
                if (plannedPayments == null) {
                    if (state.mode() == SelectionMode.PRIORITY && rule.reserveQi()) {
                        shouldReserveQi = true;
                        break;
                    }
                    continue;
                }

                affordableCandidates.add(new CandidateAiRule(
                    ruleKey,
                    rule,
                    stepAbilities,
                    filteredFirstTargets,
                    plannedPayments
                ));
                if (state.mode() == SelectionMode.PRIORITY) {
                    break;
                }
            }

            if (shouldReserveQi || affordableCandidates.isEmpty()) {
                break;
            }

            CandidateAiRule chosen = selectCandidateRule(state.mode(), affordableCandidates);
            aiState.recordRuleExecution(chosen.ruleKey());

            List<Integer> firstTargets = selectTargetOption(actor, chosen.firstStepTargetOptions(), chosen.rule().targetPolicy());
            Integer preferredSingleTargetId = firstTargets.size() == 1 ? firstTargets.get(0) : null;

            for (int stepIdx = 0; stepIdx < chosen.stepAbilities().size(); stepIdx++) {
                if (!canContinueAiTurn(actor, actionsExecuted)) {
                    break;
                }
                Ability stepAbility = chosen.stepAbilities().get(stepIdx);
                List<Integer> stepTargets;
                if (stepIdx == 0) {
                    stepTargets = firstTargets;
                } else {
                    if (!isRestrictionSatisfied(actor, stepAbility) || !actor.qiPool().canAfford(stepAbility.cost())) {
                        break;
                    }
                    List<List<Integer>> options = legalTargetOptions(actor, stepAbility);
                    if (options.isEmpty()) {
                        break;
                    }
                    stepTargets = selectComboStepTarget(actor, options, preferredSingleTargetId, chosen.rule().targetPolicy());
                    if (preferredSingleTargetId == null && stepTargets.size() == 1 && stepTargets.get(0) != actor.entityId()) {
                        preferredSingleTargetId = stepTargets.get(0);
                    }
                }

                Map<Element, Integer> payment = null;
                if (stepIdx < chosen.plannedPayments().size()) {
                    Map<Element, Integer> planned = chosen.plannedPayments().get(stepIdx);
                    if (actor.qiPool().isValidPayment(stepAbility.cost(), planned)) {
                        payment = planned;
                    }
                }

                String stateBefore = aiState.currentState();
                activateAbilityWithResolvedTargets(actor, stepAbility, stepTargets, payment);
                actionsExecuted++;
                evaluateAiTransitions(actor, profile, TransitionTrigger.AFTER_ACTION, stepAbility.id());
                if (!Objects.equals(stateBefore, aiState.currentState())) {
                    break;
                }
            }
        }

        if (!isEnded() && activeActorEntityId != null && activeActorEntityId == actor.entityId() && actor.isAlive()) {
            evaluateAiTransitions(actor, profile, TransitionTrigger.TURN_END, null);
        }
    }

    private boolean canContinueAiTurn(CombatParticipant actor, int actionsExecuted) {
        return !isEnded()
            && activeActorEntityId != null
            && activeActorEntityId == actor.entityId()
            && actor.isAlive()
            && actionsExecuted < MAX_ENEMY_ACTIONS_PER_TURN;
    }

    private boolean isRuleUsageAllowed(CombatParticipant.AiRuntimeState aiState, String ruleKey, AiRule rule) {
        AiCondition when = rule.when();
        if (when.maxUsesPerTurn() != null && aiState.usesThisTurn(ruleKey) >= when.maxUsesPerTurn()) {
            return false;
        }
        if (when.maxUsesPerCombat() != null && aiState.usesThisCombat(ruleKey) >= when.maxUsesPerCombat()) {
            return false;
        }
        if (when.cooldownTurns() != null) {
            Integer lastUsed = aiState.lastUsedTurn(ruleKey);
            if (lastUsed != null && (aiState.actorTurnCount() - lastUsed) < when.cooldownTurns()) {
                return false;
            }
        }
        if (rule.maxConsecutive() != null && aiState.consecutiveCount(ruleKey) >= rule.maxConsecutive()) {
            return false;
        }
        return true;
    }

    private boolean matchesActorAndBattlefieldConditions(
        CombatParticipant actor,
        CombatParticipant.AiRuntimeState aiState,
        AiCondition when
    ) {
        double hpPercent = (actor.currentHp() * 100.0) / actor.maxHp();
        if (when.selfHpPercentBelow() != null && !(hpPercent < when.selfHpPercentBelow())) {
            return false;
        }
        if (when.selfHpPercentAbove() != null && !(hpPercent > when.selfHpPercentAbove())) {
            return false;
        }
        if (when.selfHasStatus() != null && !hasStatusCondition(actor, when.selfHasStatus())) {
            return false;
        }
        if (when.selfMissingStatus() != null && hasStatusStacks(actor, when.selfMissingStatus(), 1)) {
            return false;
        }
        if (when.selfHasNegativeStatus() != null) {
            boolean hasNeg = !actor.statusesByPolarity(StatusPolarity.NEGATIVE).isEmpty();
            if (hasNeg != when.selfHasNegativeStatus()) {
                return false;
            }
        }
        if (when.selfBlockBelow() != null && !(actor.block() < when.selfBlockBelow())) {
            return false;
        }
        if (when.turnAtLeast() != null && aiState.actorTurnCount() < when.turnAtLeast()) {
            return false;
        }
        if (when.turnMultipleOf() != null && (aiState.actorTurnCount() % when.turnMultipleOf()) != 0) {
            return false;
        }
        if (when.livingAlliesAtLeast() != null || when.livingAlliesBelow() != null) {
            int otherAllies = 0;
            for (int allyId : aliveIdsOnSide(actor.side())) {
                if (allyId != actor.entityId()) {
                    otherAllies++;
                }
            }
            if (when.livingAlliesAtLeast() != null && otherAllies < when.livingAlliesAtLeast()) {
                return false;
            }
            if (when.livingAlliesBelow() != null && otherAllies >= when.livingAlliesBelow()) {
                return false;
            }
        }
        return true;
    }

    private List<Ability> resolveRuleAbilities(CombatParticipant actor, AiRule rule) {
        List<Ability> resolved = new ArrayList<>(rule.abilities().size());
        for (String abilityId : rule.abilities()) {
            Ability ability = actor.findActiveAbility(abilityId);
            if (ability == null || ability.type() != AbilityType.ACTIVE) {
                return null;
            }
            resolved.add(ability);
        }
        return resolved;
    }

    private List<List<Integer>> filterTargetOptionsForRule(
        CombatParticipant actor,
        List<Ability> stepAbilities,
        List<List<Integer>> firstStepOptions,
        AiCondition when
    ) {
        if (!when.hasTargetPredicates()) {
            return firstStepOptions;
        }
        // If step 0 is SELF-only in a combo, validate target predicates against the first non-self step's options.
        Ability firstStep = stepAbilities.get(0);
        boolean firstIsSelfOnly = firstStep.targetingRules().size() == 1
            && firstStep.targetingRules().contains(TargetingRule.SELF);
        if (firstIsSelfOnly && stepAbilities.size() > 1) {
            for (int i = 1; i < stepAbilities.size(); i++) {
                List<List<Integer>> laterOptions = legalTargetOptions(actor, stepAbilities.get(i));
                for (List<Integer> option : laterOptions) {
                    if (optionMatchesTargetCondition(option, when)) {
                        return firstStepOptions;
                    }
                }
            }
            return List.of();
        }
        List<List<Integer>> filtered = new ArrayList<>();
        for (List<Integer> option : firstStepOptions) {
            if (optionMatchesTargetCondition(option, when)) {
                filtered.add(option);
            }
        }
        return filtered;
    }

    private boolean optionMatchesTargetCondition(List<Integer> targetIds, AiCondition when) {
        for (int targetId : targetIds) {
            CombatParticipant target = participant(targetId);
            if (target != null && target.isAlive() && participantMatchesTargetCondition(target, when)) {
                return true;
            }
        }
        return false;
    }

    private boolean participantMatchesTargetCondition(CombatParticipant target, AiCondition when) {
        if (when.targetHpPercentBelow() != null) {
            double hpPercent = (target.currentHp() * 100.0) / target.maxHp();
            if (!(hpPercent < when.targetHpPercentBelow())) {
                return false;
            }
        }
        if (when.targetHasStatus() != null && !hasStatusCondition(target, when.targetHasStatus())) {
            return false;
        }
        if (when.targetMissingStatus() != null && hasStatusStacks(target, when.targetMissingStatus(), 1)) {
            return false;
        }
        if (when.targetHasBlock() != null) {
            boolean hasBlock = target.block() > 0;
            if (hasBlock != when.targetHasBlock()) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasStatusCondition(CombatParticipant participant, StatusCondition condition) {
        return hasStatusStacks(participant, condition.statusId(), condition.minStacks());
    }

    private static boolean hasStatusStacks(CombatParticipant participant, String statusId, int minStacks) {
        ActiveStatus status = participant.status(statusId);
        return status != null && status.stacks() >= minStacks;
    }

    private List<Map<Element, Integer>> resolveRulePayments(
        CombatParticipant actor,
        AiRule rule,
        List<Ability> stepAbilities
    ) {
        if (!rule.isCombo() || !rule.requireFullQiUpfront()) {
            Optional<Map<Element, Integer>> firstPayment = actor.qiPool().findValidPayment(stepAbilities.get(0).cost());
            return firstPayment.map(List::of).orElse(null);
        }
        List<List<QiCostTerm>> stepCosts = new ArrayList<>(stepAbilities.size());
        for (Ability ability : stepAbilities) {
            stepCosts.add(ability.cost());
        }
        return actor.qiPool().findSequencePayments(stepCosts).orElse(null);
    }

    private CandidateAiRule selectCandidateRule(SelectionMode mode, List<CandidateAiRule> candidates) {
        if (mode == SelectionMode.PRIORITY || candidates.size() == 1) {
            return candidates.get(0);
        }
        if (mode == SelectionMode.RANDOM) {
            return candidates.get(random.nextInt(candidates.size()));
        }
        long totalWeight = 0;
        for (CandidateAiRule candidate : candidates) {
            totalWeight += candidate.rule().weight();
        }
        long roll = random.nextLong(totalWeight);
        long cumulative = 0;
        for (CandidateAiRule candidate : candidates) {
            cumulative += candidate.rule().weight();
            if (roll < cumulative) {
                return candidate;
            }
        }
        return candidates.get(candidates.size() - 1);
    }

    private List<Integer> selectComboStepTarget(
        CombatParticipant actor,
        List<List<Integer>> options,
        Integer preferredSingleTargetId,
        TargetPolicy policy
    ) {
        if (preferredSingleTargetId != null) {
            for (List<Integer> option : options) {
                if (option.size() == 1 && option.get(0).equals(preferredSingleTargetId)) {
                    return option;
                }
            }
        }
        return selectTargetOption(actor, options, policy);
    }

    private List<Integer> selectTargetOption(
        CombatParticipant actor,
        List<List<Integer>> options,
        TargetPolicy policy
    ) {
        if (options.size() == 1) {
            return options.get(0);
        }
        return switch (policy) {
            case RANDOM -> options.get(random.nextInt(options.size()));
            case PLAYER -> {
                for (List<Integer> option : options) {
                    if (option.contains(0)) {
                        yield option;
                    }
                }
                yield options.get(random.nextInt(options.size()));
            }
            case SELF -> {
                for (List<Integer> option : options) {
                    if (option.size() == 1 && option.get(0) == actor.entityId()) {
                        yield option;
                    }
                }
                yield options.get(random.nextInt(options.size()));
            }
            case LOWEST_HP -> {
                List<Integer> best = options.get(0);
                int bestHp = minHpOfOption(best);
                for (int i = 1; i < options.size(); i++) {
                    List<Integer> candidate = options.get(i);
                    int hp = minHpOfOption(candidate);
                    if (hp < bestHp) {
                        bestHp = hp;
                        best = candidate;
                    }
                }
                yield best;
            }
            case HIGHEST_HP -> {
                List<Integer> best = options.get(0);
                int bestHp = maxHpOfOption(best);
                for (int i = 1; i < options.size(); i++) {
                    List<Integer> candidate = options.get(i);
                    int hp = maxHpOfOption(candidate);
                    if (hp > bestHp) {
                        bestHp = hp;
                        best = candidate;
                    }
                }
                yield best;
            }
        };
    }

    private int minHpOfOption(List<Integer> option) {
        int min = Integer.MAX_VALUE;
        for (int id : option) {
            CombatParticipant p = participant(id);
            if (p != null && p.currentHp() < min) {
                min = p.currentHp();
            }
        }
        return min;
    }

    private int maxHpOfOption(List<Integer> option) {
        int max = Integer.MIN_VALUE;
        for (int id : option) {
            CombatParticipant p = participant(id);
            if (p != null && p.currentHp() > max) {
                max = p.currentHp();
            }
        }
        return max;
    }

    private void evaluateAiTransitions(
        CombatParticipant actor,
        EnemyAiProfile profile,
        TransitionTrigger trigger,
        String executedAbilityId
    ) {
        CombatParticipant.AiRuntimeState aiState = actor.aiStateInternal();
        AiState state = profile.states().get(aiState.currentState());
        if (state == null || state.transitions().isEmpty()) {
            return;
        }
        for (AiTransition transition : state.transitions()) {
            if (transition.trigger() != trigger) {
                continue;
            }
            if (transition.afterAbility() != null && !transition.afterAbility().equals(executedAbilityId)) {
                continue;
            }
            if (!matchesActorAndBattlefieldConditions(actor, aiState, transition.when())) {
                continue;
            }
            if (transition.when().hasTargetPredicates()) {
                boolean anyOpponentMatches = false;
                for (int oppId : aliveIdsOnSide(oppositeSide(actor.side()))) {
                    CombatParticipant opp = participant(oppId);
                    if (opp != null && participantMatchesTargetCondition(opp, transition.when())) {
                        anyOpponentMatches = true;
                        break;
                    }
                }
                if (!anyOpponentMatches) {
                    continue;
                }
            }
            aiState.setCurrentState(transition.toState());
            return;
        }
    }

    private record CandidateAiRule(
        String ruleKey,
        AiRule rule,
        List<Ability> stepAbilities,
        List<List<Integer>> firstStepTargetOptions,
        List<Map<Element, Integer>> plannedPayments
    ) {}

    /**
     * Convenience helper that executes consecutive enemy/AI turns until it is the player's turn
     * or combat ends.
     */
    public void runEnemyTurnsUntilPlayerTurnOrEnd() {
        while (!isEnded() && phase == CombatPhase.ENEMY_TURN) {
            executeCurrentEnemyTurn();
        }
    }

    /**
     * Summons a new participant mid-combat with a monotonically increasing runtime entityId,
     * keeping slot separate from entityId.
     */
    public CombatParticipant summonParticipant(CombatSide side, int slot, EnemyTemplate template) {
        Objects.requireNonNull(side, "side must not be null");
        Objects.requireNonNull(template, "template must not be null");
        if (slot < 1) {
            throw new IllegalArgumentException("slot must be >= 1");
        }
        boolean slotOccupiedByLiving = participantsById.values().stream()
            .anyMatch(p -> p.isAlive() && p.side() == side && p.slot() == slot);
        if (slotOccupiedByLiving) {
            throw new IllegalStateException(
                "Slot " + slot + " on " + side + " is already occupied by a living participant"
            );
        }
        if (side == CombatSide.ENEMY_SIDE) {
            long aliveEnemies = participantsById.values().stream()
                .filter(p -> p.isAlive() && p.side() == CombatSide.ENEMY_SIDE)
                .count();
            if (aliveEnemies >= config.maxEnemiesPerCombat()) {
                throw new IllegalStateException(
                    "Cannot summon enemy: alive enemies already at max_enemies_per_combat ("
                        + config.maxEnemiesPerCombat() + ")"
                );
            }
        }
        int assignedEntityId = nextEntityId++;
        CombatParticipant summoned = new CombatParticipant(
            assignedEntityId,
            slot,
            side,
            false,
            template.name(),
            template.enemyId(),
            template.maxHp(),
            template.maxHp(),
            template.speed(),
            template.spiritRoots(),
            template.baseQiDrawCount(),
            config.maxQiPerElement(),
            template.activeAbilities(),
            template.passiveAbilities(),
            template.ai()
        );
        participantsById.put(assignedEntityId, summoned);
        currentThreshold = scheduler.calculateThreshold(allParticipantsList());
        emit(new CombatPresentationEvent.ParticipantSummoned(assignedEntityId, slot, side, template.name()));
        activatePassives(summoned);
        return summoned;
    }

    // -------------------------------------------------------------------------
    // Turn Lifecycle (Action Value Scheduler + Strict Turn Start / Turn End)
    // -------------------------------------------------------------------------

    private void advanceToNextTurn() {
        while (!isEnded()) {
            ActionValueScheduler.ScheduleResult step = scheduler.nextActor(allParticipantsList());
            currentThreshold = step.threshold();
            if (step.allZeroSpeedDefeat()) {
                endCombat(CombatOutcome.DEFEAT, "all active participants have speed <= 0");
                return;
            }
            if (step.ticksAdvanced() > 0) {
                Map<Integer, Double> gauges = new LinkedHashMap<>();
                for (CombatParticipant p : participantsById.values()) {
                    if (p.isAlive()) {
                        gauges.put(p.entityId(), p.accumulatedSpeed());
                    }
                }
                emit(new CombatPresentationEvent.TimeGaugeAdvanced(step.ticksAdvanced(), step.threshold(), gauges));
            }

            CombatParticipant actor = step.actor();
            turnNumber++;
            activeActorEntityId = actor.entityId();
            actor.resetTurnUsage();
            emit(new CombatPresentationEvent.TurnStarted(turnNumber, actor.entityId()));

            executeTurnStartSequence(actor);
            if (isEnded()) {
                return;
            }
            if (!actor.isAlive()) {
                // Participant died during turn start upkeep: abort remaining steps and advance scheduler.
                activeActorEntityId = null;
                continue;
            }

            phase = actor.isPlayer() ? CombatPhase.AWAITING_PLAYER_ACTION : CombatPhase.ENEMY_TURN;
            return;
        }
    }

    /**
     * Strict Turn Start Sequence (spec 4.4.3):
     * 1. Trigger positive Status Effects (chronological order of application).
     * 2. Trigger negative Status Effects (chronological order of application).
     * 3. Halve current Block (unless modified by active lingering effect).
     * 4. Draw Qi based on Spirit Weighting.
     * 5. Trigger ON_TURN_START Lingering Effects.
     * Abort immediately if participant is defeated mid-sequence.
     */
    private void executeTurnStartSequence(CombatParticipant actor) {
        runDiscreteAction(() -> {
            // 1. Positive Status Effects
            triggerStatusesOfPolarity(actor, StatusPolarity.POSITIVE);
            if (isEnded() || !actor.isAlive()) {
                return;
            }

            // 2. Negative Status Effects
            triggerStatusesOfPolarity(actor, StatusPolarity.NEGATIVE);
            if (isEnded() || !actor.isAlive()) {
                return;
            }

            // 3. Decay Block above current HP (default: excess halves, unless overridden by active lingering effect)
            int currentHp = actor.currentHp();
            if (actor.block() > currentHp) {
                double multiplier = resolveBlockDecayMultiplier(actor);
                int before = actor.block();
                int excess = before - currentHp;
                int after = currentHp + Math.max(0, (int) Math.floor(excess * multiplier));
                if (after != before) {
                    actor.setBlock(after);
                    emit(new CombatPresentationEvent.BlockHalved(actor.entityId(), before, after));
                    if (before > after) {
                        dispatchEvent(CombatEvents.ON_BLOCK_LOST, new BlockLostPayload(actor.entityId(), before - after));
                    }
                }
            }
            if (isEnded() || !actor.isAlive()) {
                return;
            }

            // 4. Draw Qi based on Spirit Weighting
            int drawCount = resolveQiDrawCount(actor);
            if (drawCount > 0) {
                drawQiInternal(actor, drawCount);
            }
            if (isEnded() || !actor.isAlive()) {
                return;
            }

            // 5. Trigger ON_TURN_START Lingering Effects
            dispatchEvent(CombatEvents.ON_TURN_START, new TurnPayload(actor.entityId()));
            applyTurnHybridStackLoss(actor, HybridStackLossKind.TURN_START);
            checkCombatOutcome();
        });
    }

    private void triggerStatusesOfPolarity(CombatParticipant actor, StatusPolarity polarity) {
        List<ActiveStatus> snapshotList = actor.statusesByPolarity(polarity);
        for (ActiveStatus status : snapshotList) {
            if (isEnded() || !actor.isAlive()) {
                return;
            }
            ActiveStatus live = actor.status(status.statusId());
            if (live == null || live.stacks() <= 0) {
                continue;
            }
            CombatStatusEffect def = resolveStatusEffect(live.statusId());
            emit(new CombatPresentationEvent.StatusTriggered(
                actor.entityId(), live.statusId(), live.polarity(), live.stacks()
            ));
            if (def != null) {
                int stacksBeforeTrigger = live.stacks();
                def.onTurnStart(new StatusContextImpl(actor.entityId(), live.statusId(), stacksBeforeTrigger));
                if (isEnded() || !actor.isAlive()) {
                    return;
                }
                // Status duration decreases after its trigger.
                int decay = def.turnStartStackDecay(live.stacks());
                if (decay > 0) {
                    decayStatusStacks(actor, live, decay);
                }
            }
        }
    }

    /**
     * Strict Turn End Sequence (spec 4.4.4):
     * 1. Discard unspent Qi (except elements preserved by active lingering effects).
     * 2. Decay turn-end Status Effect stacks (e.g., Vulnerable -1 stack).
     * 3. Trigger ON_TURN_END Lingering Effects and update their turn durations.
     * 4. Return control to Action Value scheduler.
     */
    private void finishActiveTurn() {
        CombatParticipant actor = participant(activeActorEntityId);
        int endingTurnNumber = turnNumber;
        runDiscreteAction(() -> {
            if (actor != null && actor.isAlive()) {
                // 1. Discard unspent Qi except preserved elements
                Set<Element> preserved = resolvePreservedQiElements(actor);
                Map<Element, Integer> discarded = actor.qiPool().discardExcept(preserved);
                if (!discarded.isEmpty()) {
                    emit(new CombatPresentationEvent.QiDiscarded(actor.entityId(), discarded));
                }

                // 2. Decay turn-end Status Effect stacks
                for (ActiveStatus status : List.copyOf(actor.statusesInternal().values())) {
                    CombatStatusEffect def = resolveStatusEffect(status.statusId());
                    if (def != null) {
                        int decay = def.turnEndStackDecay(status.stacks());
                        if (decay > 0) {
                            decayStatusStacks(actor, status, decay);
                        }
                    }
                }

                // 3. Trigger ON_TURN_END Lingering Effects
                dispatchEvent(CombatEvents.ON_TURN_END, new TurnPayload(actor.entityId()));
                applyTurnHybridStackLoss(actor, HybridStackLossKind.TURN_END);

                // Update turn-based lingering effects on actor AFTER turn-end triggers
                for (ActiveLingeringEffect effect : List.copyOf(actor.lingeringEffectsInternal())) {
                    if (effect.remainingTurns() != null) {
                        effect.decrementTurn();
                        if (effect.isExpired()) {
                            expireLingeringEffect(actor, effect);
                        }
                    }
                }
            }
            checkCombatOutcome();
        });

        if (!isEnded()) {
            emit(new CombatPresentationEvent.TurnEnded(endingTurnNumber, actor.entityId()));
        }
        activeActorEntityId = null;

        // 4. Return control to Action Value scheduler
        if (!isEnded()) {
            advanceToNextTurn();
        }
    }

    // -------------------------------------------------------------------------
    // Ability Activation & Targeting Rules
    // -------------------------------------------------------------------------

    private void activatePassives(CombatParticipant participant) {
        for (Ability passive : participant.passiveAbilities()) {
            if (isEnded() || !participant.isAlive()) {
                return;
            }
            if (passive.type() != AbilityType.PASSIVE) {
                continue;
            }
            List<Integer> targets = resolveDefaultTargets(participant, passive);
            runDiscreteAction(() -> {
                emit(new CombatPresentationEvent.AbilityActivated(
                    participant.entityId(), passive.id(), passive.name(), targets, Map.of()
                ));
                dispatchEvent(
                    CombatEvents.ON_ABILITY_ACTIVATED,
                    new AbilityActivatedPayload(participant.entityId(), passive, targets)
                );
                resolveAbilityEffects(participant, passive, targets);
                checkCombatOutcome();
            });
        }
    }

    private void activateAbility(
        CombatParticipant actor,
        Ability ability,
        Integer targetEntityId,
        Map<Element, Integer> chosenQiPayment
    ) {
        if (ability.type() != AbilityType.ACTIVE) {
            throw new IllegalArgumentException("Only ACTIVE abilities can be manually activated: " + ability.id());
        }
        checkAbilityRestriction(actor, ability);
        List<Integer> targets = resolveTargets(actor, ability, targetEntityId);
        activateAbilityWithResolvedTargets(actor, ability, targets, chosenQiPayment);
    }

    private void activateAbilityWithResolvedTargets(
        CombatParticipant actor,
        Ability ability,
        List<Integer> targets,
        Map<Element, Integer> chosenQiPayment
    ) {
        if (!actor.qiPool().canAfford(ability.cost())) {
            throw new IllegalStateException("Participant " + actor.entityId() + " cannot afford ability " + ability.id());
        }
        Map<Element, Integer> spent = actor.qiPool().spend(ability.cost(), chosenQiPayment);
        actor.recordAbilityUse(ability.id());

        runDiscreteAction(() -> {
            emit(new CombatPresentationEvent.AbilityActivated(
                actor.entityId(), ability.id(), ability.name(), targets, spent
            ));
            dispatchEvent(
                CombatEvents.ON_ABILITY_ACTIVATED,
                new AbilityActivatedPayload(actor.entityId(), ability, targets)
            );
            if (!isEnded() && actor.isAlive()) {
                resolveAbilityEffects(actor, ability, targets);
            }
            checkCombatOutcome();
        });
        actor.setPreviousActiveAbilityId(ability.id());
    }

    private void resolveAbilityEffects(
        CombatParticipant actor, Ability ability, List<Integer> targets
    ) {
        AbilityExecution execution = new AbilityExecution(actor.entityId(), ability);
        abilityExecutionStack.push(execution);
        try {
            executeEffectInvocations(actor, ability.effects(), targets);
        } finally {
            abilityExecutionStack.pop();
        }
        if (!isEnded()) {
            dispatchEvent(CombatEvents.ON_ABILITY_RESOLVED,
                new AbilityResolvedPayload(actor.entityId(), ability, execution.performedAttack, execution.attackEffectStacks));
        }
    }

    private void executeEffectInvocations(
        CombatParticipant actor, List<EffectInvocation> effects, List<Integer> targets
    ) {
        Ability currentAbility = abilityExecutionStack.isEmpty() ? null : abilityExecutionStack.peek().ability;
        for (EffectInvocation invocation : effects) {
            if (isEnded()) {
                return;
            }
            String effectId = invocation.effectId();
            List<Integer> effectTargets = invocation.targeting() == null ? targets : switch (invocation.targeting()) {
                case SELF -> List.of(actor.entityId());
                case ALL_ENEMIES -> aliveIdsOnSide(oppositeSide(actor.side()));
                case ALL_ALLIES -> aliveIdsOnSide(actor.side());
            };
            CombatParticipant conditionTarget = resolveConditionTarget(actor, targets, effectTargets);
            if (invocation.hasBonusConditions()
                && !invocation.bonusConditions().evaluate(new ConditionEvaluationContext(
                    actor.previousActiveAbilityId(),
                    currentAbility,
                    actor,
                    conditionTarget
                ))) {
                continue;
            }
            if (invocation.targeting() != null && effectTargets.isEmpty()) {
                continue;
            }
            if (EngineContracts.HYBRID_LINGERING_EFFECT_ID.equals(effectId)) {
                for (int targetId : effectTargets) {
                    applyHybridLingeringEffectInternal(targetId, invocation.hybridLingering());
                }
                continue;
            }
            AbilityEffectDefinition def = registries.ability().find(effectId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown registered ability effect ID: " + effectId));
            if (def instanceof CombatImmediateEffect immediate) {
                immediate.execute(new EffectContextImpl(actor.entityId(), effectTargets, targets, invocation.params(), null));
            } else if (def instanceof CombatLingeringEffect) {
                Object stacksParam = invocation.params().get("stacks");
                int stacks = stacksParam instanceof Number n ? n.intValue() : 1;
                for (int targetId : effectTargets) {
                    applyLingeringEffectInternal(targetId, effectId, stacks);
                }
            } else {
                throw new IllegalStateException(
                    "Registered effect '" + effectId + "' does not implement CombatImmediateEffect or CombatLingeringEffect"
                );
            }
        }
    }

    private CombatParticipant resolveConditionTarget(
        CombatParticipant actor,
        List<Integer> cardTargets,
        List<Integer> effectTargets
    ) {
        if (cardTargets != null) {
            for (int id : cardTargets) {
                if (id != actor.entityId()) {
                    CombatParticipant p = participant(id);
                    if (p != null) {
                        return p;
                    }
                }
            }
        }
        if (effectTargets != null && !effectTargets.isEmpty()) {
            return participant(effectTargets.getFirst());
        }
        if (cardTargets != null && !cardTargets.isEmpty()) {
            return participant(cardTargets.getFirst());
        }
        return null;
    }

    private void checkAbilityRestriction(CombatParticipant actor, Ability ability) {
        for (UseCondition condition : ability.useConditions()) {
            switch (condition) {
                case ONCE_PER_TURN -> {
                    if (actor.abilityUsesThisTurn(ability.id()) >= 1) {
                        throw new IllegalStateException("Ability is limited to once per turn: " + ability.id());
                    }
                }
                case ONCE_PER_COMBAT -> {
                    if (actor.abilityUsesThisCombat(ability.id()) >= 1) {
                        throw new IllegalStateException("Ability is limited to once per combat: " + ability.id());
                    }
                }
                case FIRST_ACTION_ONLY -> {
                    if (actor.actionsTakenThisTurn() > 0) {
                        throw new IllegalStateException("Ability can only be used as the first action of the turn: " + ability.id());
                    }
                }
            }
        }
        ActivationRestriction restriction = abilityRestrictions.getOrDefault(ability.id(), ActivationRestriction.NONE);
        switch (restriction) {
            case NONE -> {}
            case ONCE_PER_TURN -> {
                if (actor.abilityUsesThisTurn(ability.id()) >= 1) {
                    throw new IllegalStateException("Ability is limited to once per turn: " + ability.id());
                }
            }
            case ONCE_PER_COMBAT -> {
                if (actor.abilityUsesThisCombat(ability.id()) >= 1) {
                    throw new IllegalStateException("Ability is limited to once per combat: " + ability.id());
                }
            }
            case FIRST_ACTION_ONLY -> {
                if (actor.actionsTakenThisTurn() > 0) {
                    throw new IllegalStateException("Ability can only be used as the first action of the turn: " + ability.id());
                }
            }
        }
    }

    private boolean isRestrictionSatisfied(CombatParticipant actor, Ability ability) {
        for (UseCondition condition : ability.useConditions()) {
            boolean satisfied = switch (condition) {
                case ONCE_PER_TURN -> actor.abilityUsesThisTurn(ability.id()) < 1;
                case ONCE_PER_COMBAT -> actor.abilityUsesThisCombat(ability.id()) < 1;
                case FIRST_ACTION_ONLY -> actor.actionsTakenThisTurn() == 0;
            };
            if (!satisfied) {
                return false;
            }
        }
        ActivationRestriction restriction = abilityRestrictions.getOrDefault(ability.id(), ActivationRestriction.NONE);
        return switch (restriction) {
            case NONE -> true;
            case ONCE_PER_TURN -> actor.abilityUsesThisTurn(ability.id()) < 1;
            case ONCE_PER_COMBAT -> actor.abilityUsesThisCombat(ability.id()) < 1;
            case FIRST_ACTION_ONLY -> actor.actionsTakenThisTurn() == 0;
        };
    }

    /**
     * Validates and resolves target entity IDs according to the five defined targeting rules:
     * SELF, TARGET_ENEMY, TARGET_ALLY, ALL_ENEMIES, ALL_ALLIES.
     */
    public List<Integer> resolveTargets(CombatParticipant actor, Ability ability, Integer requestedTargetId) {
        Set<TargetingRule> rules = ability.targetingRules();
        if (requestedTargetId != null) {
            CombatParticipant target = participant(requestedTargetId);
            if (target == null || !target.isAlive()) {
                throw new IllegalArgumentException("Target entity is not alive or does not exist: " + requestedTargetId);
            }
            if (rules.contains(TargetingRule.SELF) && target.entityId() == actor.entityId()) {
                return List.of(actor.entityId());
            }
            if (rules.contains(TargetingRule.TARGET_ENEMY) && target.side() != actor.side()) {
                return List.of(target.entityId());
            }
            if (rules.contains(TargetingRule.TARGET_ALLY)
                && target.side() == actor.side()
                && target.entityId() != actor.entityId()
            ) {
                return List.of(target.entityId());
            }
            if (rules.contains(TargetingRule.ALL_ENEMIES) && target.side() != actor.side()) {
                return aliveIdsOnSide(oppositeSide(actor.side()));
            }
            if (rules.contains(TargetingRule.ALL_ALLIES) && target.side() == actor.side()) {
                return aliveIdsOnSide(actor.side());
            }
            throw new IllegalArgumentException(
                "Target " + requestedTargetId + " is invalid for ability " + ability.id() + " with rules " + rules
            );
        }

        if (rules.contains(TargetingRule.ALL_ENEMIES)) {
            List<Integer> enemies = aliveIdsOnSide(oppositeSide(actor.side()));
            if (enemies.isEmpty()) {
                throw new IllegalStateException("No living enemies available for ALL_ENEMIES ability " + ability.id());
            }
            return enemies;
        }
        if (rules.contains(TargetingRule.ALL_ALLIES)) {
            List<Integer> allies = aliveIdsOnSide(actor.side());
            if (allies.isEmpty()) {
                throw new IllegalStateException("No living allies available for ALL_ALLIES ability " + ability.id());
            }
            return allies;
        }
        if (rules.contains(TargetingRule.SELF)) {
            return List.of(actor.entityId());
        }
        throw new IllegalArgumentException(
            "Explicit targetEntityId is required for ability " + ability.id() + " with targeting rules " + rules
        );
    }

    private List<Integer> resolveDefaultTargets(CombatParticipant actor, Ability ability) {
        Set<TargetingRule> rules = ability.targetingRules();
        if (rules.contains(TargetingRule.SELF)) {
            return List.of(actor.entityId());
        }
        if (rules.contains(TargetingRule.ALL_ALLIES)) {
            return aliveIdsOnSide(actor.side());
        }
        if (rules.contains(TargetingRule.ALL_ENEMIES)) {
            return aliveIdsOnSide(oppositeSide(actor.side()));
        }
        List<List<Integer>> options = legalTargetOptions(actor, ability);
        return options.isEmpty() ? List.of(actor.entityId()) : options.get(0);
    }

    private List<List<Integer>> legalTargetOptions(CombatParticipant actor, Ability ability) {
        List<List<Integer>> options = new ArrayList<>();
        Set<TargetingRule> rules = ability.targetingRules();
        if (rules.contains(TargetingRule.SELF) && actor.isAlive()) {
            options.add(List.of(actor.entityId()));
        }
        if (rules.contains(TargetingRule.TARGET_ENEMY)) {
            for (int enemyId : aliveIdsOnSide(oppositeSide(actor.side()))) {
                options.add(List.of(enemyId));
            }
        }
        if (rules.contains(TargetingRule.TARGET_ALLY)) {
            for (int allyId : aliveIdsOnSide(actor.side())) {
                if (allyId != actor.entityId()) {
                    options.add(List.of(allyId));
                }
            }
        }
        if (rules.contains(TargetingRule.ALL_ENEMIES)) {
            List<Integer> enemies = aliveIdsOnSide(oppositeSide(actor.side()));
            if (!enemies.isEmpty()) {
                options.add(enemies);
            }
        }
        if (rules.contains(TargetingRule.ALL_ALLIES)) {
            List<Integer> allies = aliveIdsOnSide(actor.side());
            if (!allies.isEmpty()) {
                options.add(allies);
            }
        }
        return options;
    }

    private List<UsableAbilityChoice> findUsableAbilities(CombatParticipant actor) {
        List<UsableAbilityChoice> choices = new ArrayList<>();
        for (Ability ability : actor.activeAbilities()) {
            if (ability.type() != AbilityType.ACTIVE) {
                continue;
            }
            if (!isRestrictionSatisfied(actor, ability)) {
                continue;
            }
            if (!actor.qiPool().canAfford(ability.cost())) {
                continue;
            }
            List<List<Integer>> targetOptions = legalTargetOptions(actor, ability);
            if (!targetOptions.isEmpty()) {
                choices.add(new UsableAbilityChoice(ability, targetOptions));
            }
        }
        return choices;
    }

    // -------------------------------------------------------------------------
    // Combat Resolution Primitives (Attack, Defend, Effect Damage, Status, Qi, Lingering)
    // -------------------------------------------------------------------------

    private double activeAbilityPotencyMultiplier(int sourceEntityId) {
        AbilityExecution execution = abilityExecutionStack.peek();
        if (execution != null && execution.actorEntityId == sourceEntityId && triggerContextStack.isEmpty()
            && execution.ability != null) {
            CombatParticipant source = participant(sourceEntityId);
            if (source != null) {
                return source.abilityPotencyMultiplier(execution.ability.id());
            }
        }
        return 1.0;
    }

    private void recordEnemyHpLoss(CombatParticipant target, int hpLost) {
        if (hpLost > 0 && target != null && target.side() == CombatSide.ENEMY_SIDE) {
            maxSingleEnemyHpLoss = Math.max(maxSingleEnemyHpLoss, hpLost);
        }
    }

    private void dealAttackDamageInternal(int sourceEntityId, int targetEntityId, double baseDamage) {
        AbilityExecution execution = abilityExecutionStack.peek();
        if (execution != null && execution.actorEntityId == sourceEntityId && triggerContextStack.isEmpty()) {
            CombatParticipant attacker = participant(sourceEntityId);
            if (!execution.performedAttack) {
                execution.performedAttack = true;
                if (attacker != null && attacker.isAlive()) {
                    attacker.recordAttackMade();
                }
            }
            if (attacker != null && attacker.isAlive()) {
                for (ActiveLingeringEffect effect : attacker.lingeringEffectsInternal()) {
                    if (!effect.isExpired()) {
                        execution.attackEffectStacks.put(effect.instanceId(), effect.stacks());
                    }
                }
            }
        }
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded()) {
            return;
        }
        double scaledBaseDamage = baseDamage * activeAbilityPotencyMultiplier(sourceEntityId);
        MutableModifierZones zones = new MutableModifierZones();
        CombatParticipant source = participant(sourceEntityId);
        Map<ActiveLingeringEffect, Integer> consumeAfterAttack = new LinkedHashMap<>();
        boolean ignoresBlock = false;
        boolean convertsToDirectHp = false;
        double blockDamageMultiplier = 1.0;
        if (source != null && source.isAlive()) {
            for (ActiveLingeringEffect effect : List.copyOf(source.lingeringEffectsInternal())) {
                CombatLingeringEffect def = resolveLingeringEffect(effect.effectId());
                if (def != null && !effect.isExpired()) {
                    def.onBeforeOutgoingAttack(source, effect.stacks(), zones, config);
                    if (def.ignoresBlockOnOutgoingAttack(source, effect.stacks())) {
                        ignoresBlock = true;
                    }
                    if (def.convertsOutgoingAttackToDirectHp(source, effect.stacks())) {
                        convertsToDirectHp = true;
                    }
                    double blockMult = def.outgoingAttackBlockDamageMultiplier(source, effect.stacks());
                    if (Double.isFinite(blockMult) && blockMult > 0.0 && blockMult != 1.0) {
                        blockDamageMultiplier *= blockMult;
                    }
                    int toConsume = def.stacksConsumedAfterOutgoingAttack(effect.stacks());
                    if (toConsume > 0) {
                        consumeAfterAttack.put(effect, Math.min(effect.stacks(), toConsume));
                    }
                }
            }
            for (ActiveStatus status : List.copyOf(source.statusesInternal().values())) {
                CombatStatusEffect def = resolveStatusEffect(status.statusId());
                if (def != null) {
                    def.onBeforeOutgoingAttack(source, status.stacks(), zones, config);
                }
            }
        }
        dispatchPerTargetCalcEvent(
            CombatEvents.ON_BEFORE_ATTACK_CALC,
            new ModifierCalcPayload(sourceEntityId, targetEntityId, scaledBaseDamage, zones)
        );
        // Apply target's incoming attack status modifiers (e.g., Vulnerable finalMult from variables.json).
        for (ActiveStatus status : List.copyOf(target.statusesInternal().values())) {
            CombatStatusEffect def = resolveStatusEffect(status.statusId());
            if (def != null) {
                def.onBeforeIncomingAttack(target, status.stacks(), zones, config);
            }
        }
        int incoming = (int) resolveModifierZones(
            zones.toModifierZones(),
            scaledBaseDamage,
            "attack(" + sourceEntityId + "->" + targetEntityId + ")"
        );
        if (convertsToDirectHp) {
            if (incoming > 0) {
                applyDirectHpChangeInternal(sourceEntityId, targetEntityId, -incoming);
            }
        } else {
            applyBlockableDamage(sourceEntityId, target, DamageKind.ATTACK, incoming, ignoresBlock, blockDamageMultiplier);
        }
        if (source != null && !consumeAfterAttack.isEmpty()) {
            for (Map.Entry<ActiveLingeringEffect, Integer> entry : consumeAfterAttack.entrySet()) {
                ActiveLingeringEffect effect = entry.getKey();
                int toConsume = entry.getValue();
                if (!effect.isExpired() && toConsume > 0) {
                    effect.addStacks(-Math.min(effect.stacks(), toConsume));
                    emit(new CombatPresentationEvent.LingeringEffectStacksChanged(
                        source.entityId(), effect.instanceId(), effect.effectId(), effect.stacks()
                    ));
                    if (effect.isExpired()) {
                        expireLingeringEffect(source, effect);
                    }
                }
            }
        }
    }

    private void grantDefendBlockInternal(int sourceEntityId, int targetEntityId, double baseBlock) {
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded()) {
            return;
        }
        double scaledBaseBlock = baseBlock * activeAbilityPotencyMultiplier(sourceEntityId);
        MutableModifierZones zones = new MutableModifierZones();
        dispatchPerTargetCalcEvent(
            CombatEvents.ON_BEFORE_DEFEND_CALC,
            new ModifierCalcPayload(sourceEntityId, targetEntityId, scaledBaseBlock, zones)
        );
        int amount = (int) resolveModifierZones(
            zones.toModifierZones(),
            scaledBaseBlock,
            "defend(" + sourceEntityId + "->" + targetEntityId + ")"
        );
        if (amount <= 0) {
            return;
        }
        target.addBlock(amount);
        emit(new CombatPresentationEvent.BlockGained(targetEntityId, amount, target.block()));
        dispatchEvent(CombatEvents.ON_BLOCK_GAINED, new BlockGainedPayload(targetEntityId, amount));
    }

    private void dealEffectDamageInternal(int sourceEntityId, int targetEntityId, double flatDamage) {
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded()) {
            return;
        }
        double scaledDamage = flatDamage * activeAbilityPotencyMultiplier(sourceEntityId);
        // Effect Damage bypasses all modifier zones and Vulnerable, but is absorbed by Block first.
        int incoming = Math.max(0, (int) Math.floor(scaledDamage));
        applyBlockableDamage(sourceEntityId, target, DamageKind.EFFECT, incoming);
    }

    private void applyBlockableDamage(int sourceEntityId, CombatParticipant target, DamageKind kind, int incoming) {
        applyBlockableDamage(sourceEntityId, target, DamageKind.EFFECT == kind ? DamageKind.EFFECT : kind, incoming, false, 1.0);
    }

    private void applyBlockableDamage(
        int sourceEntityId,
        CombatParticipant target,
        DamageKind kind,
        int incoming,
        boolean ignoresBlock,
        double blockDamageMultiplier
    ) {
        if (incoming <= 0) {
            return;
        }
        // Pre-Block event fires for positive incoming damage.
        dispatchEvent(
            CombatEvents.ON_DAMAGE_TAKEN_BLOCK,
            new DamagePayload(sourceEntityId, target.entityId(), kind, incoming)
        );

        int blocked;
        int actualBlockLost = 0;
        if (ignoresBlock) {
            blocked = 0;
        } else if (blockDamageMultiplier != 1.0) {
            int blockDamage = (int) Math.round(incoming * blockDamageMultiplier);
            int blockRemoved = Math.min(target.block(), blockDamage);
            if (blockRemoved > 0) {
                target.setBlock(target.block() - blockRemoved);
                actualBlockLost = blockRemoved;
            }
            blocked = Math.min(incoming, (int) Math.floor(blockRemoved / blockDamageMultiplier));
        } else {
            blocked = Math.min(target.block(), incoming);
            if (blocked > 0) {
                target.setBlock(target.block() - blocked);
                actualBlockLost = blocked;
            }
        }
        int hpDamage = incoming - blocked;
        int beforeHp = target.currentHp();
        if (hpDamage > 0) {
            target.setCurrentHp(beforeHp - hpDamage);
            recordEnemyHpLoss(target, beforeHp - target.currentHp());
            if ((kind == DamageKind.ATTACK || kind == DamageKind.EFFECT) && sourceEntityId >= 0) {
                CombatParticipant source = participant(sourceEntityId);
                if (source != null) {
                    source.recordDamageDealt(hpDamage);
                }
            }
        }
        emit(new CombatPresentationEvent.DamageApplied(
            sourceEntityId,
            target.entityId(),
            kind,
            incoming,
            blocked,
            hpDamage,
            target.currentHp(),
            target.block()
        ));

        if (actualBlockLost > 0) {
            dispatchEvent(CombatEvents.ON_BLOCK_LOST, new BlockLostPayload(target.entityId(), actualBlockLost));
        }
        // Post-Block event fires only if positive damage reached HP.
        if (hpDamage > 0) {
            dispatchEvent(
                CombatEvents.ON_DAMAGE_TAKEN,
                new DamagePayload(sourceEntityId, target.entityId(), kind, hpDamage)
            );
        }
        if (sourceEntityId >= 0) {
            dispatchEvent(
                CombatEvents.ON_DAMAGE_DEALT,
                new DamagePayload(sourceEntityId, target.entityId(), kind, incoming)
            );
        }
        resolveLethalIfNeeded(target, sourceEntityId, false);
    }

    private void dealStatusDamageInternal(int targetEntityId, int amount) {
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded()) {
            return;
        }
        int hpDamage = Math.max(0, amount);
        if (hpDamage <= 0) {
            return;
        }
        // Status damage bypasses Block and triggers ON_DAMAGE_TAKEN only (not ON_DAMAGE_DEALT or ON_DAMAGE_TAKEN_BLOCK).
        int beforeHp = target.currentHp();
        target.setCurrentHp(beforeHp - hpDamage);
        recordEnemyHpLoss(target, beforeHp - target.currentHp());
        emit(new CombatPresentationEvent.DamageApplied(
            -1,
            target.entityId(),
            DamageKind.STATUS,
            hpDamage,
            0,
            hpDamage,
            target.currentHp(),
            target.block()
        ));
        dispatchEvent(
            CombatEvents.ON_DAMAGE_TAKEN,
            new DamagePayload(-1, target.entityId(), DamageKind.STATUS, hpDamage)
        );
        resolveLethalIfNeeded(target, -1, false);
    }

    private void applyDirectHpChangeInternal(int sourceEntityId, int targetEntityId, int deltaHp) {
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded() || deltaHp == 0) {
            return;
        }
        if (deltaHp > 0) {
            int scaledHeal = Math.max(1, (int) Math.round(deltaHp * activeAbilityPotencyMultiplier(sourceEntityId)));
            int before = target.currentHp();
            target.setCurrentHp(before + scaledHeal);
            int healed = target.currentHp() - before;
            target.recordHealthHealed(scaledHeal);
            if (healed > 0) {
                emit(new CombatPresentationEvent.Healed(targetEntityId, healed, target.currentHp()));
            }
            dispatchEvent(
                CombatEvents.ON_HEALED,
                new HealPayload(sourceEntityId, targetEntityId, scaledHeal, healed)
            );
        } else {
            int loss = -deltaHp;
            int before = target.currentHp();
            // Direct HP loss bypasses Block.
            target.setCurrentHp(before - loss);
            recordEnemyHpLoss(target, before - target.currentHp());
            emit(new CombatPresentationEvent.DamageApplied(
                sourceEntityId,
                targetEntityId,
                DamageKind.DIRECT_HP,
                loss,
                0,
                loss,
                target.currentHp(),
                target.block()
            ));
            if (sourceEntityId >= 0) {
                dispatchEvent(
                    CombatEvents.ON_HP_DRAINED,
                    new HpDrainedPayload(sourceEntityId, targetEntityId, loss)
                );
            }
            resolveLethalIfNeeded(target, sourceEntityId, false);
        }
    }

    private void modifyMaxHpInternal(int sourceEntityId, int targetEntityId, int deltaMaxHp) {
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded() || deltaMaxHp == 0) {
            return;
        }
        int scaledDelta = deltaMaxHp > 0
            ? Math.max(1, (int) Math.round(deltaMaxHp * activeAbilityPotencyMultiplier(sourceEntityId)))
            : deltaMaxHp;
        int beforeHp = target.currentHp();
        int updatedMax = (int) Math.max(1L, Math.min(Integer.MAX_VALUE, (long) target.maxHp() + scaledDelta));
        target.setMaxHp(updatedMax);
        int hpLost = beforeHp - target.currentHp();
        if (hpLost > 0) {
            recordEnemyHpLoss(target, hpLost);
        }
    }

    private void gainPermanentMaxHpInternal(int sourceEntityId, int targetEntityId, int deltaMaxHp) {
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded() || deltaMaxHp <= 0) {
            return;
        }
        int beforeMax = target.maxHp();
        int updatedMax = (int) Math.min(Integer.MAX_VALUE, (long) beforeMax + deltaMaxHp);
        int actualGain = updatedMax - beforeMax;
        if (actualGain <= 0) {
            return;
        }
        int beforeHp = target.currentHp();
        target.setMaxHp(updatedMax);
        target.setCurrentHp((int) Math.min(updatedMax, (long) beforeHp + actualGain));
        int healed = target.currentHp() - beforeHp;
        if (healed > 0) {
            target.recordHealthHealed(healed);
            emit(new CombatPresentationEvent.Healed(targetEntityId, healed, target.currentHp()));
        }
        if (targetEntityId == player().entityId()) {
            permanentPlayerMaxHpGain = (int) Math.min(Integer.MAX_VALUE, (long) permanentPlayerMaxHpGain + actualGain);
        }
    }

    private void removeBlockInternal(int targetEntityId, Integer amountToRemove) {
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded() || target.block() <= 0) {
            return;
        }
        int removed = amountToRemove == null
            ? target.block()
            : Math.min(target.block(), Math.max(0, amountToRemove));
        if (removed <= 0) {
            return;
        }
        target.setBlock(target.block() - removed);
        dispatchEvent(CombatEvents.ON_BLOCK_LOST, new BlockLostPayload(targetEntityId, removed));
    }

    private void removeLingeringEffectInternal(int ownerEntityId, String lingeringEffectId, Integer stacksToRemove) {
        CombatParticipant owner = participant(ownerEntityId);
        if (owner == null || !owner.isAlive() || isEnded() || lingeringEffectId == null || lingeringEffectId.isBlank()) {
            return;
        }
        for (ActiveLingeringEffect effect : List.copyOf(owner.lingeringEffectsInternal())) {
            if (!effect.isExpired() && lingeringEffectId.equals(effect.effectId())) {
                int remove = stacksToRemove == null
                    ? effect.stacks()
                    : Math.min(effect.stacks(), Math.max(0, stacksToRemove));
                if (remove > 0) {
                    effect.addStacks(-remove);
                    emit(new CombatPresentationEvent.LingeringEffectStacksChanged(
                        owner.entityId(), effect.instanceId(), effect.effectId(), effect.stacks()
                    ));
                    if (effect.isExpired()) {
                        expireLingeringEffect(owner, effect);
                    }
                }
            }
        }
    }

    private void consumeQiInternal(int participantEntityId, Element element, Integer amountToConsume) {
        CombatParticipant target = participant(participantEntityId);
        if (target == null || !target.isAlive() || isEnded()) {
            return;
        }
        if (element == null) {
            target.qiPool().discardExcept(Set.of());
            return;
        }
        int current = target.qiPool().amount(element);
        if (current <= 0) {
            return;
        }
        int spend = amountToConsume == null ? current : Math.min(current, Math.max(0, amountToConsume));
        if (spend > 0) {
            target.qiPool().spend(List.of(QiCostTerm.element(element, spend)), Map.of(element, spend));
        }
    }

    private void triggerTurnEffectsInternal(int targetEntityId, String phaseName, String optionalStatusId) {
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded() || phaseName == null) {
            return;
        }
        String normalizedPhase = phaseName.trim().toUpperCase(java.util.Locale.ROOT);
        if (optionalStatusId != null && !optionalStatusId.isBlank()) {
            ActiveStatus live = target.status(optionalStatusId.trim());
            if (live == null || live.stacks() <= 0) {
                return;
            }
            CombatStatusEffect def = resolveStatusEffect(live.statusId());
            if (def == null) {
                return;
            }
            if ("TURN_START".equals(normalizedPhase)) {
                emit(new CombatPresentationEvent.StatusTriggered(
                    target.entityId(), live.statusId(), live.polarity(), live.stacks()
                ));
                int stacksBefore = live.stacks();
                def.onTurnStart(new StatusContextImpl(target.entityId(), live.statusId(), stacksBefore));
                if (!isEnded() && target.isAlive()) {
                    int decay = def.turnStartStackDecay(live.stacks());
                    if (decay > 0) {
                        decayStatusStacks(target, live, decay);
                    }
                }
            } else if ("TURN_END".equals(normalizedPhase)) {
                int decay = def.turnEndStackDecay(live.stacks());
                if (decay > 0) {
                    decayStatusStacks(target, live, decay);
                }
            } else {
                throw new IllegalArgumentException("Unsupported trigger_turn_effects phase: " + phaseName);
            }
            return;
        }

        if ("TURN_START".equals(normalizedPhase)) {
            triggerStatusesOfPolarity(target, StatusPolarity.POSITIVE);
            if (isEnded() || !target.isAlive()) {
                return;
            }
            triggerStatusesOfPolarity(target, StatusPolarity.NEGATIVE);
            if (isEnded() || !target.isAlive()) {
                return;
            }
            dispatchEvent(CombatEvents.ON_TURN_START, new TurnPayload(target.entityId()));
            applyTurnHybridStackLoss(target, HybridStackLossKind.TURN_START);
        } else if ("TURN_END".equals(normalizedPhase)) {
            for (ActiveStatus status : List.copyOf(target.statusesInternal().values())) {
                CombatStatusEffect def = resolveStatusEffect(status.statusId());
                if (def != null) {
                    int decay = def.turnEndStackDecay(status.stacks());
                    if (decay > 0) {
                        decayStatusStacks(target, status, decay);
                    }
                }
            }
            dispatchEvent(CombatEvents.ON_TURN_END, new TurnPayload(target.entityId()));
            applyTurnHybridStackLoss(target, HybridStackLossKind.TURN_END);
            for (ActiveLingeringEffect effect : List.copyOf(target.lingeringEffectsInternal())) {
                if (effect.remainingTurns() != null) {
                    effect.decrementTurn();
                    if (effect.isExpired()) {
                        expireLingeringEffect(target, effect);
                    }
                }
            }
        } else {
            throw new IllegalArgumentException("Unsupported trigger_turn_effects phase: " + phaseName);
        }
    }

    private void resolveLethalIfNeeded(CombatParticipant target, int killerEntityId, boolean bypassRevive) {
        if (!target.isAlive() || target.currentHp() > 0) {
            return;
        }
        if (!bypassRevive) {
            for (ActiveLingeringEffect effect : List.copyOf(target.lingeringEffectsInternal())) {
                CombatLingeringEffect def = resolveLingeringEffect(effect.effectId());
                if (def != null && def.canRevive(target, effect.stacks())) {
                    int restored = Math.max(1, Math.min(target.maxHp(), def.reviveHp(target, effect.stacks())));
                    target.setCurrentHp(restored);
                    effect.decrementCharge();
                    if (effect.isExpired()) {
                        expireLingeringEffect(target, effect);
                    }
                    emit(new CombatPresentationEvent.ParticipantRevived(target.entityId(), restored));
                    return;
                }
            }
        }
        target.setAlive(false);
        if (target.side() == CombatSide.ENEMY_SIDE && !abilityExecutionStack.isEmpty()) {
            AbilityExecution exec = abilityExecutionStack.peek();
            if (exec.actorEntityId == 0 && exec.ability != null) {
                abilitiesThatDefeatedEnemy.add(exec.ability.id());
            }
        }
        emit(new CombatPresentationEvent.ParticipantDefeated(target.entityId(), killerEntityId));
        ParticipantDefeatedPayload defeatedPayload = new ParticipantDefeatedPayload(target.entityId(), killerEntityId);
        dispatchEvent(CombatEvents.ON_PARTICIPANT_DEFEATED, defeatedPayload);
        dispatchEvent(CombatEvents.ON_ANY_PARTICIPANT_DEFEATED, defeatedPayload);
        currentThreshold = scheduler.calculateThreshold(allParticipantsList());
        checkCombatOutcome();
    }

    private void applyStatusInternal(int sourceEntityId, int targetEntityId, String statusId, int stacks) {
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded() || stacks <= 0) {
            return;
        }
        CombatStatusEffect def = resolveStatusEffect(statusId);
        if (def == null) {
            throw new IllegalArgumentException("Unknown or non-combat StatusEffectDefinition: " + statusId);
        }
        ActiveStatus existing = target.statusesInternal().get(statusId);
        int before = existing == null ? 0 : existing.stacks();
        int after = (int) Math.min((long) config.maxStatusStacks(), (long) before + stacks);
        int added = after - before;
        if (existing == null) {
            target.statusesInternal().put(statusId, new ActiveStatus(statusId, def.polarity(), after));
        } else {
            existing.setStacks(after);
        }
        emit(new CombatPresentationEvent.StatusApplied(
            sourceEntityId, targetEntityId, statusId, def.polarity(), added, after
        ));
        dispatchEvent(
            CombatEvents.ON_STATUS_APPLIED,
            new StatusAppliedPayload(sourceEntityId, targetEntityId, statusId, def.polarity(), added, after)
        );
    }

    private void removeStatusInternal(int targetEntityId, String statusId, Integer stacksToRemove) {
        CombatParticipant target = participant(targetEntityId);
        if (target == null || !target.isAlive() || isEnded()) {
            return;
        }
        ActiveStatus existing = target.statusesInternal().get(statusId);
        if (existing == null) {
            return;
        }
        int remove = stacksToRemove == null ? existing.stacks() : Math.min(existing.stacks(), Math.max(0, stacksToRemove));
        if (remove > 0) {
            decayStatusStacks(target, existing, remove);
        }
    }

    private void decayStatusStacks(CombatParticipant target, ActiveStatus status, int decay) {
        int removed = Math.min(status.stacks(), decay);
        int remaining = status.stacks() - removed;
        if (remaining <= 0) {
            target.statusesInternal().remove(status.statusId());
        } else {
            status.setStacks(remaining);
        }
        emit(new CombatPresentationEvent.StatusDecayed(target.entityId(), status.statusId(), removed, remaining));
    }

    private void gainQiInternal(int participantEntityId, Element element, int amount) {
        CombatParticipant target = participant(participantEntityId);
        if (target == null || !target.isAlive() || isEnded() || amount <= 0) {
            return;
        }
        QiPool.GainResult result = target.qiPool().gain(element, amount);
        emit(new CombatPresentationEvent.QiGained(
            participantEntityId, element, result.attemptedAmount(), result.actualAdded(), result.newTotal()
        ));
        // Overflow still triggers ON_QI_GAINED once with the attempted amount (spec 4.4.8).
        dispatchEvent(
            CombatEvents.ON_QI_GAINED,
            new QiGainedPayload(
                participantEntityId, element, result.attemptedAmount(), result.actualAdded(), result.newTotal()
            )
        );
    }

    private void loseQiInternal(int participantEntityId, Element element, int amount) {
        CombatParticipant target = participant(participantEntityId);
        if (target == null || !target.isAlive() || isEnded() || amount <= 0) {
            return;
        }
        if (element != null) {
            int current = target.qiPool().amount(element);
            int spend = Math.min(current, amount);
            if (spend > 0) {
                target.qiPool().spend(List.of(QiCostTerm.element(element, spend)), Map.of(element, spend));
                emit(new CombatPresentationEvent.QiDiscarded(participantEntityId, Map.of(element, spend)));
            }
            return;
        }
        EnumMap<Element, Integer> lost = new EnumMap<>(Element.class);
        for (int i = 0; i < amount; i++) {
            List<Element> available = new ArrayList<>();
            for (Element candidate : Element.values()) {
                if (target.qiPool().amount(candidate) > 0) {
                    available.add(candidate);
                }
            }
            if (available.isEmpty()) {
                break;
            }
            Element chosen = available.get(random.nextInt(available.size()));
            target.qiPool().spend(List.of(QiCostTerm.element(chosen, 1)), Map.of(chosen, 1));
            lost.merge(chosen, 1, Integer::sum);
        }
        if (!lost.isEmpty()) {
            emit(new CombatPresentationEvent.QiDiscarded(participantEntityId, lost));
        }
    }

    private void drawQiInternal(CombatParticipant target, int count) {
        if (target == null || !target.isAlive() || isEnded() || count <= 0) {
            return;
        }
        Map<Element, Integer> weightMods = resolveSpiritWeightModifiers(target);
        QiPool.DrawResult result = target.qiPool().draw(count, target.spiritRoots(), weightMods, random);
        emit(new CombatPresentationEvent.QiDrawn(target.entityId(), result.drawSequence(), result.drawnCounts()));
        dispatchEvent(
            CombatEvents.ON_QI_DRAWN,
            new QiDrawnPayload(target.entityId(), result.drawSequence(), result.drawnCounts())
        );

        // Also fire ON_QI_GAINED for drawn elements where Qi was below max_qi_per_element (actualAdded > 0).
        EnumMap<Element, Integer> actualAddedByElement = new EnumMap<>(Element.class);
        for (QiPool.GainResult gain : result.gains()) {
            if (gain.actualAdded() > 0) {
                actualAddedByElement.merge(gain.element(), gain.actualAdded(), Integer::sum);
            }
        }
        for (Map.Entry<Element, Integer> entry : actualAddedByElement.entrySet()) {
            if (isEnded() || !target.isAlive()) {
                return;
            }
            Element element = entry.getKey();
            int actualAdded = entry.getValue();
            int attempted = result.drawnCounts().getOrDefault(element, actualAdded);
            int newTotal = target.qiPool().amount(element);
            dispatchEvent(
                CombatEvents.ON_QI_GAINED,
                new QiGainedPayload(target.entityId(), element, attempted, actualAdded, newTotal)
            );
        }
    }

    private void applyLingeringEffectInternal(int ownerEntityId, String effectId, int stacks) {
        CombatParticipant owner = participant(ownerEntityId);
        if (owner == null || !owner.isAlive() || isEnded() || stacks <= 0) {
            return;
        }
        CombatLingeringEffect def = resolveLingeringEffect(effectId);
        if (def == null) {
            throw new IllegalArgumentException("Unknown or non-combat LingeringEffectDefinition: " + effectId);
        }
        // Multiple applications of the same lingering effect increase its stacks (spec 4.4.7).
        for (ActiveLingeringEffect existing : owner.lingeringEffectsInternal()) {
            if (existing.effectId().equals(effectId)) {
                existing.addStacks(stacks);
                emit(new CombatPresentationEvent.LingeringEffectApplied(
                    ownerEntityId, existing.instanceId(), effectId, existing.stacks()
                ));
                return;
            }
        }
        String instanceId = "lingering-" + (nextLingeringInstanceSeq++);
        ActiveLingeringEffect active = new ActiveLingeringEffect(
            instanceId,
            effectId,
            def.triggerEvent(),
            ownerEntityId,
            stacks,
            def.initialCharges(),
            def.initialTurns(),
            def.persistAfterCombat()
        );
        owner.lingeringEffectsInternal().add(active);
        registerLingeringHandler(owner, active, def);
        emit(new CombatPresentationEvent.LingeringEffectApplied(ownerEntityId, instanceId, effectId, active.stacks()));
    }

    private void registerLingeringHandler(
        CombatParticipant owner,
        ActiveLingeringEffect active,
        CombatLingeringEffect def
    ) {
        LingeringEffectHandler handler = new LingeringEffectHandler(
            active.instanceId(),
            payload -> !isEnded()
                && owner.isAlive()
                && !active.isExpired()
                && def.testCondition(new TriggerViewImpl(owner, active), payload),
            triggerContext -> {
                triggerContextStack.push(triggerContext);
                try {
                    emit(new CombatPresentationEvent.LingeringEffectTriggered(
                        owner.entityId(),
                        active.instanceId(),
                        active.effectId(),
                        active.triggerEvent(),
                        triggerContext.depth()
                    ));
                    def.onTrigger(
                        new TriggerContextImpl(owner, active, triggerContext.depth()),
                        triggerContext.payload()
                    );
                } finally {
                    triggerContextStack.pop();
                }
            },
            () -> {
                active.decrementCharge();
                if (active.isExpired()) {
                    expireLingeringEffect(owner, active);
                }
            }
        );
        dispatcher.register(active.triggerEvent(), handler);
    }

    private void expireLingeringEffect(CombatParticipant owner, ActiveLingeringEffect effect) {
        boolean removed = owner.lingeringEffectsInternal().remove(effect);
        dispatcher.unregister(effect.triggerEvent(), effect.instanceId());
        HybridLingeringDefinition hybrid = effect.hybridDefinition();
        if (hybrid != null && hybrid.stackLoss().kind() == HybridStackLossKind.ON_EVENT) {
            dispatcher.unregister(hybrid.stackLoss().event(), effect.instanceId() + ":loss");
        }
        if (removed) {
            emit(new CombatPresentationEvent.LingeringEffectExpired(
                owner.entityId(), effect.instanceId(), effect.effectId()
            ));
        }
    }

    private void applyHybridLingeringEffectInternal(int ownerEntityId, HybridLingeringDefinition hybrid) {
        CombatParticipant owner = participant(ownerEntityId);
        if (owner == null || !owner.isAlive() || isEnded() || hybrid == null) {
            return;
        }
        for (ActiveLingeringEffect existing : owner.lingeringEffectsInternal()) {
            if (existing.hybridDefinition() != null
                && existing.hybridDefinition().mergeKey().equals(hybrid.mergeKey())) {
                existing.addStacks(hybrid.stacks());
                emit(new CombatPresentationEvent.LingeringEffectApplied(
                    ownerEntityId, existing.instanceId(), existing.effectId(), existing.stacks()
                ));
                return;
            }
        }
        String instanceId = "lingering-" + (nextLingeringInstanceSeq++);
        ActiveLingeringEffect active = new ActiveLingeringEffect(
            instanceId,
            EngineContracts.HYBRID_LINGERING_EFFECT_ID,
            hybrid.triggerEvent(),
            ownerEntityId,
            hybrid.stacks(),
            null,
            null,
            false,
            hybrid
        );
        owner.lingeringEffectsInternal().add(active);
        registerHybridLingeringHandler(owner, active, hybrid);
        emit(new CombatPresentationEvent.LingeringEffectApplied(
            ownerEntityId, instanceId, active.effectId(), active.stacks()
        ));
    }

    private void registerHybridLingeringHandler(
        CombatParticipant owner,
        ActiveLingeringEffect active,
        HybridLingeringDefinition hybrid
    ) {
        LingeringEffectHandler handler = new LingeringEffectHandler(
            active.instanceId(),
            payload -> !isEnded()
                && owner.isAlive()
                && !active.isExpired()
                && hybridMatchesOwner(hybrid.triggerEvent(), owner.entityId(), payload),
            triggerContext -> {
                triggerContextStack.push(triggerContext);
                try {
                    emit(new CombatPresentationEvent.LingeringEffectTriggered(
                        owner.entityId(),
                        active.instanceId(),
                        active.effectId(),
                        active.triggerEvent(),
                        triggerContext.depth()
                    ));
                    int stacksBeforeLoss = active.stacks();
                    executeHybridChildEffects(owner, hybrid, stacksBeforeLoss, triggerContext.payload());
                } finally {
                    triggerContextStack.pop();
                }
            },
            () -> {
                if (hybrid.stackLoss().kind() == HybridStackLossKind.ON_TRIGGER) {
                    applyHybridStackLoss(owner, active, hybrid.stackLoss());
                }
            }
        );
        dispatcher.register(active.triggerEvent(), handler);

        if (hybrid.stackLoss().kind() == HybridStackLossKind.ON_EVENT) {
            String lossEvent = hybrid.stackLoss().event();
            LingeringEffectHandler lossHandler = new LingeringEffectHandler(
                active.instanceId() + ":loss",
                payload -> !isEnded()
                    && owner.isAlive()
                    && !active.isExpired()
                    && hybridMatchesOwner(lossEvent, owner.entityId(), payload),
                triggerContext -> applyHybridStackLoss(owner, active, hybrid.stackLoss()),
                () -> {}
            );
            dispatcher.register(lossEvent, lossHandler);
        }
    }

    private void applyTurnHybridStackLoss(CombatParticipant actor, HybridStackLossKind kind) {
        if (actor == null || !actor.isAlive() || isEnded()) {
            return;
        }
        for (ActiveLingeringEffect effect : List.copyOf(actor.lingeringEffectsInternal())) {
            HybridLingeringDefinition hybrid = effect.hybridDefinition();
            if (hybrid != null && hybrid.stackLoss().kind() == kind && !effect.isExpired()) {
                applyHybridStackLoss(actor, effect, hybrid.stackLoss());
            }
        }
    }

    private void applyHybridStackLoss(
        CombatParticipant owner,
        ActiveLingeringEffect active,
        HybridStackLossRule rule
    ) {
        if (active.isExpired() || rule.kind() == HybridStackLossKind.NONE) {
            return;
        }
        int delta = rule.removeAll() ? active.stacks() : Math.min(active.stacks(), rule.amount());
        if (delta <= 0) {
            return;
        }
        active.addStacks(-delta);
        emit(new CombatPresentationEvent.LingeringEffectStacksChanged(
            owner.entityId(), active.instanceId(), active.effectId(), active.stacks()
        ));
        if (active.isExpired()) {
            expireLingeringEffect(owner, active);
        }
    }

    private void executeHybridChildEffects(
        CombatParticipant owner,
        HybridLingeringDefinition hybrid,
        int triggerStacks,
        Object payload
    ) {
        Ability triggerAbility = payload instanceof AbilityActivatedPayload act ? act.ability()
            : (payload instanceof AbilityResolvedPayload res ? res.ability() : null);
        for (HybridChildEffect child : hybrid.effects()) {
            if (isEnded() || !owner.isAlive()) {
                return;
            }
            List<Integer> childTargets = resolveHybridChildTargets(owner, child.targeting(), payload);
            CombatParticipant condTarget = childTargets.isEmpty() ? null : participant(childTargets.getFirst());
            if (child.bonusConditions() != null
                && !child.bonusConditions().evaluate(new ConditionEvaluationContext(
                    owner.previousActiveAbilityId(),
                    triggerAbility,
                    owner,
                    condTarget
                ))) {
                continue;
            }
            if (childTargets.isEmpty()) {
                continue;
            }
            Map<String, Object> params = hybrid.scaling() == HybridScalingMode.PER_STACK
                ? scaleChildParams(child.effectId(), child.params(), triggerStacks)
                : child.params();
            AbilityEffectDefinition def = registries.ability().find(child.effectId())
                .orElseThrow(() -> new IllegalArgumentException(
                    "Unknown registered ability effect ID: " + child.effectId()
                ));
            if (def instanceof CombatImmediateEffect immediate) {
                immediate.execute(new EffectContextImpl(owner.entityId(), childTargets, childTargets, params, payload));
            } else if (def instanceof CombatLingeringEffect) {
                Object stacksParam = params.get("stacks");
                int stacks = stacksParam instanceof Number n ? n.intValue() : 1;
                for (int targetId : childTargets) {
                    applyLingeringEffectInternal(targetId, child.effectId(), stacks);
                }
            } else {
                throw new IllegalStateException(
                    "Registered effect '" + child.effectId()
                        + "' does not implement CombatImmediateEffect or CombatLingeringEffect"
                );
            }
        }
    }

    private static Map<String, Object> scaleChildParams(String effectId, Map<String, Object> params, int multiplier) {
        if (multiplier == 1) {
            return params;
        }
        Map<String, Object> scaled = new LinkedHashMap<>(params);
        for (String key : List.of("amount", "stacks")) {
            Object val = scaled.get(key);
            if (val instanceof Integer i) {
                scaled.put(key, (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, (long) i * multiplier)));
            } else if (val instanceof Number n) {
                scaled.put(key, n.doubleValue() * multiplier);
            }
        }
        if (!scaled.containsKey("stacks")
            && ("apply_lingering".equals(effectId) || "transfer_random_debuff".equals(effectId))) {
            scaled.put("stacks", multiplier);
        }
        return scaled;
    }

    private boolean hybridMatchesOwner(String eventName, int ownerEntityId, Object payload) {
        return switch (eventName) {
            case CombatEvents.ON_COMBAT_START, CombatEvents.ON_ANY_PARTICIPANT_DEFEATED -> true;
            case CombatEvents.ON_TURN_START, CombatEvents.ON_TURN_END ->
                payload instanceof TurnPayload turn && turn.actorEntityId() == ownerEntityId;
            case CombatEvents.ON_ABILITY_ACTIVATED ->
                payload instanceof AbilityActivatedPayload act && act.actorEntityId() == ownerEntityId;
            case CombatEvents.ON_ABILITY_RESOLVED ->
                payload instanceof AbilityResolvedPayload res && res.actorEntityId() == ownerEntityId;
            case CombatEvents.ON_BEFORE_ATTACK_CALC ->
                payload instanceof ModifierCalcPayload calc && calc.sourceEntityId() == ownerEntityId;
            case CombatEvents.ON_BEFORE_DEFEND_CALC ->
                payload instanceof ModifierCalcPayload calc && calc.targetEntityId() == ownerEntityId;
            case CombatEvents.ON_DAMAGE_DEALT ->
                payload instanceof DamagePayload dmg && dmg.sourceEntityId() == ownerEntityId;
            case CombatEvents.ON_DAMAGE_TAKEN, CombatEvents.ON_DAMAGE_TAKEN_BLOCK ->
                payload instanceof DamagePayload dmg && dmg.targetEntityId() == ownerEntityId;
            case CombatEvents.ON_HEALED ->
                payload instanceof HealPayload heal && heal.targetEntityId() == ownerEntityId;
            case CombatEvents.ON_HP_DRAINED ->
                payload instanceof HpDrainedPayload hp && hp.sourceEntityId() == ownerEntityId;
            case CombatEvents.ON_BLOCK_GAINED ->
                payload instanceof BlockGainedPayload block && block.targetEntityId() == ownerEntityId;
            case CombatEvents.ON_BLOCK_LOST ->
                payload instanceof BlockLostPayload block && block.targetEntityId() == ownerEntityId;
            case CombatEvents.ON_STATUS_APPLIED ->
                payload instanceof StatusAppliedPayload status && status.sourceEntityId() == ownerEntityId;
            case CombatEvents.ON_QI_GAINED ->
                payload instanceof QiGainedPayload qi && qi.participantEntityId() == ownerEntityId;
            case CombatEvents.ON_QI_DRAWN ->
                payload instanceof QiDrawnPayload qi && qi.participantEntityId() == ownerEntityId;
            case CombatEvents.ON_PARTICIPANT_DEFEATED ->
                payload instanceof ParticipantDefeatedPayload defeated && defeated.killerEntityId() == ownerEntityId;
            default -> false;
        };
    }

    private List<Integer> resolveHybridChildTargets(
        CombatParticipant owner,
        HybridChildTargeting targeting,
        Object payload
    ) {
        return switch (targeting) {
            case SELF -> List.of(owner.entityId());
            case ALL_ENEMIES -> aliveIdsOnSide(oppositeSide(owner.side()));
            case ALL_ALLIES -> aliveIdsOnSide(owner.side());
            case RANDOM_ENEMY -> {
                List<Integer> enemies = aliveIdsOnSide(oppositeSide(owner.side()));
                if (enemies.isEmpty()) {
                    yield List.of();
                }
                yield List.of(enemies.get(random.nextInt(enemies.size())));
            }
            case EVENT_SOURCE -> filterAlive(resolveEventSourceIds(payload));
            case EVENT_TARGET -> filterAlive(resolveEventTargetIds(payload));
        };
    }

    private List<Integer> filterAlive(List<Integer> ids) {
        List<Integer> alive = new ArrayList<>();
        for (int id : ids) {
            CombatParticipant p = participant(id);
            if (p != null && p.isAlive()) {
                alive.add(id);
            }
        }
        return alive;
    }

    private static List<Integer> resolveEventSourceIds(Object payload) {
        if (payload instanceof TurnPayload turn) {
            return List.of(turn.actorEntityId());
        } else if (payload instanceof AbilityActivatedPayload act) {
            return List.of(act.actorEntityId());
        } else if (payload instanceof AbilityResolvedPayload res) {
            return List.of(res.actorEntityId());
        } else if (payload instanceof ModifierCalcPayload calc) {
            return List.of(calc.sourceEntityId());
        } else if (payload instanceof DamagePayload dmg) {
            return List.of(dmg.sourceEntityId());
        } else if (payload instanceof HealPayload heal) {
            return List.of(heal.sourceEntityId());
        } else if (payload instanceof HpDrainedPayload hp) {
            return List.of(hp.sourceEntityId());
        } else if (payload instanceof BlockGainedPayload block) {
            return List.of(block.targetEntityId());
        } else if (payload instanceof BlockLostPayload block) {
            return List.of(block.targetEntityId());
        } else if (payload instanceof StatusAppliedPayload status) {
            return List.of(status.sourceEntityId());
        } else if (payload instanceof QiGainedPayload qi) {
            return List.of(qi.participantEntityId());
        } else if (payload instanceof QiDrawnPayload qi) {
            return List.of(qi.participantEntityId());
        } else if (payload instanceof ParticipantDefeatedPayload defeated) {
            return List.of(defeated.killerEntityId());
        }
        return List.of();
    }

    private static List<Integer> resolveEventTargetIds(Object payload) {
        if (payload instanceof TurnPayload turn) {
            return List.of(turn.actorEntityId());
        } else if (payload instanceof AbilityActivatedPayload act) {
            return act.targetEntityIds();
        } else if (payload instanceof AbilityResolvedPayload res) {
            return List.of(res.actorEntityId());
        } else if (payload instanceof ModifierCalcPayload calc) {
            return List.of(calc.targetEntityId());
        } else if (payload instanceof DamagePayload dmg) {
            return List.of(dmg.targetEntityId());
        } else if (payload instanceof HealPayload heal) {
            return List.of(heal.targetEntityId());
        } else if (payload instanceof HpDrainedPayload hp) {
            return List.of(hp.targetEntityId());
        } else if (payload instanceof BlockGainedPayload block) {
            return List.of(block.targetEntityId());
        } else if (payload instanceof BlockLostPayload block) {
            return List.of(block.targetEntityId());
        } else if (payload instanceof StatusAppliedPayload status) {
            return List.of(status.targetEntityId());
        } else if (payload instanceof QiGainedPayload qi) {
            return List.of(qi.participantEntityId());
        } else if (payload instanceof QiDrawnPayload qi) {
            return List.of(qi.participantEntityId());
        } else if (payload instanceof ParticipantDefeatedPayload defeated) {
            return List.of(defeated.defeatedEntityId());
        }
        return List.of();
    }

    private void modifySpeedInternal(int participantEntityId, double newSpeed) {
        CombatParticipant target = participant(participantEntityId);
        if (target == null || !target.isAlive() || isEnded()) {
            return;
        }
        // Preserve existing accumulatedSpeed and immediately recalculate threshold (spec 4.4.2).
        target.setSpeed(newSpeed);
        currentThreshold = scheduler.calculateThreshold(allParticipantsList());
    }

    private void triggerExplicitWinConditionInternal(String reason) {
        if (!isEnded()) {
            endCombat(CombatOutcome.VICTORY, reason == null ? "explicit win condition" : reason);
        }
    }

    // -------------------------------------------------------------------------
    // Lingering Effect Modifiers & Combat End Cleanup
    // -------------------------------------------------------------------------

    private double resolveBlockDecayMultiplier(CombatParticipant actor) {
        double multiplier = 0.5;
        for (ActiveLingeringEffect effect : actor.lingeringEffectsInternal()) {
            CombatLingeringEffect def = resolveLingeringEffect(effect.effectId());
            if (def != null) {
                Double override = def.blockDecayMultiplier(actor, effect.stacks());
                if (override != null) {
                    multiplier = override;
                }
            }
        }
        return multiplier;
    }

    private int resolveQiDrawCount(CombatParticipant actor) {
        int count = actor.baseQiDrawCount();
        for (ActiveLingeringEffect effect : actor.lingeringEffectsInternal()) {
            CombatLingeringEffect def = resolveLingeringEffect(effect.effectId());
            if (def != null) {
                count += def.qiDrawCountModifier(actor, effect.stacks());
            }
        }
        return Math.max(0, count);
    }

    private Map<Element, Integer> resolveSpiritWeightModifiers(CombatParticipant actor) {
        EnumMap<Element, Integer> mods = new EnumMap<>(Element.class);
        for (ActiveLingeringEffect effect : actor.lingeringEffectsInternal()) {
            CombatLingeringEffect def = resolveLingeringEffect(effect.effectId());
            if (def != null) {
                Map<Element, Integer> effectMods = def.spiritWeightModifiers(actor, effect.stacks());
                if (effectMods != null) {
                    for (Map.Entry<Element, Integer> entry : effectMods.entrySet()) {
                        mods.merge(entry.getKey(), entry.getValue(), Integer::sum);
                    }
                }
            }
        }
        return mods;
    }

    private Set<Element> resolvePreservedQiElements(CombatParticipant actor) {
        EnumSet<Element> preserved = EnumSet.noneOf(Element.class);
        for (ActiveLingeringEffect effect : actor.lingeringEffectsInternal()) {
            CombatLingeringEffect def = resolveLingeringEffect(effect.effectId());
            if (def != null) {
                Set<Element> elements = def.preservedQiElements(actor, effect.stacks());
                if (elements != null) {
                    preserved.addAll(elements);
                }
            }
        }
        return preserved;
    }

    private void checkCombatOutcome() {
        if (isEnded()) {
            return;
        }
        if (!player().isAlive()) {
            endCombat(CombatOutcome.DEFEAT, "player defeated");
            return;
        }
        boolean anyEnemyAlive = participantsById.values().stream()
            .anyMatch(p -> p.side() == CombatSide.ENEMY_SIDE && p.isAlive());
        if (!anyEnemyAlive) {
            endCombat(CombatOutcome.VICTORY, "all enemies defeated");
        }
    }

    private void endCombat(CombatOutcome finalOutcome, String reason) {
        if (isEnded()) {
            return;
        }
        this.outcome = finalOutcome;
        this.phase = CombatPhase.ENDED;
        this.activeActorEntityId = null;

        // Purge all lingering effects unless persistAfterCombat == true (spec 4.4.7).
        for (CombatParticipant participant : participantsById.values()) {
            for (ActiveLingeringEffect effect : List.copyOf(participant.lingeringEffectsInternal())) {
                if (!effect.persistAfterCombat()) {
                    expireLingeringEffect(participant, effect);
                }
            }
        }
        emit(new CombatPresentationEvent.CombatEnded(finalOutcome, reason));
    }

    // -------------------------------------------------------------------------
    // Dispatch & Utility Helpers
    // -------------------------------------------------------------------------

    private void runDiscreteAction(Runnable body) {
        actionStack.push(new ActionActivationTracker());
        try {
            body.run();
        } finally {
            actionStack.pop();
        }
    }

    private void dispatchEvent(String event, Object payload) {
        TriggerContext activeTrigger = triggerContextStack.peek();
        if (activeTrigger != null) {
            activeTrigger.dispatch(event, payload);
            return;
        }
        ActionActivationTracker tracker = actionStack.peek();
        if (tracker == null) {
            runDiscreteAction(() -> dispatcher.dispatch(event, payload, actionStack.peek()));
        } else {
            dispatcher.dispatch(event, payload, tracker);
        }
    }

    /**
     * Dispatches ON_BEFORE_ATTACK_CALC / ON_BEFORE_DEFEND_CALC per target calculation so lingering
     * calculation modifiers apply to every target in an AoE ability, while preserving nested depth
     * when invoked inside a lingering trigger.
     */
    private void dispatchPerTargetCalcEvent(String event, Object payload) {
        TriggerContext activeTrigger = triggerContextStack.peek();
        if (activeTrigger != null) {
            activeTrigger.dispatch(event, payload);
            return;
        }
        dispatcher.dispatch(event, payload, new ActionActivationTracker());
    }

    private double resolveModifierZones(ModifierZones zones, double base, String location) {
        if (warningLog == null) {
            return zones.resolve(base);
        }
        try {
            return zones.resolve(base, warningLog, "CombatSession", location);
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to record non-finite combat calculation warning", exception);
        }
    }

    private CombatStatusEffect resolveStatusEffect(String statusId) {
        StatusEffectDefinition def = registries.status().find(statusId).orElse(null);
        return def instanceof CombatStatusEffect combatStatus ? combatStatus : null;
    }

    private CombatLingeringEffect resolveLingeringEffect(String effectId) {
        var def = registries.lingering().find(effectId).orElse(null);
        return def instanceof CombatLingeringEffect combatLingering ? combatLingering : null;
    }

    private boolean isEnded() {
        return phase == CombatPhase.ENDED;
    }

    private void requirePlayerTurn() {
        if (isEnded()) {
            throw new IllegalStateException("Combat has already ended");
        }
        if (phase != CombatPhase.AWAITING_PLAYER_ACTION || activeActorEntityId == null || activeActorEntityId != 0) {
            throw new IllegalStateException("Not currently awaiting player action (phase=" + phase + ")");
        }
    }

    private List<CombatParticipant> allParticipantsList() {
        return new ArrayList<>(participantsById.values());
    }

    private List<CombatParticipant> aliveParticipants() {
        List<CombatParticipant> result = new ArrayList<>();
        for (CombatParticipant participant : participantsById.values()) {
            if (participant.isAlive()) {
                result.add(participant);
            }
        }
        return List.copyOf(result);
    }

    private List<Integer> aliveIdsOnSide(CombatSide side) {
        List<Integer> ids = new ArrayList<>();
        for (CombatParticipant participant : participantsById.values()) {
            if (participant.isAlive() && participant.side() == side) {
                ids.add(participant.entityId());
            }
        }
        return List.copyOf(ids);
    }

    private static CombatSide oppositeSide(CombatSide side) {
        return side == CombatSide.PLAYER_SIDE ? CombatSide.ENEMY_SIDE : CombatSide.PLAYER_SIDE;
    }

    private void emit(CombatPresentationEvent event) {
        allPresentationEvents.add(event);
    }

    private record UsableAbilityChoice(Ability ability, List<List<Integer>> targetOptions) {}

    private static final class AbilityExecution {
        private final int actorEntityId;
        private final Ability ability;
        private boolean performedAttack;
        private final Map<String, Integer> attackEffectStacks = new HashMap<>();

        private AbilityExecution(int actorEntityId, Ability ability) {
            this.actorEntityId = actorEntityId;
            this.ability = ability;
        }
    }

    // -------------------------------------------------------------------------
    // Context Implementations
    // -------------------------------------------------------------------------

    private abstract class BaseActions implements CombatEffects.CombatActions {
        @Override
        public CombatParticipant participant(int entityId) {
            return CombatSession.this.participant(entityId);
        }

        @Override
        public List<CombatParticipant> aliveParticipants() {
            return CombatSession.this.aliveParticipants();
        }

        @Override
        public GameRandom random() {
            return CombatSession.this.random;
        }

        @Override
        public void dealAttackDamage(int sourceEntityId, int targetEntityId, double baseDamage) {
            dealAttackDamageInternal(sourceEntityId, targetEntityId, baseDamage);
        }

        @Override
        public void grantDefendBlock(int sourceEntityId, int targetEntityId, double baseBlock) {
            grantDefendBlockInternal(sourceEntityId, targetEntityId, baseBlock);
        }

        @Override
        public void dealEffectDamage(int sourceEntityId, int targetEntityId, double flatDamage) {
            dealEffectDamageInternal(sourceEntityId, targetEntityId, flatDamage);
        }

        @Override
        public void applyDirectHpChange(int sourceEntityId, int targetEntityId, int deltaHp) {
            applyDirectHpChangeInternal(sourceEntityId, targetEntityId, deltaHp);
        }

        @Override
        public void applyStatus(int sourceEntityId, int targetEntityId, String statusId, int stacks) {
            applyStatusInternal(sourceEntityId, targetEntityId, statusId, stacks);
        }

        @Override
        public void removeStatus(int targetEntityId, String statusId, Integer stacksToRemove) {
            removeStatusInternal(targetEntityId, statusId, stacksToRemove);
        }

        @Override
        public void gainQi(int participantEntityId, Element element, int amount) {
            gainQiInternal(participantEntityId, element, amount);
        }

        @Override
        public void loseQi(int participantEntityId, Element element, int amount) {
            loseQiInternal(participantEntityId, element, amount);
        }

        @Override
        public void drawQi(int participantEntityId, int count) {
            drawQiInternal(participant(participantEntityId), count);
        }

        @Override
        public void applyLingeringEffect(int ownerEntityId, String lingeringEffectId, int stacks) {
            applyLingeringEffectInternal(ownerEntityId, lingeringEffectId, stacks);
        }

        @Override
        public void removeLingeringEffect(int ownerEntityId, String lingeringEffectId, Integer stacksToRemove) {
            removeLingeringEffectInternal(ownerEntityId, lingeringEffectId, stacksToRemove);
        }

        @Override
        public void modifyMaxHp(int sourceEntityId, int targetEntityId, int deltaMaxHp) {
            modifyMaxHpInternal(sourceEntityId, targetEntityId, deltaMaxHp);
        }

        @Override
        public void gainPermanentMaxHp(int sourceEntityId, int targetEntityId, int deltaMaxHp) {
            gainPermanentMaxHpInternal(sourceEntityId, targetEntityId, deltaMaxHp);
        }

        @Override
        public void removeBlock(int targetEntityId, Integer amountToRemove) {
            removeBlockInternal(targetEntityId, amountToRemove);
        }

        @Override
        public void consumeQi(int participantEntityId, Element element, Integer amountToConsume) {
            consumeQiInternal(participantEntityId, element, amountToConsume);
        }

        @Override
        public void triggerTurnEffects(int targetEntityId, String phase, String optionalStatusId) {
            triggerTurnEffectsInternal(targetEntityId, phase, optionalStatusId);
        }

        @Override
        public int maxSingleEnemyHpLoss() {
            return CombatSession.this.maxSingleEnemyHpLoss;
        }

        @Override
        public void modifySpeed(int participantEntityId, double newSpeed) {
            modifySpeedInternal(participantEntityId, newSpeed);
        }

        @Override
        public CombatParticipant summonParticipant(CombatSide side, int slot, EnemyTemplate template) {
            return CombatSession.this.summonParticipant(side, slot, template);
        }

        @Override
        public void triggerExplicitWinCondition(String reason) {
            triggerExplicitWinConditionInternal(reason);
        }
    }

    private final class EffectContextImpl extends BaseActions implements CombatEffectContext {
        private final int sourceEntityId;
        private final List<Integer> targetEntityIds;
        private final List<Integer> cardTargetEntityIds;
        private final Map<String, Object> params;
        private final Object triggerPayload;

        private EffectContextImpl(
            int sourceEntityId,
            List<Integer> targetEntityIds,
            List<Integer> cardTargetEntityIds,
            Map<String, Object> params,
            Object triggerPayload
        ) {
            this.sourceEntityId = sourceEntityId;
            this.targetEntityIds = List.copyOf(targetEntityIds);
            this.cardTargetEntityIds = List.copyOf(cardTargetEntityIds);
            this.params = params == null ? Map.of() : Map.copyOf(params);
            this.triggerPayload = triggerPayload;
        }

        @Override
        public int sourceEntityId() {
            return sourceEntityId;
        }

        @Override
        public List<Integer> targetEntityIds() {
            return targetEntityIds;
        }

        @Override
        public List<Integer> cardTargetEntityIds() {
            return cardTargetEntityIds;
        }

        @Override
        public Map<String, Object> params() {
            return params;
        }

        @Override
        public Object triggerPayload() {
            return triggerPayload;
        }
    }

    private final class TriggerViewImpl implements CombatTriggerView {
        private final CombatParticipant owner;
        private final ActiveLingeringEffect active;

        private TriggerViewImpl(CombatParticipant owner, ActiveLingeringEffect active) {
            this.owner = owner;
            this.active = active;
        }

        @Override
        public String instanceId() {
            return active.instanceId();
        }

        @Override
        public int ownerEntityId() {
            return owner.entityId();
        }

        @Override
        public int stacks() {
            return active.stacks();
        }

        @Override
        public CombatParticipant owner() {
            return owner;
        }

        @Override
        public CombatParticipant participant(int entityId) {
            return CombatSession.this.participant(entityId);
        }

        @Override
        public List<CombatParticipant> aliveParticipants() {
            return CombatSession.this.aliveParticipants();
        }
    }

    private final class TriggerContextImpl extends BaseActions implements CombatTriggerContext {
        private final CombatParticipant owner;
        private final ActiveLingeringEffect active;
        private final int depth;

        private TriggerContextImpl(CombatParticipant owner, ActiveLingeringEffect active, int depth) {
            this.owner = owner;
            this.active = active;
            this.depth = depth;
        }

        @Override
        public String instanceId() {
            return active.instanceId();
        }

        @Override
        public int depth() {
            return depth;
        }

        @Override
        public void consumeStacks(int stacks) {
            if (stacks < 0) {
                throw new IllegalArgumentException("stacks must not be negative");
            }
            active.addStacks(-stacks);
            if (stacks > 0 && active.stacks() > 0) {
                emit(new CombatPresentationEvent.LingeringEffectStacksChanged(
                    owner.entityId(), active.instanceId(), active.effectId(), active.stacks()
                ));
            }
        }

        @Override
        public int ownerEntityId() {
            return owner.entityId();
        }

        @Override
        public int stacks() {
            return active.stacks();
        }

        @Override
        public CombatParticipant owner() {
            return owner;
        }
    }

    private final class StatusContextImpl extends BaseActions implements CombatStatusContext {
        private final int ownerEntityId;
        private final String statusId;
        private final int stacks;

        private StatusContextImpl(int ownerEntityId, String statusId, int stacks) {
            this.ownerEntityId = ownerEntityId;
            this.statusId = statusId;
            this.stacks = stacks;
        }

        @Override
        public int ownerEntityId() {
            return ownerEntityId;
        }

        @Override
        public String statusId() {
            return statusId;
        }

        @Override
        public int stacks() {
            return stacks;
        }

        @Override
        public void dealStatusDamage(int targetEntityId, int amount) {
            dealStatusDamageInternal(targetEntityId, amount);
        }
    }
}

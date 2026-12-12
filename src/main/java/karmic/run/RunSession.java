package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.meta.CompletedRunRecord;
import karmic.meta.InProgressRunRecord;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.PermanentUpgradeNode;
import karmic.meta.RunOutcome;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Manages the out-of-combat run loop across 7 seeded floor DAGs:
 * node entry/resolution/claim gating, rewards, cumulative Cultivation, sequential Breakthroughs,
 * Spirit Root clamping, fixed ability slots, and run completion/persistence bridging.
 */
public final class RunSession {
    private final String runId;
    private final long seed;
    private final MetaProgressionState metaProgression;
    private final GameRandom random;
    private final RunConfig config;
    private final RewardPoolCatalog rewardPoolCatalog;
    private final RewardSelector rewardSelector;
    private final Map<String, Ability> abilityCatalog;
    private final RecoveryHealModifier recoveryHealModifier;
    private final RewardClaimHandler rewardClaimHandler;
    private final List<BreakthroughEffect> breakthroughEffects;

    private final List<String> activeTalentIds;
    private final List<String> activeUpgradeIds;
    private final Set<String> activeDifficultyModifierIds;

    private final List<FloorMapGenerator.FloorMap> floorMaps;
    private final Map<String, NodeContent> generatedContents;
    private final Set<String> revealedNodeIds;

    private int currentFloor;
    private int currentColumn;
    private String currentNodeId;
    private RunPhase phase;
    private RunOutcome outcome;

    private Realm realm;
    private int currentHp;
    private int maxHp;
    private final double speed;
    private final Map<Element, Integer> spiritRoots;
    private int cultivationPoints;
    private int karmaEarnedInRun;
    private int cultivationConversionKarmaAwarded;
    private final AbilityLoadout abilityLoadout;

    private final List<String> nodesEntered;
    private final List<String> discardedRewardIds;
    private RewardSelector.RewardOffering pendingRewardOffering;

    public RunSession(
        String runId,
        InitializedRunState initialState,
        MetaProgressionState metaProgression,
        GameRandom random,
        RunConfig config,
        RewardPoolCatalog rewardPoolCatalog,
        Map<String, Ability> abilityCatalog
    ) {
        this(
            runId,
            initialState,
            metaProgression,
            random,
            config,
            rewardPoolCatalog,
            abilityCatalog,
            NodeContentGenerator.deferredPlaceholder(),
            RecoveryHealModifier.identity(),
            RewardClaimHandler.noOp(),
            List.of()
        );
    }

    public RunSession(
        String runId,
        InitializedRunState initialState,
        MetaProgressionState metaProgression,
        GameRandom random,
        RunConfig config,
        RewardPoolCatalog rewardPoolCatalog,
        Map<String, Ability> abilityCatalog,
        NodeContentGenerator nodeContentGenerator,
        RecoveryHealModifier recoveryHealModifier,
        RewardClaimHandler rewardClaimHandler,
        List<BreakthroughEffect> breakthroughEffects
    ) {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId must not be blank");
        }
        Objects.requireNonNull(initialState, "initialState must not be null");
        this.metaProgression = Objects.requireNonNull(metaProgression, "metaProgression must not be null");
        this.random = Objects.requireNonNull(random, "random must not be null");
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.rewardPoolCatalog = Objects.requireNonNull(rewardPoolCatalog, "rewardPoolCatalog must not be null");
        this.abilityCatalog = Map.copyOf(Objects.requireNonNull(abilityCatalog, "abilityCatalog must not be null"));
        Objects.requireNonNull(nodeContentGenerator, "nodeContentGenerator must not be null");
        this.recoveryHealModifier = Objects.requireNonNull(recoveryHealModifier, "recoveryHealModifier must not be null");
        this.rewardClaimHandler = Objects.requireNonNull(rewardClaimHandler, "rewardClaimHandler must not be null");
        this.breakthroughEffects = new ArrayList<>(
            Objects.requireNonNull(breakthroughEffects, "breakthroughEffects must not be null")
        );
        this.rewardSelector = new RewardSelector();

        this.runId = runId;
        this.seed = initialState.seed();
        this.activeTalentIds = initialState.activeTalents().stream().map(Talent::id).toList();
        this.activeUpgradeIds = initialState.activeUpgrades().stream().map(PermanentUpgradeNode::id).toList();
        this.activeDifficultyModifierIds = Set.copyOf(initialState.activeDifficultyModifierIds());

        this.realm = RealmProgression.realmForLevel(initialState.realm().level());
        this.maxHp = initialState.maxHp();
        this.currentHp = Math.min(this.maxHp, initialState.currentHp());
        this.speed = initialState.speed();
        this.spiritRoots = new EnumMap<>(Element.class);
        for (Element element : Element.values()) {
            int initial = initialState.spiritRoots().getOrDefault(element, 0);
            this.spiritRoots.put(element, RealmProgression.clampSpiritRoot(initial));
        }
        this.cultivationPoints = initialState.cultivationPoints();
        this.karmaEarnedInRun = 0;
        this.cultivationConversionKarmaAwarded = 0;
        this.abilityLoadout = AbilityLoadout.fromAbilityIds(
            this.realm,
            initialState.activeAbilityIds(),
            initialState.passiveAbilityIds(),
            this.abilityCatalog
        );

        FloorMapGenerator generator = new FloorMapGenerator();
        this.floorMaps = generator.generateRunMaps(
            config.totalFloors(),
            random,
            config.mapConfig(),
            config.nodeCategoryWeights()
        );

        // Generate exact node contents with each Floor, keeping them hidden until node entry.
        Map<String, NodeContent> generated = new LinkedHashMap<>();
        for (FloorMapGenerator.FloorMap floorMap : this.floorMaps) {
            for (FloorMapGenerator.Node node : floorMap.allNodes()) {
                if (floorMap.isStartNode(node.id())) {
                    continue;
                }
                NodeContent content = Objects.requireNonNull(
                    nodeContentGenerator.generate(floorMap.floor(), node, random),
                    "nodeContentGenerator returned null for " + node.id()
                );
                generated.put(node.id(), content);
            }
        }
        this.generatedContents = Map.copyOf(generated);
        this.revealedNodeIds = new LinkedHashSet<>();

        this.currentFloor = 1;
        this.currentColumn = 0;
        this.currentNodeId = this.floorMaps.get(0).start().id();
        this.phase = RunPhase.BETWEEN_NODES;
        this.outcome = null;
        this.nodesEntered = new ArrayList<>();
        this.discardedRewardIds = new ArrayList<>();
        this.pendingRewardOffering = null;

        this.metaProgression.setInRun(true);
    }

    public String runId() {
        return runId;
    }

    public long seed() {
        return seed;
    }

    public GameRandom random() {
        return random;
    }

    public RunPhase phase() {
        return phase;
    }

    public Optional<RunOutcome> outcome() {
        return Optional.ofNullable(outcome);
    }

    public int currentFloor() {
        return currentFloor;
    }

    public int currentColumn() {
        return currentColumn;
    }

    public String currentNodeId() {
        return currentNodeId;
    }

    public List<FloorMapGenerator.FloorMap> floorMaps() {
        return floorMaps;
    }

    public FloorMapGenerator.FloorMap currentFloorMap() {
        return floorMaps.get(currentFloor - 1);
    }

    public FloorMapGenerator.FloorMap floorMap(int floor) {
        if (floor < 1 || floor > floorMaps.size()) {
            throw new IllegalArgumentException("floor must be between 1 and " + floorMaps.size());
        }
        return floorMaps.get(floor - 1);
    }

    public boolean isNodeRevealed(String nodeId) {
        return revealedNodeIds.contains(nodeId);
    }

    /**
     * Returns the node's generated content only after the player has entered the node.
     */
    public Optional<NodeContent> revealedNodeContent(String nodeId) {
        if (!revealedNodeIds.contains(nodeId)) {
            return Optional.empty();
        }
        return Optional.ofNullable(generatedContents.get(nodeId));
    }

    public List<String> availableNextNodeIds() {
        if (phase != RunPhase.BETWEEN_NODES) {
            return List.of();
        }
        return currentFloorMap().outgoingNodeIds(currentNodeId);
    }

    public Realm realm() {
        return realm;
    }

    public int currentHp() {
        return currentHp;
    }

    public int maxHp() {
        return maxHp;
    }

    public double speed() {
        return speed;
    }

    public Map<Element, Integer> spiritRoots() {
        return Map.copyOf(spiritRoots);
    }

    public int cultivationPoints() {
        return cultivationPoints;
    }

    public int karmaEarnedInRun() {
        return karmaEarnedInRun;
    }

    public int cultivationConversionKarmaAwarded() {
        return cultivationConversionKarmaAwarded;
    }

    public AbilityLoadout abilityLoadout() {
        return abilityLoadout;
    }

    public List<String> nodesEntered() {
        return List.copyOf(nodesEntered);
    }

    public List<String> discardedRewardIds() {
        return List.copyOf(discardedRewardIds);
    }

    public Optional<RewardSelector.RewardOffering> pendingRewardOffering() {
        return Optional.ofNullable(pendingRewardOffering);
    }

    public boolean canManage() {
        return phase == RunPhase.BETWEEN_NODES;
    }

    public void addBreakthroughEffect(BreakthroughEffect effect) {
        Objects.requireNonNull(effect, "effect must not be null");
        breakthroughEffects.add(effect);
    }

    public void setSpiritRoot(Element element, int value) {
        Objects.requireNonNull(element, "element must not be null");
        spiritRoots.put(element, RealmProgression.clampSpiritRoot(value));
    }

    public void modifySpiritRoot(Element element, int delta) {
        Objects.requireNonNull(element, "element must not be null");
        int updated = spiritRoots.getOrDefault(element, 0) + delta;
        spiritRoots.put(element, RealmProgression.clampSpiritRoot(updated));
    }

    public void addCultivationPoints(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Cultivation points added must be non-negative");
        }
        cultivationPoints = Math.addExact(cultivationPoints, amount);
    }

    /**
     * Enters a connected forward node on the current floor, revealing its deferred content.
     */
    public NodeContent enterNode(String nodeId) {
        if (phase != RunPhase.BETWEEN_NODES) {
            throw new IllegalStateException("Cannot enter a new node while in phase " + phase);
        }
        FloorMapGenerator.FloorMap floorMap = currentFloorMap();
        List<String> legalNext = floorMap.outgoingNodeIds(currentNodeId);
        if (!legalNext.contains(nodeId)) {
            throw new IllegalArgumentException(
                "Node '" + nodeId + "' is not reachable from current node '" + currentNodeId + "'"
            );
        }

        FloorMapGenerator.Node targetNode = floorMap.findNode(nodeId)
            .orElseThrow(() -> new IllegalStateException("Missing target node: " + nodeId));

        currentNodeId = targetNode.id();
        currentColumn = targetNode.column();
        revealedNodeIds.add(targetNode.id());
        nodesEntered.add(targetNode.id());
        phase = RunPhase.RESOLVING_NODE;

        NodeContent content = generatedContents.get(targetNode.id());

        switch (targetNode.category()) {
            case COMBAT, ENCOUNTER -> {
                // Remains in RESOLVING_NODE until resolveCombat / resolveEncounter is called.
            }
            case BOUNTY -> {
                awardNodeCurrencies();
                offerRewardsFromPool(RewardQuality.LOW);
            }
            case RECOVERY -> {
                int baseHeal = maxHp / 2;
                int adjustedHeal = Math.max(
                    0,
                    recoveryHealModifier.adjustHealAmount(baseHeal, currentHp, maxHp, activeDifficultyModifierIds)
                );
                currentHp = Math.min(maxHp, currentHp + adjustedHeal);
                awardNodeCurrencies();
                completeCurrentNode();
            }
        }
        return content;
    }

    public void resolveCombat(CombatResolution resolution) {
        Objects.requireNonNull(resolution, "resolution must not be null");
        requireResolvingCategory(NodeCategory.COMBAT);

        if (!resolution.victory()) {
            currentHp = 0;
            finalizeRun(RunOutcome.DEFEAT);
            return;
        }

        currentHp = Math.min(maxHp, resolution.resultingHp());
        awardNodeCurrencies();
        offerRewardsFromPool(RewardQuality.MEDIUM);
    }

    public void resolveEncounter(EncounterResolution resolution) {
        Objects.requireNonNull(resolution, "resolution must not be null");
        requireResolvingCategory(NodeCategory.ENCOUNTER);

        if (resolution.instantDefeat() || resolution.lethalDefeat()) {
            currentHp = 0;
            finalizeRun(RunOutcome.DEFEAT);
            return;
        }

        int updatedHp = currentHp + resolution.hpDelta();
        if (updatedHp <= 0) {
            currentHp = 0;
            finalizeRun(RunOutcome.DEFEAT);
            return;
        }
        currentHp = Math.min(maxHp, updatedHp);

        resolution.spiritRootDeltas().forEach(this::modifySpiritRoot);
        if (resolution.bonusCultivation() > 0) {
            addCultivationPoints(resolution.bonusCultivation());
        }

        awardNodeCurrencies();
        if (!resolution.rewardChoices().isEmpty()) {
            pendingRewardOffering = new RewardSelector.RewardOffering(
                realm.level(),
                RewardQuality.LOW,
                false,
                resolution.rewardChoices()
            );
            phase = RunPhase.AWAITING_REWARD_CLAIM;
        } else {
            completeCurrentNode();
        }
    }

    public void claimReward(String rewardId) {
        claimReward(rewardId, null);
    }

    /**
     * Claims one offered reward (equipping an ability into an empty slot or overwriting a matching-type slot)
     * and permanently discards all unaccepted offers before completing the node.
     */
    public void claimReward(String rewardId, Integer overwriteSlotIndex) {
        if (phase != RunPhase.AWAITING_REWARD_CLAIM || pendingRewardOffering == null) {
            throw new IllegalStateException("No reward offering is awaiting claim");
        }
        Objects.requireNonNull(rewardId, "rewardId must not be null");

        Reward chosen = null;
        for (Reward choice : pendingRewardOffering.choices()) {
            if (choice.id().equals(rewardId)) {
                chosen = choice;
                break;
            }
        }
        if (chosen == null) {
            throw new IllegalArgumentException("Reward '" + rewardId + "' is not in the current offering");
        }

        Ability ability = abilityCatalog.get(chosen.id());
        if (ability != null) {
            abilityLoadout.acceptAbility(ability, overwriteSlotIndex);
        } else {
            if (overwriteSlotIndex != null) {
                throw new IllegalArgumentException("overwriteSlotIndex is only valid when claiming an ability");
            }
            rewardClaimHandler.onClaimNonAbilityReward(this, chosen);
        }

        for (Reward offer : pendingRewardOffering.choices()) {
            if (!offer.id().equals(chosen.id())) {
                discardedRewardIds.add(offer.id());
            }
        }
        pendingRewardOffering = null;
        completeCurrentNode();
    }

    /**
     * Declines all offered rewards, permanently discarding them, and completes the current node.
     */
    public void declineRewards() {
        if (phase != RunPhase.AWAITING_REWARD_CLAIM || pendingRewardOffering == null) {
            throw new IllegalStateException("No reward offering is awaiting claim");
        }
        for (Reward offer : pendingRewardOffering.choices()) {
            discardedRewardIds.add(offer.id());
        }
        pendingRewardOffering = null;
        completeCurrentNode();
    }

    public boolean canBreakthrough() {
        return canManage()
            && realm.level() < RealmProgression.MAX_REALM
            && cultivationPoints >= config.thresholdForRealm(realm.level() + 1);
    }

    /**
     * Performs a single Realm Breakthrough when outside node resolution and reward claiming.
     * Cultivation Points are cumulative and are never reset.
     */
    public void breakthrough() {
        if (!canManage()) {
            throw new IllegalStateException(
                "Breakthrough is blocked while resolving a node or awaiting reward claim (phase: " + phase + ")"
            );
        }
        if (realm.level() >= RealmProgression.MAX_REALM) {
            throw new IllegalStateException("Already at maximum Realm " + RealmProgression.MAX_REALM);
        }
        int nextLevel = realm.level() + 1;
        int required = config.thresholdForRealm(nextLevel);
        if (cultivationPoints < required) {
            throw new IllegalStateException(
                "Insufficient Cultivation Points for Realm " + nextLevel
                    + ": required " + required + ", current " + cultivationPoints
            );
        }

        int previousLevel = realm.level();
        // 1. Increment Realm (unlocking higher Realm reward pools).
        realm = RealmProgression.realmForLevel(nextLevel);
        // 2. Update HP: newMaxHP = oldMaxHP * 2, currentHP = min(newMaxHP, currentHP + floor(newMaxHP * 0.5)).
        maxHp = Math.multiplyExact(maxHp, 2);
        currentHp = Math.min(maxHp, currentHp + (maxHp / 2));
        // 3. Update slot capacities per RealmSlotConfig.
        abilityLoadout.upgradeRealm(realm);
        // 4. Trigger any active Breakthrough effects after state updates complete.
        for (BreakthroughEffect effect : List.copyOf(breakthroughEffects)) {
            effect.onBreakthrough(this, previousLevel, nextLevel);
        }
    }

    /**
     * Performs sequential Breakthroughs up to Realm 5 while cumulative Cultivation meets thresholds.
     */
    public int breakthroughAll() {
        if (!canManage()) {
            throw new IllegalStateException(
                "Breakthrough is blocked while resolving a node or awaiting reward claim (phase: " + phase + ")"
            );
        }
        int count = 0;
        while (canBreakthrough()) {
            breakthrough();
            count++;
        }
        return count;
    }

    /**
     * Players may freely reorder equipped abilities at any time during an active run (including mid-node).
     */
    public void reorderAbility(AbilityType type, int fromIndex, int toIndex) {
        if (phase == RunPhase.COMPLETED) {
            throw new IllegalStateException("Cannot reorder abilities after the run has completed");
        }
        abilityLoadout.reorder(type, fromIndex, toIndex);
    }

    public void abandonRun() {
        if (phase == RunPhase.COMPLETED) {
            throw new IllegalStateException("Run is already completed");
        }
        finalizeRun(RunOutcome.ABANDONED);
    }

    public InProgressRunRecord toInProgressRunRecord() {
        if (phase == RunPhase.COMPLETED) {
            throw new IllegalStateException("Cannot export InProgressRunRecord for a completed run");
        }
        Map<String, Object> extraState = new LinkedHashMap<>();
        extraState.put("phase", phase.name());
        extraState.put("revealedNodeIds", List.copyOf(revealedNodeIds));
        extraState.put("discardedRewardIds", List.copyOf(discardedRewardIds));
        return new InProgressRunRecord(
            runId,
            seed,
            currentFloor,
            currentColumn,
            currentNodeId,
            realm.level(),
            currentHp,
            maxHp,
            speed,
            spiritRoots,
            cultivationPoints,
            karmaEarnedInRun,
            activeTalentIds,
            activeUpgradeIds,
            List.copyOf(activeDifficultyModifierIds),
            abilityLoadout.activeAbilities().stream().map(Ability::id).toList(),
            abilityLoadout.passiveAbilities().stream().map(Ability::id).toList(),
            nodesEntered,
            extraState
        );
    }

    public CompletedRunRecord toCompletedRunRecord(long completedAtEpochMillis) {
        if (phase != RunPhase.COMPLETED || outcome == null) {
            throw new IllegalStateException("Run has not completed yet");
        }
        Map<String, Object> extraDetails = new LinkedHashMap<>();
        extraDetails.put("finalFloor", currentFloor);
        extraDetails.put("finalRealm", realm.level());
        extraDetails.put("cultivationPoints", cultivationPoints);
        extraDetails.put("karmaEarnedInRun", karmaEarnedInRun);
        extraDetails.put("cultivationConversionKarma", cultivationConversionKarmaAwarded);
        return new CompletedRunRecord(
            runId,
            seed,
            abilityLoadout.allAbilities().stream().map(Ability::id).toList(),
            activeTalentIds,
            currentHp,
            maxHp,
            nodesEntered,
            outcome,
            completedAtEpochMillis,
            false,
            extraDetails
        );
    }

    private void requireResolvingCategory(NodeCategory expectedCategory) {
        if (phase != RunPhase.RESOLVING_NODE) {
            throw new IllegalStateException(
                "Expected phase RESOLVING_NODE for " + expectedCategory + ", but was " + phase
            );
        }
        FloorMapGenerator.Node node = currentFloorMap().findNode(currentNodeId)
            .orElseThrow(() -> new IllegalStateException("Missing current node: " + currentNodeId));
        if (node.category() != expectedCategory) {
            throw new IllegalStateException(
                "Current node '" + currentNodeId + "' is " + node.category() + ", not " + expectedCategory
            );
        }
    }

    private void awardNodeCurrencies() {
        addCultivationPoints(config.baseCultivationPointsPerNode());
        earnRunKarma(config.baseKarmaPointsPerNode());
    }

    private void earnRunKarma(int amount) {
        if (amount == 0) {
            return;
        }
        karmaEarnedInRun = Math.addExact(karmaEarnedInRun, amount);
        metaProgression.earnKarma(amount);
    }

    private void offerRewardsFromPool(RewardQuality quality) {
        RewardSelector.RewardOffering offering = rewardSelector.selectRewards(
            realm.level(),
            quality,
            spiritRoots,
            abilityLoadout.ownedAbilityIds(),
            rewardPoolCatalog,
            random
        );
        if (offering.choices().isEmpty()) {
            completeCurrentNode();
            return;
        }
        pendingRewardOffering = offering;
        phase = RunPhase.AWAITING_REWARD_CLAIM;
    }

    private void completeCurrentNode() {
        FloorMapGenerator.FloorMap floorMap = currentFloorMap();
        if (floorMap.isEndNode(currentNodeId)) {
            if (currentFloor >= floorMaps.size()) {
                finalizeRun(RunOutcome.VICTORY);
                return;
            }
            currentFloor++;
            currentColumn = 0;
            currentNodeId = currentFloorMap().start().id();
        }
        phase = RunPhase.BETWEEN_NODES;
    }

    private void finalizeRun(RunOutcome finalOutcome) {
        pendingRewardOffering = null;
        outcome = finalOutcome;
        phase = RunPhase.COMPLETED;

        int outcomeKarma = finalOutcome == RunOutcome.VICTORY
            ? config.karmaPointsOnVictory()
            : config.karmaPointsOnDefeat();
        earnRunKarma(outcomeKarma);

        cultivationConversionKarmaAwarded = RealmProgression.cultivationToKarma(cultivationPoints);
        earnRunKarma(cultivationConversionKarmaAwarded);

        metaProgression.setInRun(false);
    }
}

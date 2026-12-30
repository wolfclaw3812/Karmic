package karmic.run;

import karmic.combat.CombatConfig;
import karmic.combat.CombatSession;
import karmic.combat.CombatStartDifficultyEffect;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemyEncounterKey;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.combat.EnemyEncounterPoolLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.SpiritGrowthEvent;
import karmic.engine.EngineContracts.SpiritGrowthMode;
import karmic.engine.EngineContracts.SpiritGrowthSpec;
import karmic.engine.EngineContracts.SpiritPercentTrigger;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.map.FloorMapGenerator;
import karmic.meta.CompletedRunRecord;
import karmic.meta.DifficultyModifierNode;
import karmic.meta.InProgressRunRecord;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.PermanentUpgradeNode;
import karmic.meta.PreRunUpgradeEffects;
import karmic.meta.RunOutcome;
import karmic.meta.UpgradeEffectInvocation;
import karmic.meta.UpgradeTree;
import karmic.run.NonCombatEncounterModels.EncounterKey;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
    public static final int OPENING_ENCOUNTER_ID = 4;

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
    private final Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools;
    private final Set<EncounterKey> initialOccurredEncounters;
    private final long mapGenerationRngState;
    private final Map<String, NodeContent> generatedContents;
    private final Map<String, Integer> assignedEncountersByNode;
    private final Set<String> revealedNodeIds;
    private final Set<EncounterKey> occurredEncounters;

    private int currentFloor;
    private int currentColumn;
    private String currentNodeId;
    private RunPhase phase;
    private RunOutcome outcome;

    private Realm realm;
    private final int bonusPassiveSlots;
    private int currentHp;
    private int maxHp;
    private double speed;
    private final Map<Element, Integer> spiritRoots;
    private int cultivationPoints;
    private int karmaEarnedInRun;
    private int cultivationConversionKarmaAwarded;
    private int difficultyModifierKarmaAwarded;
    private final AbilityLoadout abilityLoadout;
    private final EnumMap<SpiritCategory, Integer> spiritStacks = new EnumMap<>(SpiritCategory.class);
    private final Map<String, Double> abilityPotencyBonusPercent = new LinkedHashMap<>();

    private final List<String> nodesEntered;
    private final List<String> discardedRewardIds;
    private final List<RunEvent> runEvents;
    private RewardSelector.RewardOffering pendingRewardOffering;
    private final List<RewardGrantSpec> pendingRewardQueue = new ArrayList<>();
    private boolean pendingRewardCompletesNode;
    private EnemyEncounterKey pendingTriggeredEnemyEncounter;
    private List<RewardGrantSpec> pendingPostCombatRewardGrants = List.of();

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
        Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools
    ) {
        this(
            runId,
            initialState,
            metaProgression,
            random,
            config,
            rewardPoolCatalog,
            abilityCatalog,
            Objects.requireNonNull(floorEncounterPools, "floorEncounterPools must not be null"),
            Set.of(),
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
        this(
            runId,
            initialState,
            metaProgression,
            random,
            config,
            rewardPoolCatalog,
            abilityCatalog,
            null,
            Set.of(),
            nodeContentGenerator,
            recoveryHealModifier,
            rewardClaimHandler,
            breakthroughEffects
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
        Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools,
        Set<EncounterKey> initialOccurredEncounters,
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
        Objects.requireNonNull(initialOccurredEncounters, "initialOccurredEncounters must not be null");
        Objects.requireNonNull(nodeContentGenerator, "nodeContentGenerator must not be null");
        this.recoveryHealModifier = Objects.requireNonNull(recoveryHealModifier, "recoveryHealModifier must not be null");
        this.rewardClaimHandler = Objects.requireNonNull(rewardClaimHandler, "rewardClaimHandler must not be null");
        this.breakthroughEffects = new ArrayList<>(
            Objects.requireNonNull(breakthroughEffects, "breakthroughEffects must not be null")
        );
        this.rewardSelector = new RewardSelector();

        this.occurredEncounters = new LinkedHashSet<>();
        for (EncounterKey key : initialOccurredEncounters) {
            this.occurredEncounters.add(Objects.requireNonNull(key, "occurred encounter key must not be null"));
        }
        this.initialOccurredEncounters = Collections.unmodifiableSet(new LinkedHashSet<>(this.occurredEncounters));

        this.floorEncounterPools = copyFloorEncounterPools(floorEncounterPools);

        this.runId = runId;
        this.seed = initialState.seed();
        this.activeTalentIds = initialState.activeTalents().stream().map(Talent::id).toList();
        this.activeUpgradeIds = initialState.activeUpgrades().stream().map(PermanentUpgradeNode::id).toList();
        this.activeDifficultyModifierIds = Set.copyOf(initialState.activeDifficultyModifierIds());

        Realm baseInitialRealm = RealmProgression.realmForLevel(initialState.realm().level());
        this.bonusPassiveSlots = Math.max(0, initialState.realm().passiveSlots() - baseInitialRealm.passiveSlots());
        this.realm = RealmProgression.realmForLevel(initialState.realm().level(), this.bonusPassiveSlots);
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
        this.difficultyModifierKarmaAwarded = 0;
        this.abilityLoadout = AbilityLoadout.fromAbilityIds(
            this.realm,
            initialState.activeAbilityIds(),
            initialState.passiveAbilityIds(),
            this.abilityCatalog
        );

        this.mapGenerationRngState = random.state();
        FloorMapGenerator generator = new FloorMapGenerator();
        if (this.floorEncounterPools != null) {
            this.floorMaps = generator.generateRunMaps(
                config.totalFloors(),
                random,
                config.mapConfig(),
                config.nodeCategoryWeights(),
                floor -> NonCombatEncounterPoolLoader.countPossibleEncounters(
                    poolForFloor(floor),
                    occurredIdsForFloor(floor)
                )
            );
        } else {
            this.floorMaps = generator.generateRunMaps(
                config.totalFloors(),
                random,
                config.mapConfig(),
                config.nodeCategoryWeights()
            );
        }

        // Generate node contents for non-pool categories upfront (kept hidden until entry);
        // pool-backed ENCOUNTER nodes draw from remaining non-occurred floor events upon node entry
        // so unvisited event branches never consume events.
        this.generatedContents = new LinkedHashMap<>();
        this.assignedEncountersByNode = new LinkedHashMap<>();
        for (FloorMapGenerator.FloorMap floorMap : this.floorMaps) {
            int floor = floorMap.floor();
            for (FloorMapGenerator.Node node : floorMap.allNodes()) {
                if (floorMap.isStartNode(node.id())) {
                    continue;
                }
                if (this.floorEncounterPools != null && node.category() == NodeCategory.ENCOUNTER) {
                    continue;
                }
                NodeContent content = Objects.requireNonNull(
                    nodeContentGenerator.generate(floor, node, random),
                    "nodeContentGenerator returned null for " + node.id()
                );
                this.generatedContents.put(node.id(), content);
            }
        }
        this.revealedNodeIds = new LinkedHashSet<>();

        this.currentFloor = 1;
        this.currentColumn = 0;
        this.currentNodeId = this.floorMaps.get(0).start().id();
        this.phase = RunPhase.BETWEEN_NODES;
        this.outcome = null;
        this.nodesEntered = new ArrayList<>();
        this.discardedRewardIds = new ArrayList<>();
        this.runEvents = new ArrayList<>();
        this.pendingRewardOffering = null;
        this.pendingRewardCompletesNode = false;
        triggerOpeningEncounterIfPresent();
        if (!initialState.startingRewardIds().isEmpty()) {
            List<RewardGrantSpec> startingGrants = initialState.startingRewardIds().stream()
                .<RewardGrantSpec>map(RewardGrantSpec::specificReward)
                .toList();
            enqueueRewardGrants(startingGrants, false);
        }

        this.metaProgression.setInRun(true);
    }

    private void triggerOpeningEncounterIfPresent() {
        Integer openingId = this.config.floor1OpeningEncounterId();
        if (openingId == null || this.floorEncounterPools == null) {
            return;
        }
        EncounterKey openingKey = new EncounterKey(1, openingId);
        if (this.occurredEncounters.contains(openingKey)) {
            return;
        }
        NonCombatEncounterDefinition opening = null;
        for (NonCombatEncounterDefinition candidate : poolForFloor(1)) {
            if (candidate.id() == openingId) {
                opening = candidate;
                break;
            }
        }
        if (opening == null) {
            return;
        }
        String startNodeId = this.currentNodeId;
        NodeContent content = NodeContent.forNonCombatEncounter(startNodeId, 1, opening);
        this.generatedContents.put(startNodeId, content);
        this.assignedEncountersByNode.put(startNodeId, opening.id());
        this.occurredEncounters.add(openingKey);
        this.revealedNodeIds.add(startNodeId);
        this.nodesEntered.add(startNodeId);
        this.runEvents.add(RunEvent.nodeEntered(1, startNodeId, NodeCategory.ENCOUNTER.name()));
        this.phase = RunPhase.RESOLVING_NODE;
    }

    private RunSession(RestoredRunData restored, MetaProgressionState metaProgression) {
        this.runId = restored.runId();
        this.seed = restored.seed();
        this.metaProgression = metaProgression;
        this.random = restored.random();
        this.config = restored.config();
        this.rewardPoolCatalog = restored.rewardPoolCatalog();
        this.rewardSelector = new RewardSelector();
        this.abilityCatalog = restored.abilityCatalog();
        this.recoveryHealModifier = restored.recoveryHealModifier();
        this.rewardClaimHandler = restored.rewardClaimHandler();
        this.breakthroughEffects = new ArrayList<>(restored.breakthroughEffects());

        this.activeTalentIds = restored.activeTalentIds();
        this.activeUpgradeIds = restored.activeUpgradeIds();
        this.activeDifficultyModifierIds = restored.activeDifficultyModifierIds();

        this.floorMaps = restored.floorMaps();
        this.floorEncounterPools = restored.floorEncounterPools();
        this.initialOccurredEncounters = restored.initialOccurredEncounters();
        this.mapGenerationRngState = restored.mapGenerationRngState();
        this.generatedContents = new LinkedHashMap<>(restored.generatedContents());
        this.assignedEncountersByNode = new LinkedHashMap<>(restored.assignedEncountersByNode());
        this.revealedNodeIds = new LinkedHashSet<>(restored.revealedNodeIds());
        this.occurredEncounters = new LinkedHashSet<>(restored.occurredEncounters());

        this.currentFloor = restored.currentFloor();
        this.currentColumn = restored.currentColumn();
        this.currentNodeId = restored.currentNodeId();
        this.phase = restored.phase();
        this.outcome = null;

        this.realm = restored.realm();
        this.bonusPassiveSlots = restored.bonusPassiveSlots();
        this.currentHp = restored.currentHp();
        this.maxHp = restored.maxHp();
        this.speed = restored.speed();
        this.spiritRoots = new EnumMap<>(restored.spiritRoots());
        this.cultivationPoints = restored.cultivationPoints();
        this.karmaEarnedInRun = restored.karmaEarnedInRun();
        this.cultivationConversionKarmaAwarded = 0;
        this.difficultyModifierKarmaAwarded = 0;
        this.abilityLoadout = restored.abilityLoadout();
        this.spiritStacks.putAll(restored.spiritStacks());
        this.abilityPotencyBonusPercent.putAll(restored.abilityPotencyBonusPercent());

        this.nodesEntered = new ArrayList<>(restored.nodesEntered());
        this.discardedRewardIds = new ArrayList<>(restored.discardedRewardIds());
        this.runEvents = new ArrayList<>(restored.runEvents());
        this.pendingRewardOffering = restored.pendingRewardOffering();
        this.pendingRewardQueue.addAll(restored.pendingRewardQueue());
        this.pendingRewardCompletesNode = restored.pendingRewardCompletesNode();
        this.pendingTriggeredEnemyEncounter = restored.pendingTriggeredEnemyEncounter();
        this.pendingPostCombatRewardGrants = restored.pendingPostCombatRewardGrants();

        this.metaProgression.setInRun(true);
    }

    public static RunSession restore(
        InProgressRunRecord record,
        MetaProgressionState metaProgression,
        RunConfig config,
        RewardPoolCatalog rewardPoolCatalog,
        Map<String, Ability> abilityCatalog
    ) {
        return restore(
            record,
            metaProgression,
            config,
            rewardPoolCatalog,
            abilityCatalog,
            null,
            NodeContentGenerator.deferredPlaceholder(),
            RecoveryHealModifier.identity(),
            RewardClaimHandler.noOp(),
            List.of()
        );
    }

    public static RunSession restore(
        InProgressRunRecord record,
        MetaProgressionState metaProgression,
        RunConfig config,
        RewardPoolCatalog rewardPoolCatalog,
        Map<String, Ability> abilityCatalog,
        Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools
    ) {
        return restore(
            record,
            metaProgression,
            config,
            rewardPoolCatalog,
            abilityCatalog,
            Objects.requireNonNull(floorEncounterPools, "floorEncounterPools must not be null"),
            NodeContentGenerator.deferredPlaceholder(),
            RecoveryHealModifier.identity(),
            RewardClaimHandler.noOp(),
            List.of()
        );
    }

    public static RunSession restore(
        InProgressRunRecord record,
        MetaProgressionState metaProgression,
        RunConfig config,
        RewardPoolCatalog rewardPoolCatalog,
        Map<String, Ability> abilityCatalog,
        NodeContentGenerator nodeContentGenerator,
        RecoveryHealModifier recoveryHealModifier,
        RewardClaimHandler rewardClaimHandler,
        List<BreakthroughEffect> breakthroughEffects
    ) {
        return restore(
            record,
            metaProgression,
            config,
            rewardPoolCatalog,
            abilityCatalog,
            null,
            nodeContentGenerator,
            recoveryHealModifier,
            rewardClaimHandler,
            breakthroughEffects
        );
    }

    public static RunSession restore(
        InProgressRunRecord record,
        MetaProgressionState metaProgression,
        RunConfig config,
        RewardPoolCatalog rewardPoolCatalog,
        Map<String, Ability> abilityCatalog,
        Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools,
        NodeContentGenerator nodeContentGenerator,
        RecoveryHealModifier recoveryHealModifier,
        RewardClaimHandler rewardClaimHandler,
        List<BreakthroughEffect> breakthroughEffects
    ) {
        Objects.requireNonNull(record, "record must not be null");
        Objects.requireNonNull(metaProgression, "metaProgression must not be null");
        Objects.requireNonNull(config, "config must not be null");
        Objects.requireNonNull(rewardPoolCatalog, "rewardPoolCatalog must not be null");
        Map<String, Ability> copiedAbilities = Map.copyOf(
            Objects.requireNonNull(abilityCatalog, "abilityCatalog must not be null")
        );
        Objects.requireNonNull(nodeContentGenerator, "nodeContentGenerator must not be null");
        Objects.requireNonNull(recoveryHealModifier, "recoveryHealModifier must not be null");
        Objects.requireNonNull(rewardClaimHandler, "rewardClaimHandler must not be null");
        List<BreakthroughEffect> copiedBreakthroughEffects = List.copyOf(
            Objects.requireNonNull(breakthroughEffects, "breakthroughEffects must not be null")
        );
        Map<Integer, List<NonCombatEncounterDefinition>> copiedPools = copyFloorEncounterPools(floorEncounterPools);

        RestoredRunData restored = buildRestoredRunData(
            record,
            config,
            rewardPoolCatalog,
            copiedAbilities,
            copiedPools,
            nodeContentGenerator,
            recoveryHealModifier,
            rewardClaimHandler,
            copiedBreakthroughEffects
        );
        return new RunSession(restored, metaProgression);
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

    /**
     * Returns the non-combat encounter assigned to {@code nodeId} only after the player has entered it.
     */
    public Optional<NonCombatEncounterDefinition> revealedEncounter(String nodeId) {
        return revealedNodeContent(nodeId).flatMap(NodeContent::nonCombatEncounter);
    }

    /**
     * Returns all non-combat events (scoped by floor and encounter ID) that have occurred in this run.
     * An event is recorded only when the player enters its node.
     */
    public Set<EncounterKey> occurredEncounters() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(occurredEncounters));
    }

    public boolean hasEncounterOccurred(int floor, int encounterId) {
        return occurredEncounters.contains(new EncounterKey(floor, encounterId));
    }

    /**
     * Returns the number of remaining possible events on {@code floor} ({@code weight > 0} and not yet
     * occurred in this run), or {@link Integer#MAX_VALUE} when no floor encounter pools are configured.
     */
    public int possibleEncounterCount(int floor) {
        if (floor < 1 || floor > config.totalFloors()) {
            throw new IllegalArgumentException("floor must be between 1 and " + config.totalFloors());
        }
        if (floorEncounterPools == null) {
            return Integer.MAX_VALUE;
        }
        return NonCombatEncounterPoolLoader.countPossibleEncounters(
            poolForFloor(floor),
            occurredIdsForFloor(floor)
        );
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

    public int difficultyModifierKarmaAwarded() {
        return difficultyModifierKarmaAwarded;
    }

    public AbilityLoadout abilityLoadout() {
        return abilityLoadout;
    }

    public int spiritStacks(SpiritCategory category) {
        Objects.requireNonNull(category, "category must not be null");
        return spiritStacks.getOrDefault(category, 0);
    }

    public Map<SpiritCategory, Integer> spiritStacks() {
        return Map.copyOf(spiritStacks);
    }

    public double abilityPotencyBonusPercent(String abilityId) {
        Objects.requireNonNull(abilityId, "abilityId must not be null");
        return abilityPotencyBonusPercent.getOrDefault(abilityId, 0.0);
    }

    public Map<String, Double> abilityPotencyBonusPercent() {
        return Map.copyOf(abilityPotencyBonusPercent);
    }

    /**
     * Returns the enemy encounter assigned to a native {@code COMBAT} node only after the player has entered it.
     */
    public Optional<EnemyEncounterDefinition> revealedEnemyEncounter(String nodeId) {
        return revealedNodeContent(nodeId).flatMap(NodeContent::enemyEncounter);
    }

    /**
     * Returns whether {@code nodeId} on the current floor is not gated by an unavailable combat pool.
     */
    public boolean isCombatNodeAvailable(String nodeId) {
        NodeContent content = generatedContents.get(nodeId);
        return content == null || !content.isCombatUnavailable();
    }

    public PlayerCombatSetup toPlayerCombatSetup(String name, int baseQiDrawCount) {
        return new PlayerCombatSetup(
            name,
            currentHp,
            maxHp,
            speed,
            spiritRoots,
            baseQiDrawCount,
            abilityLoadout.activeAbilities(),
            abilityLoadout.passiveAbilities(),
            spiritStacks,
            abilityPotencyBonusPercent
        );
    }

    /**
     * Resolves the enemy encounter for the currently active combat (either a native {@code COMBAT} node
     * or a triggered enemy encounter from {@code pendingTriggeredEnemyEncounter}, including {@code weight == 0}
     * encounters).
     */
    public EnemyEncounterDefinition resolveActiveEnemyEncounter(
        Map<Integer, List<EnemyEncounterDefinition>> floorEnemyPools
    ) {
        Objects.requireNonNull(floorEnemyPools, "floorEnemyPools must not be null");
        if (phase != RunPhase.RESOLVING_NODE) {
            throw new IllegalStateException(
                "Combat can only start while resolving a node; current phase is " + phase
            );
        }
        FloorMapGenerator.Node currentNode = currentFloorMap().findNode(currentNodeId)
            .orElseThrow(() -> new IllegalStateException("Missing current node: " + currentNodeId));
        if (currentNode.category() != null && currentNode.category().isCombat()) {
            NodeContent content = revealedNodeContent(currentNodeId)
                .orElseThrow(() -> new IllegalStateException(
                    "Current combat node has no revealed content: " + currentNodeId
                ));
            EnemyEncounterDefinition encounter = content.enemyEncounter()
                .orElseThrow(() -> new IllegalStateException(
                    content.combatUnavailableReason().orElse(
                        "Current combat node has no selected enemy encounter: " + currentNodeId
                    )
                ));
            if (content.floor() != currentFloor || content.category() != currentNode.category()) {
                throw new IllegalStateException("Current node content does not match the active combat node");
            }
            return encounter;
        }
        if (currentNode.category() == NodeCategory.ENCOUNTER && pendingTriggeredEnemyEncounter != null) {
            EnemyEncounterKey key = pendingTriggeredEnemyEncounter;
            List<EnemyEncounterDefinition> targetPool =
                floorEnemyPools.getOrDefault(key.floor(), List.of());
            return EnemyEncounterPoolLoader.findById(targetPool, key.id())
                .orElseThrow(() -> new IllegalStateException(
                    "Triggered enemy encounter " + key.id() + " on floor " + key.floor()
                        + " was not found in loaded enemy encounter pools"
                ));
        }
        throw new IllegalStateException(
            "Current node '" + currentNodeId + "' is " + currentNode.category() + ", not COMBAT"
        );
    }

    /**
     * Creates an unstarted {@link CombatSession} for the active combat node or triggered encounter fight,
     * wiring this run's seeded {@link GameRandom}, player setup, and active battle-start difficulty modifiers.
     */
    public CombatSession createCombatSession(
        String playerName,
        CombatConfig combatConfig,
        EffectRegistries registries,
        Map<Integer, EnemyTemplate> enemyTemplates,
        Map<Integer, List<EnemyEncounterDefinition>> floorEnemyPools,
        WarningLog warningLog
    ) {
        Objects.requireNonNull(playerName, "playerName must not be null");
        Objects.requireNonNull(combatConfig, "combatConfig must not be null");
        Objects.requireNonNull(registries, "registries must not be null");
        Objects.requireNonNull(enemyTemplates, "enemyTemplates must not be null");
        EnemyEncounterDefinition encounter = resolveActiveEnemyEncounter(floorEnemyPools);
        List<CombatStartDifficultyEffect.Invocation> difficultyEffects =
            resolveCombatStartDifficultyEffects(registries);
        return new CombatSession(
            combatConfig,
            registries,
            random,
            toPlayerCombatSetup(playerName, combatConfig.baseQiDrawnForRealm(realm.level())),
            encounter,
            enemyTemplates,
            Map.of(),
            warningLog,
            difficultyEffects
        );
    }

    /**
     * Creates and immediately starts a {@link CombatSession} for the active combat node or triggered fight.
     */
    public CombatSession startCombatSession(
        String playerName,
        CombatConfig combatConfig,
        EffectRegistries registries,
        Map<Integer, EnemyTemplate> enemyTemplates,
        Map<Integer, List<EnemyEncounterDefinition>> floorEnemyPools,
        WarningLog warningLog
    ) {
        CombatSession session = createCombatSession(
            playerName,
            combatConfig,
            registries,
            enemyTemplates,
            floorEnemyPools,
            warningLog
        );
        session.startCombat();
        return session;
    }

    private List<CombatStartDifficultyEffect.Invocation> resolveCombatStartDifficultyEffects(
        EffectRegistries registries
    ) {
        if (activeDifficultyModifierIds.isEmpty()) {
            return List.of();
        }
        UpgradeTree upgradeTree = metaProgression.upgradeTree();
        List<DifficultyModifierNode> activeModifiers = new ArrayList<>();
        for (DifficultyModifierNode modifier : upgradeTree.difficultyModifiers()) {
            if (activeDifficultyModifierIds.contains(modifier.id())) {
                activeModifiers.add(modifier);
            }
        }
        if (activeModifiers.size() != activeDifficultyModifierIds.size()) {
            for (String modifierId : activeDifficultyModifierIds) {
                if (upgradeTree.findDifficultyModifier(modifierId).isEmpty()) {
                    throw new IllegalStateException(
                        "Active difficulty modifier is not loaded: " + modifierId
                    );
                }
            }
        }
        List<CombatStartDifficultyEffect.Invocation> invocations = new ArrayList<>();
        for (DifficultyModifierNode modifier : activeModifiers) {
            for (UpgradeEffectInvocation invocation : modifier.effects()) {
                var definition = registries.upgradeAndModifier().find(invocation.effectId())
                    .orElseThrow(() -> new IllegalStateException(
                        "Unregistered difficulty modifier effect: " + invocation.effectId()
                    ));
                if (definition instanceof CombatStartDifficultyEffect) {
                    invocations.add(new CombatStartDifficultyEffect.Invocation(
                        invocation.effectId(),
                        invocation.params()
                    ));
                }
            }
        }
        return List.copyOf(invocations);
    }

    public List<String> nodesEntered() {
        return List.copyOf(nodesEntered);
    }

    public List<String> discardedRewardIds() {
        return List.copyOf(discardedRewardIds);
    }

    /**
     * Chronological run timeline: nodes entered, abilities gained/overwritten, rewards claimed/declined,
     * and Breakthroughs.
     */
    public List<RunEvent> runEvents() {
        return List.copyOf(runEvents);
    }

    public Optional<RewardSelector.RewardOffering> pendingRewardOffering() {
        return Optional.ofNullable(pendingRewardOffering);
    }

    public List<RewardGrantSpec> pendingRewardQueue() {
        return List.copyOf(pendingRewardQueue);
    }

    public boolean pendingRewardCompletesNode() {
        return pendingRewardCompletesNode;
    }

    public Optional<EnemyEncounterKey> pendingTriggeredEnemyEncounter() {
        return Optional.ofNullable(pendingTriggeredEnemyEncounter);
    }

    public Optional<Integer> pendingTriggeredEnemyEncounterId() {
        return Optional.ofNullable(pendingTriggeredEnemyEncounter).map(EnemyEncounterKey::id);
    }

    public List<RewardGrantSpec> pendingPostCombatRewardGrants() {
        return List.copyOf(pendingPostCombatRewardGrants);
    }

    public List<Reward> pendingTriggeredEncounterRewards() {
        if (pendingPostCombatRewardGrants.size() == 1
            && pendingPostCombatRewardGrants.get(0) instanceof RewardGrantSpec.FixedChoices fixed) {
            return fixed.choices();
        }
        return List.of();
    }

    public List<String> activeTalentIds() {
        return activeTalentIds;
    }

    public List<String> activeUpgradeIds() {
        return activeUpgradeIds;
    }

    public Set<String> activeDifficultyModifierIds() {
        return activeDifficultyModifierIds;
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

    /** Developer-mode helper: sets player Max HP ({@code >= 1}) and clamps current HP to it. */
    public void devSetMaxHp(int newMaxHp) {
        if (newMaxHp < 1) {
            throw new IllegalArgumentException("maxHp must be >= 1");
        }
        maxHp = newMaxHp;
        currentHp = Math.min(currentHp, maxHp);
    }

    /** Developer-mode helper: sets player current HP clamped to {@code [1, maxHp]}. */
    public void devSetCurrentHp(int newCurrentHp) {
        if (newCurrentHp < 1) {
            throw new IllegalArgumentException("currentHp must be >= 1");
        }
        currentHp = Math.min(maxHp, newCurrentHp);
    }

    /** Developer-mode helper: sets player Speed ({@code >= 0}, finite). */
    public void devSetSpeed(double newSpeed) {
        if (!Double.isFinite(newSpeed) || newSpeed < 0.0) {
            throw new IllegalArgumentException("speed must be finite and >= 0");
        }
        speed = newSpeed;
    }

    /** Developer-mode helper: sets player Cultivation Points ({@code >= 0}). */
    public void devSetCultivationPoints(int newCultivationPoints) {
        if (newCultivationPoints < 0) {
            throw new IllegalArgumentException("cultivationPoints must be >= 0");
        }
        cultivationPoints = newCultivationPoints;
    }

    /** Developer-mode helper: sets a Spirit Root value, clamped to the valid Spirit Root range. */
    public void devSetSpiritRoot(Element element, int value) {
        setSpiritRoot(element, value);
    }

    /** Developer-mode helper: sets global Spirit stacks ({@code >= 0}) for the given category. */
    public void devSetSpiritStacks(SpiritCategory category, int value) {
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

    /**
     * Permanently increases max HP for this run only (never persisted to meta-progression)
     * and grants the same amount as current HP, clamped to max HP.
     */
    public void increaseMaxHp(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Max HP increase must be non-negative");
        }
        maxHp = Math.addExact(maxHp, amount);
        currentHp = Math.min(maxHp, Math.addExact(currentHp, amount));
    }

    public void healHp(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Heal amount must be non-negative");
        }
        currentHp = Math.min(maxHp, Math.addExact(currentHp, amount));
    }

    public void healHpPercent(double fraction) {
        if (!Double.isFinite(fraction) || fraction < 0.0 || fraction > 1.0) {
            throw new IllegalArgumentException("Heal fraction must be finite and in [0, 1]");
        }
        int amount = (int) Math.floor(maxHp * fraction);
        healHp(amount);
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

        NodeContent content = generatedContents.get(targetNode.id());
        if (content != null) {
            content.combatUnavailableReason().ifPresent(reason -> {
                throw new IllegalStateException(reason);
            });
        }
        if (targetNode.category() == NodeCategory.ENCOUNTER) {
            if (floorEncounterPools != null && content == null) {
                NonCombatEncounterDefinition encounter = NonCombatEncounterPoolLoader
                    .selectWeighted(poolForFloor(currentFloor), occurredIdsForFloor(currentFloor), random)
                    .orElseThrow(() -> new IllegalStateException(
                        "No eligible non-combat encounter remaining on floor " + currentFloor
                            + " for node " + targetNode.id()
                    ));
                content = NodeContent.forNonCombatEncounter(targetNode.id(), currentFloor, encounter);
                generatedContents.put(targetNode.id(), content);
                assignedEncountersByNode.put(targetNode.id(), encounter.id());
            }
            if (content != null) {
                Optional<Integer> encounterId = content.encounterId();
                if (encounterId.isPresent()) {
                    EncounterKey key = new EncounterKey(currentFloor, encounterId.get());
                    if (occurredEncounters.contains(key)) {
                        throw new IllegalStateException(
                            "Event " + key.id() + " on floor " + key.floor() + " has already occurred in this run"
                        );
                    }
                    occurredEncounters.add(key);
                }
            }
        }

        currentNodeId = targetNode.id();
        currentColumn = targetNode.column();
        revealedNodeIds.add(targetNode.id());
        nodesEntered.add(targetNode.id());
        runEvents.add(RunEvent.nodeEntered(currentFloor, targetNode.id(), targetNode.category().name()));
        phase = RunPhase.RESOLVING_NODE;

        switch (targetNode.category()) {
            case COMBAT, BOSS, ENCOUNTER -> {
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
        if (phase != RunPhase.RESOLVING_NODE) {
            throw new IllegalStateException(
                "Expected phase RESOLVING_NODE for combat resolution, but was " + phase
            );
        }
        FloorMapGenerator.Node node = currentFloorMap().findNode(currentNodeId)
            .orElseThrow(() -> new IllegalStateException("Missing current node: " + currentNodeId));
        boolean triggeredFromEncounter = isCurrentEncounterNode(node)
            && pendingTriggeredEnemyEncounter != null;
        if ((node.category() == null || !node.category().isCombat()) && !triggeredFromEncounter) {
            throw new IllegalStateException(
                "Current node '" + currentNodeId + "' is " + node.category() + ", not COMBAT or BOSS"
            );
        }

        List<RewardGrantSpec> postCombatGrants = triggeredFromEncounter
            ? pendingPostCombatRewardGrants
            : List.of();
        pendingTriggeredEnemyEncounter = null;
        pendingPostCombatRewardGrants = List.of();

        if (!resolution.victory()) {
            currentHp = 0;
            finalizeRun(RunOutcome.DEFEAT);
            return;
        }

        if (resolution.permanentMaxHpDelta() > 0) {
            maxHp = Math.addExact(maxHp, resolution.permanentMaxHpDelta());
        }
        currentHp = Math.min(maxHp, resolution.resultingHp());
        applySpiritCombatCompletionGrowth(resolution);
        awardNodeCurrencies();

        RewardQuality combatRewardQuality = node.category() == NodeCategory.BOSS
            ? RewardQuality.EXCEPTIONAL
            : RewardQuality.MEDIUM;
        List<RewardGrantSpec> victoryGrants = new ArrayList<>(1 + postCombatGrants.size());
        victoryGrants.add(RewardGrantSpec.realmQualityPool(
            null,
            combatRewardQuality,
            RewardSelector.MAX_REWARD_CHOICES
        ));
        victoryGrants.addAll(postCombatGrants);
        enqueueRewardGrants(victoryGrants, true);
    }

    /**
     * Resolves the currently active non-combat encounter node by executing the chosen option's
     * effects via {@code resolver} using this run's deterministic {@link GameRandom}.
     */
    public EncounterResolution resolveEncounterOption(int optionId, EncounterOptionResolver resolver) {
        Objects.requireNonNull(resolver, "resolver must not be null");
        requireResolvingCategory(NodeCategory.ENCOUNTER);
        if (pendingTriggeredEnemyEncounter != null) {
            throw new IllegalStateException(
                "Encounter node already triggered enemy encounter " + pendingTriggeredEnemyEncounter
                    + "; call resolveCombat instead"
            );
        }
        NonCombatEncounterDefinition encounter = revealedEncounter(currentNodeId)
            .orElseThrow(() -> new IllegalStateException(
                "Active ENCOUNTER node '" + currentNodeId + "' has no assigned NonCombatEncounterDefinition"
            ));
        EncounterResolution resolution = resolver.resolveOption(encounter, optionId, currentFloor, random);
        resolveEncounter(resolution);
        return resolution;
    }

    public void resolveEncounter(EncounterResolution resolution) {
        Objects.requireNonNull(resolution, "resolution must not be null");
        requireResolvingCategory(NodeCategory.ENCOUNTER);
        if (pendingTriggeredEnemyEncounter != null) {
            throw new IllegalStateException(
                "Encounter node already triggered enemy encounter " + pendingTriggeredEnemyEncounter
                    + "; call resolveCombat instead"
            );
        }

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

        if (resolution.triggersEnemyEncounter()) {
            pendingTriggeredEnemyEncounter = resolution.triggeredEnemyEncounterKey(currentFloor).orElseThrow();
            pendingPostCombatRewardGrants = resolution.postCombatRewardGrants();
            if (!resolution.preCombatRewardGrants().isEmpty()) {
                enqueueRewardGrants(resolution.preCombatRewardGrants(), false);
            }
            return;
        }

        awardNodeCurrencies();
        enqueueRewardGrants(resolution.preCombatRewardGrants(), true);
    }

    /**
     * Offers a standalone reward selection (for example, from a BreakthroughEffect)
     * without tying reward resolution to map node completion.
     */
    public void offerStandaloneRewards(RewardQuality quality) {
        Objects.requireNonNull(quality, "quality must not be null");
        if (!canManage()) {
            throw new IllegalStateException(
                "Standalone rewards can only be offered between nodes (phase: " + phase + ")"
            );
        }
        RewardSelector.RewardOffering offering = rewardSelector.selectRewards(
            realm.level(),
            quality,
            spiritRoots,
            abilityLoadout.ownedAbilityIds(),
            rewardPoolCatalog,
            random
        );
        if (offering.choices().isEmpty()) {
            return;
        }
        pendingRewardOffering = offering;
        pendingRewardCompletesNode = false;
        phase = RunPhase.AWAITING_REWARD_CLAIM;
    }

    public void claimReward(String rewardId) {
        claimReward(rewardId, null);
    }

    /**
     * Claims one offered reward (equipping an ability into an empty slot or overwriting a matching-type slot)
     * and permanently discards all unaccepted offers. Completes the current node only if the offering
     * originated from node resolution.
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
            Ability replaced = abilityLoadout.acceptAbility(ability, overwriteSlotIndex);
            abilityPotencyBonusPercent.keySet().retainAll(abilityLoadout.ownedAbilityIds());
            runEvents.add(RunEvent.abilityGained(currentFloor, ability.id(), replaced == null ? null : replaced.id()));
        } else {
            if (overwriteSlotIndex != null) {
                throw new IllegalArgumentException("overwriteSlotIndex is only valid when claiming an ability");
            }
            rewardClaimHandler.onClaimNonAbilityReward(this, chosen);
            runEvents.add(RunEvent.rewardClaimed(currentFloor, chosen.id()));
        }

        for (Reward offer : pendingRewardOffering.choices()) {
            if (!offer.id().equals(chosen.id())) {
                discardedRewardIds.add(offer.id());
            }
        }
        finishPendingRewardClaim();
    }

    /**
     * Declines all offered rewards, permanently discarding them. Completes the current node
     * only if the offering originated from node resolution.
     */
    public void declineRewards() {
        if (phase != RunPhase.AWAITING_REWARD_CLAIM || pendingRewardOffering == null) {
            throw new IllegalStateException("No reward offering is awaiting claim");
        }
        List<String> declined = new ArrayList<>();
        for (Reward offer : pendingRewardOffering.choices()) {
            discardedRewardIds.add(offer.id());
            declined.add(offer.id());
        }
        runEvents.add(RunEvent.rewardsDeclined(currentFloor, declined));
        finishPendingRewardClaim();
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
        realm = RealmProgression.realmForLevel(nextLevel, bonusPassiveSlots);
        runEvents.add(RunEvent.breakthrough(currentFloor, nextLevel));
        // 2. Update HP: newMaxHP = oldMaxHP * 2, currentHP = min(newMaxHP, currentHP + floor(newMaxHP * 0.5)).
        maxHp = Math.multiplyExact(maxHp, 2);
        currentHp = Math.min(maxHp, currentHp + (maxHp / 2));
        // 3. Update slot capacities per RealmSlotConfig.
        abilityLoadout.upgradeRealm(realm);
        // 4. Trigger any active Breakthrough effects after state updates complete.
        for (BreakthroughEffect effect : List.copyOf(breakthroughEffects)) {
            effect.onBreakthrough(this, previousLevel, nextLevel);
        }
        // 5. Offer up to 3 choices from the new Realm's Exceptional pool. If an effect already
        // opened a reward offering, queue this one to follow it.
        RewardGrantSpec breakthroughReward = RewardGrantSpec.realmQualityPool(
            nextLevel,
            RewardQuality.EXCEPTIONAL,
            RewardSelector.MAX_REWARD_CHOICES
        );
        if (phase == RunPhase.AWAITING_REWARD_CLAIM) {
            pendingRewardQueue.add(breakthroughReward);
        } else if (canManage()) {
            enqueueRewardGrants(List.of(breakthroughReward), false);
        }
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
        if (bonusPassiveSlots > 0) {
            extraState.put("bonusPassiveSlots", bonusPassiveSlots);
        }
        extraState.put("mapGenerationRngState", mapGenerationRngState);
        extraState.put("currentRngState", random.state());
        if (!initialOccurredEncounters.isEmpty()) {
            extraState.put("initialOccurredEncounters", serializeEncounterKeys(initialOccurredEncounters));
        }
        extraState.put("revealedNodeIds", List.copyOf(revealedNodeIds));
        if (!assignedEncountersByNode.isEmpty()) {
            extraState.put("assignedEncountersByNode", Collections.unmodifiableMap(new LinkedHashMap<>(assignedEncountersByNode)));
        }
        extraState.put("discardedRewardIds", List.copyOf(discardedRewardIds));
        extraState.put("runEvents", RunEvent.toMaps(runEvents));
        extraState.put("occurredEncounters", serializeEncounterKeys(occurredEncounters));
        Map<String, Integer> serializedSpirit = new LinkedHashMap<>();
        for (Map.Entry<SpiritCategory, Integer> entry : spiritStacks.entrySet()) {
            if (entry.getValue() > 0) {
                serializedSpirit.put(entry.getKey().name(), entry.getValue());
            }
        }
        extraState.put("spiritStacks", serializedSpirit);
        extraState.put("abilityPotencyBonusPercent", Map.copyOf(abilityPotencyBonusPercent));
        if (pendingRewardOffering != null) {
            extraState.put("pendingRewardOffering", serializeRewardOffering(pendingRewardOffering));
            extraState.put("pendingRewardCompletesNode", pendingRewardCompletesNode);
            if (!pendingRewardQueue.isEmpty()) {
                extraState.put("pendingRewardQueue", serializeRewardGrantSpecs(pendingRewardQueue));
            }
        }
        if (pendingTriggeredEnemyEncounter != null) {
            extraState.put("pendingTriggeredEnemyEncounterId", pendingTriggeredEnemyEncounter.id());
            extraState.put("pendingTriggeredEnemyEncounterFloor", pendingTriggeredEnemyEncounter.floor());
            if (!pendingPostCombatRewardGrants.isEmpty()) {
                extraState.put(
                    "pendingPostCombatRewardGrants",
                    serializeRewardGrantSpecs(pendingPostCombatRewardGrants)
                );
            }
        }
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
        extraDetails.put("difficultyModifierKarma", difficultyModifierKarmaAwarded);
        extraDetails.put("occurredEncounters", serializeEncounterKeys(occurredEncounters));
        extraDetails.put("runEvents", RunEvent.toMaps(runEvents));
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

    private boolean isCurrentEncounterNode(FloorMapGenerator.Node node) {
        return node.category() == NodeCategory.ENCOUNTER
            || (currentFloorMap().isStartNode(node.id()) && revealedEncounter(node.id()).isPresent());
    }

    private void requireResolvingCategory(NodeCategory expectedCategory) {
        if (phase != RunPhase.RESOLVING_NODE) {
            throw new IllegalStateException(
                "Expected phase RESOLVING_NODE for " + expectedCategory + ", but was " + phase
            );
        }
        FloorMapGenerator.Node node = currentFloorMap().findNode(currentNodeId)
            .orElseThrow(() -> new IllegalStateException("Missing current node: " + currentNodeId));
        if (expectedCategory == NodeCategory.ENCOUNTER && isCurrentEncounterNode(node)) {
            return;
        }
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
        enqueueRewardGrants(
            List.of(RewardGrantSpec.realmQualityPool(null, quality, RewardSelector.MAX_REWARD_CHOICES)),
            true
        );
    }

    private void enqueueRewardGrants(List<RewardGrantSpec> grants, boolean completesNode) {
        pendingRewardQueue.clear();
        pendingRewardQueue.addAll(grants);
        pendingRewardCompletesNode = completesNode;
        advanceRewardQueueOrFinish();
    }

    private void finishPendingRewardClaim() {
        advanceRewardQueueOrFinish();
    }

    private void advanceRewardQueueOrFinish() {
        while (!pendingRewardQueue.isEmpty()) {
            RewardGrantSpec nextSpec = pendingRewardQueue.removeFirst();
            RewardSelector.RewardOffering offering = materializeRewardGrant(nextSpec);
            if (!offering.choices().isEmpty()) {
                pendingRewardOffering = offering;
                phase = RunPhase.AWAITING_REWARD_CLAIM;
                return;
            }
        }
        boolean completesNode = pendingRewardCompletesNode;
        pendingRewardOffering = null;
        pendingRewardCompletesNode = false;
        if (completesNode) {
            completeCurrentNode();
        } else if (pendingTriggeredEnemyEncounter != null) {
            phase = RunPhase.RESOLVING_NODE;
        } else {
            phase = RunPhase.BETWEEN_NODES;
        }
    }

    private RewardSelector.RewardOffering materializeRewardGrant(RewardGrantSpec spec) {
        Set<String> ownedIds = abilityLoadout.ownedAbilityIds();
        return switch (spec) {
            case RewardGrantSpec.SpecificReward specific -> {
                String id = specific.rewardId();
                if (abilityCatalog.containsKey(id) && ownedIds.contains(id)) {
                    yield rewardSelector.selectFromBackupPool(
                        realm.level(),
                        RewardQuality.LOW,
                        1,
                        spiritRoots,
                        ownedIds,
                        rewardPoolCatalog,
                        random
                    );
                }
                if (rewardClaimHandler instanceof CatalogRewardClaimHandler typed
                    && !abilityCatalog.containsKey(id)
                    && !typed.rewardsById().containsKey(id)) {
                    throw new IllegalStateException(
                        "Specific reward '" + id + "' is missing from both ability and non-ability reward catalogs"
                    );
                }
                Reward reward = new Reward(id, 1.0, Map.of());
                yield new RewardSelector.RewardOffering(realm.level(), RewardQuality.LOW, false, List.of(reward));
            }
            case RewardGrantSpec.RealmQualityPool pool -> rewardSelector.selectRewards(
                realm.level(),
                pool.explicitRealm(),
                pool.quality(),
                pool.count(),
                spiritRoots,
                ownedIds,
                rewardPoolCatalog,
                random
            );
            case RewardGrantSpec.NamedCsvPool csvPool -> rewardSelector.selectRewardsFromPool(
                realm.level(),
                csvPool.poolFile(),
                csvPool.count(),
                spiritRoots,
                ownedIds,
                rewardPoolCatalog,
                random
            );
            case RewardGrantSpec.FixedChoices fixed -> {
                List<Reward> eligible = fixed.choices().stream()
                    .filter(r -> !(abilityCatalog.containsKey(r.id()) && ownedIds.contains(r.id())))
                    .toList();
                if (eligible.isEmpty()) {
                    yield rewardSelector.selectFromBackupPool(
                        realm.level(),
                        fixed.quality(),
                        1,
                        spiritRoots,
                        ownedIds,
                        rewardPoolCatalog,
                        random
                    );
                }
                yield new RewardSelector.RewardOffering(realm.level(), fixed.quality(), false, eligible);
            }
        };
    }

    private void completeCurrentNode() {
        applySpiritMilestoneGrowth(SpiritGrowthEvent.ON_NODE_COMPLETED);
        FloorMapGenerator.FloorMap floorMap = currentFloorMap();
        if (floorMap.isEndNode(currentNodeId)) {
            applySpiritMilestoneGrowth(SpiritGrowthEvent.ON_FLOOR_COMPLETED);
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

    private void applySpiritCombatCompletionGrowth(CombatResolution resolution) {
        applySpiritMilestoneGrowth(SpiritGrowthEvent.ON_COMBAT_COMPLETED);
        double endHpPercent = maxHp > 0 ? (100.0 * currentHp) / maxHp : 0.0;
        for (Ability ability : abilityLoadout.allAbilities()) {
            SpiritGrowthSpec spec = ability.runGrowth();
            if (spec == null || spec.mode() != SpiritGrowthMode.INDIVIDUAL_PERCENT) {
                continue;
            }
            for (SpiritPercentTrigger trigger : spec.triggers()) {
                if (trigger.event() == SpiritGrowthEvent.ON_ENEMY_DEFEATED_BY_ABILITY
                    && resolution.abilitiesThatDefeatedEnemy().contains(ability.id())) {
                    abilityPotencyBonusPercent.merge(ability.id(), trigger.percentBonus(), Double::sum);
                } else if (trigger.event() == SpiritGrowthEvent.ON_COMBAT_ENDED_ABOVE_HP_PERCENT
                    && trigger.threshold() != null
                    && endHpPercent >= trigger.threshold()) {
                    abilityPotencyBonusPercent.merge(ability.id(), trigger.percentBonus(), Double::sum);
                }
            }
        }
    }

    private void applySpiritMilestoneGrowth(SpiritGrowthEvent milestoneEvent) {
        Set<SpiritCategory> awardedCategories = java.util.EnumSet.noneOf(SpiritCategory.class);
        for (Ability ability : abilityLoadout.allAbilities()) {
            SpiritGrowthSpec spec = ability.runGrowth();
            if (spec == null) {
                continue;
            }
            if (spec.mode() == SpiritGrowthMode.GLOBAL) {
                if (spec.trigger() == milestoneEvent && awardedCategories.add(spec.category())) {
                    // Capped at +1 of each category per completion across all equipped cards.
                    spiritStacks.merge(spec.category(), 1, Integer::sum);
                }
            } else if (spec.mode() == SpiritGrowthMode.INDIVIDUAL_PERCENT) {
                for (SpiritPercentTrigger trigger : spec.triggers()) {
                    if (trigger.event() == milestoneEvent) {
                        abilityPotencyBonusPercent.merge(ability.id(), trigger.percentBonus(), Double::sum);
                    }
                }
            }
        }
    }

    private void finalizeRun(RunOutcome finalOutcome) {
        pendingRewardOffering = null;
        pendingRewardQueue.clear();
        pendingRewardCompletesNode = false;
        pendingTriggeredEnemyEncounter = null;
        pendingPostCombatRewardGrants = List.of();
        outcome = finalOutcome;
        phase = RunPhase.COMPLETED;

        int outcomeKarma = finalOutcome == RunOutcome.VICTORY
            ? config.karmaPointsOnVictory()
            : config.karmaPointsOnDefeat();
        earnRunKarma(outcomeKarma);

        cultivationConversionKarmaAwarded = RealmProgression.cultivationToKarma(cultivationPoints);
        earnRunKarma(cultivationConversionKarmaAwarded);

        double difficultyMultiplier = PreRunUpgradeEffects.difficultyModifierKarmaMultiplier(
            activeDifficultyModifierIds,
            metaProgression.upgradeTree()
        );
        if (difficultyMultiplier > 1.0 && karmaEarnedInRun > 0) {
            int boostedTotal = (int) Math.floor(karmaEarnedInRun * difficultyMultiplier);
            difficultyModifierKarmaAwarded = Math.max(0, boostedTotal - karmaEarnedInRun);
            earnRunKarma(difficultyModifierKarmaAwarded);
        } else {
            difficultyModifierKarmaAwarded = 0;
        }

        metaProgression.setInRun(false);
    }

    private List<NonCombatEncounterDefinition> poolForFloor(int floor) {
        if (floorEncounterPools == null) {
            return List.of();
        }
        return floorEncounterPools.getOrDefault(floor, List.of());
    }

    private Set<Integer> occurredIdsForFloor(int floor) {
        return occurredIdsForFloor(occurredEncounters, floor);
    }

    private static Set<Integer> occurredIdsForFloor(Collection<EncounterKey> keys, int floor) {
        Set<Integer> ids = new HashSet<>();
        for (EncounterKey key : keys) {
            if (key.floor() == floor) {
                ids.add(key.id());
            }
        }
        return ids;
    }

    private static Map<Integer, List<NonCombatEncounterDefinition>> copyFloorEncounterPools(
        Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools
    ) {
        if (floorEncounterPools == null) {
            return null;
        }
        Map<Integer, List<NonCombatEncounterDefinition>> copiedPools = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<NonCombatEncounterDefinition>> entry : floorEncounterPools.entrySet()) {
            Integer floor = Objects.requireNonNull(entry.getKey(), "floor key must not be null");
            List<NonCombatEncounterDefinition> pool = Objects.requireNonNull(
                entry.getValue(),
                "encounter pool for floor " + floor + " must not be null"
            );
            copiedPools.put(floor, List.copyOf(pool));
        }
        return Collections.unmodifiableMap(copiedPools);
    }

    private static List<Map<String, Integer>> serializeEncounterKeys(Collection<EncounterKey> keys) {
        List<Map<String, Integer>> serialized = new ArrayList<>(keys.size());
        for (EncounterKey key : keys) {
            Map<String, Integer> item = new LinkedHashMap<>();
            item.put("floor", key.floor());
            item.put("id", key.id());
            serialized.add(Collections.unmodifiableMap(item));
        }
        return List.copyOf(serialized);
    }

    private static Map<String, Object> serializeRewardOffering(RewardSelector.RewardOffering offering) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("realm", offering.realm());
        map.put("quality", offering.quality().name());
        map.put("usedBackupPool", offering.usedBackupPool());
        map.put("choices", serializeRewards(offering.choices()));
        return Collections.unmodifiableMap(map);
    }

    private static List<Map<String, Object>> serializeRewards(List<Reward> rewards) {
        List<Map<String, Object>> serialized = new ArrayList<>(rewards.size());
        for (Reward reward : rewards) {
            Map<String, Double> modifiers = new LinkedHashMap<>();
            for (Element element : Element.values()) {
                if (reward.elementModifiers().containsKey(element)) {
                    modifiers.put(element.name(), reward.elementModifiers().get(element));
                }
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", reward.id());
            item.put("baseDropRate", reward.baseDropRate());
            item.put("elementModifiers", Collections.unmodifiableMap(modifiers));
            serialized.add(Collections.unmodifiableMap(item));
        }
        return List.copyOf(serialized);
    }

    private static List<Map<String, Object>> serializeRewardGrantSpecs(List<RewardGrantSpec> specs) {
        List<Map<String, Object>> serialized = new ArrayList<>(specs.size());
        for (RewardGrantSpec spec : specs) {
            Map<String, Object> map = new LinkedHashMap<>();
            switch (spec) {
                case RewardGrantSpec.SpecificReward specific -> {
                    map.put("kind", "specific_reward");
                    map.put("rewardId", specific.rewardId());
                }
                case RewardGrantSpec.RealmQualityPool pool -> {
                    map.put("kind", "realm_quality_pool");
                    if (pool.explicitRealm() != null) {
                        map.put("realm", pool.explicitRealm());
                    }
                    map.put("quality", pool.quality().name());
                    map.put("count", pool.count());
                }
                case RewardGrantSpec.NamedCsvPool csvPool -> {
                    map.put("kind", "named_csv_pool");
                    map.put("pool", csvPool.poolFile());
                    map.put("count", csvPool.count());
                }
                case RewardGrantSpec.FixedChoices fixed -> {
                    map.put("kind", "fixed_choices");
                    map.put("quality", fixed.quality().name());
                    map.put("choices", serializeRewards(fixed.choices()));
                }
            }
            serialized.add(Collections.unmodifiableMap(map));
        }
        return List.copyOf(serialized);
    }

    private record NodeLocation(
        int floor,
        FloorMapGenerator.FloorMap floorMap,
        FloorMapGenerator.Node node
    ) {}

    private record RestoredRunData(
        String runId,
        long seed,
        GameRandom random,
        RunConfig config,
        RewardPoolCatalog rewardPoolCatalog,
        Map<String, Ability> abilityCatalog,
        RecoveryHealModifier recoveryHealModifier,
        RewardClaimHandler rewardClaimHandler,
        List<BreakthroughEffect> breakthroughEffects,
        List<String> activeTalentIds,
        List<String> activeUpgradeIds,
        Set<String> activeDifficultyModifierIds,
        List<FloorMapGenerator.FloorMap> floorMaps,
        Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools,
        Set<EncounterKey> initialOccurredEncounters,
        long mapGenerationRngState,
        Map<String, NodeContent> generatedContents,
        Map<String, Integer> assignedEncountersByNode,
        Set<String> revealedNodeIds,
        Set<EncounterKey> occurredEncounters,
        int currentFloor,
        int currentColumn,
        String currentNodeId,
        RunPhase phase,
        Realm realm,
        int bonusPassiveSlots,
        int currentHp,
        int maxHp,
        double speed,
        Map<Element, Integer> spiritRoots,
        int cultivationPoints,
        int karmaEarnedInRun,
        AbilityLoadout abilityLoadout,
        Map<SpiritCategory, Integer> spiritStacks,
        Map<String, Double> abilityPotencyBonusPercent,
        List<String> nodesEntered,
        List<String> discardedRewardIds,
        List<RunEvent> runEvents,
        RewardSelector.RewardOffering pendingRewardOffering,
        List<RewardGrantSpec> pendingRewardQueue,
        boolean pendingRewardCompletesNode,
        EnemyEncounterKey pendingTriggeredEnemyEncounter,
        List<RewardGrantSpec> pendingPostCombatRewardGrants
    ) {}

    private static RestoredRunData buildRestoredRunData(
        InProgressRunRecord record,
        RunConfig config,
        RewardPoolCatalog rewardPoolCatalog,
        Map<String, Ability> abilityCatalog,
        Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools,
        NodeContentGenerator nodeContentGenerator,
        RecoveryHealModifier recoveryHealModifier,
        RewardClaimHandler rewardClaimHandler,
        List<BreakthroughEffect> breakthroughEffects
    ) {
        if (record.currentFloor() > config.totalFloors()) {
            throw new RunRestoreException(
                "currentFloor",
                "Saved floor " + record.currentFloor() + " exceeds configured totalFloors " + config.totalFloors()
            );
        }
        if (record.currentHp() <= 0) {
            throw new RunRestoreException(
                "currentHp",
                "In-progress run currentHp must be at least 1, got " + record.currentHp()
            );
        }
        if (record.currentNodeId() == null || record.currentNodeId().isBlank()) {
            throw new RunRestoreException("currentNodeId", "currentNodeId must not be blank");
        }

        List<String> activeTalentIds = validateIdList(record.activeTalentIds(), "activeTalentIds");
        List<String> activeUpgradeIds = validateIdList(record.activeUpgradeIds(), "activeUpgradeIds");
        Set<String> activeDifficultyModifierIds = Set.copyOf(
            validateIdList(record.activeDifficultyModifierIds(), "activeDifficultyModifierIds")
        );

        Map<Element, Integer> spiritRoots = new EnumMap<>(Element.class);
        for (Map.Entry<Element, Integer> entry : record.spiritRoots().entrySet()) {
            Element element = entry.getKey();
            Integer value = entry.getValue();
            if (element == null || value == null || value < 0 || value > RealmProgression.MAX_SPIRIT_ROOT) {
                throw new RunRestoreException(
                    "spiritRoots." + element,
                    "Invalid Spirit Root value for " + element + ": " + value
                );
            }
        }
        for (Element element : Element.values()) {
            spiritRoots.put(element, record.spiritRoots().getOrDefault(element, 0));
        }

        Map<String, Object> extra = record.extraState();
        int bonusPassiveSlots = 0;
        if (extra.get("bonusPassiveSlots") != null) {
            bonusPassiveSlots = parsePositiveInt(
                extra.get("bonusPassiveSlots"),
                "extraState.bonusPassiveSlots"
            );
        }

        Realm realm;
        try {
            realm = RealmProgression.realmForLevel(record.realm(), bonusPassiveSlots);
        } catch (IllegalArgumentException ex) {
            throw new RunRestoreException("realm", ex.getMessage(), ex);
        }

        AbilityLoadout abilityLoadout;
        try {
            abilityLoadout = AbilityLoadout.fromAbilityIds(
                realm,
                record.activeAbilityIds(),
                record.passiveAbilityIds(),
                abilityCatalog
            );
        } catch (IllegalArgumentException ex) {
            throw new RunRestoreException("abilityLoadout", ex.getMessage(), ex);
        }

        RunPhase phase = parseRunPhase(extra.get("phase"));

        Set<EncounterKey> initialOccurred = parseEncounterKeySet(
            extra.get("initialOccurredEncounters"),
            "extraState.initialOccurredEncounters",
            config.totalFloors()
        );
        Set<EncounterKey> occurredEncounters = parseEncounterKeySet(
            extra.get("occurredEncounters"),
            "extraState.occurredEncounters",
            config.totalFloors()
        );
        if (!occurredEncounters.containsAll(initialOccurred)) {
            throw new RunRestoreException(
                "extraState.occurredEncounters",
                "occurredEncounters is missing entries from initialOccurredEncounters"
            );
        }

        long defaultMapRngState = new GameRandom(record.seed()).state();
        long mapGenerationRngState = extra.containsKey("mapGenerationRngState")
            ? parseExactLong(extra.get("mapGenerationRngState"), "extraState.mapGenerationRngState")
            : defaultMapRngState;

        GameRandom mapRandom = GameRandom.fromState(record.seed(), mapGenerationRngState);
        FloorMapGenerator generator = new FloorMapGenerator();
        List<FloorMapGenerator.FloorMap> floorMaps;
        try {
            if (floorEncounterPools != null) {
                floorMaps = generator.generateRunMaps(
                    config.totalFloors(),
                    mapRandom,
                    config.mapConfig(),
                    config.nodeCategoryWeights(),
                    floor -> NonCombatEncounterPoolLoader.countPossibleEncounters(
                        floorEncounterPools.getOrDefault(floor, List.of()),
                        occurredIdsForFloor(initialOccurred, floor)
                    )
                );
            } else {
                floorMaps = generator.generateRunMaps(
                    config.totalFloors(),
                    mapRandom,
                    config.mapConfig(),
                    config.nodeCategoryWeights()
                );
            }
        } catch (RuntimeException ex) {
            throw new RunRestoreException("floorMaps", "Failed to regenerate floor maps: " + ex.getMessage(), ex);
        }

        Map<String, NodeLocation> nodesById = new LinkedHashMap<>();
        Map<String, NodeContent> generatedContents = new LinkedHashMap<>();
        for (FloorMapGenerator.FloorMap floorMap : floorMaps) {
            int floor = floorMap.floor();
            for (FloorMapGenerator.Node node : floorMap.allNodes()) {
                nodesById.put(node.id(), new NodeLocation(floor, floorMap, node));
                if (floorMap.isStartNode(node.id())) {
                    continue;
                }
                if (floorEncounterPools != null && node.category() == NodeCategory.ENCOUNTER) {
                    continue;
                }
                try {
                    NodeContent content = nodeContentGenerator.generate(floor, node, mapRandom);
                    if (content == null) {
                        throw new RunRestoreException(
                            "nodeContent." + node.id(),
                            "nodeContentGenerator returned null for " + node.id()
                        );
                    }
                    generatedContents.put(node.id(), content);
                } catch (RunRestoreException ex) {
                    throw ex;
                } catch (RuntimeException ex) {
                    throw new RunRestoreException(
                        "nodeContent." + node.id(),
                        "Failed to generate content for node '" + node.id() + "': " + ex.getMessage(),
                        ex
                    );
                }
            }
        }

        long currentRngState = extra.containsKey("currentRngState")
            ? parseExactLong(extra.get("currentRngState"), "extraState.currentRngState")
            : mapRandom.state();
        GameRandom sessionRandom = GameRandom.fromState(record.seed(), currentRngState);

        FloorMapGenerator.FloorMap currentFloorMap = floorMaps.get(record.currentFloor() - 1);
        FloorMapGenerator.Node currentNode = currentFloorMap.findNode(record.currentNodeId())
            .orElseThrow(() -> new RunRestoreException(
                "currentNodeId",
                "Node '" + record.currentNodeId() + "' does not exist on floor " + record.currentFloor()
            ));
        if (currentNode.column() != record.currentColumn()) {
            throw new RunRestoreException(
                "currentColumn",
                "Expected column " + currentNode.column() + " for node '" + record.currentNodeId()
                    + "', got " + record.currentColumn()
            );
        }

        Map<String, Integer> assignedEncountersByNode = parseAssignedEncounters(
            extra.get("assignedEncountersByNode"),
            nodesById,
            floorEncounterPools,
            occurredEncounters,
            generatedContents
        );

        List<String> nodesEntered = validateNodeReferenceList(
            record.nodesEntered(),
            "nodesEntered",
            nodesById,
            assignedEncountersByNode.keySet()
        );
        for (String enteredNodeId : nodesEntered) {
            NodeContent enteredContent = generatedContents.get(enteredNodeId);
            if (enteredContent != null && enteredContent.isCombatUnavailable()) {
                throw new RunRestoreException(
                    "nodeContent." + enteredNodeId,
                    enteredContent.combatUnavailableReason().orElseThrow()
                );
            }
        }
        Set<String> revealedNodeIds = new LinkedHashSet<>(validateNodeReferenceList(
            parseStringList(extra.get("revealedNodeIds"), "extraState.revealedNodeIds"),
            "extraState.revealedNodeIds",
            nodesById,
            assignedEncountersByNode.keySet()
        ));

        List<String> discardedRewardIds = parseStringList(
            extra.get("discardedRewardIds"),
            "extraState.discardedRewardIds"
        );
        List<RunEvent> runEvents = RunEvent.fromMaps(extra.get("runEvents"), "extraState.runEvents");
        Map<SpiritCategory, Integer> spiritStacks = parseSpiritStacks(extra.get("spiritStacks"));
        Map<String, Double> abilityPotencyBonus = parseAbilityPotencyBonuses(
            extra.get("abilityPotencyBonusPercent"),
            abilityLoadout
        );

        RewardSelector.RewardOffering pendingRewardOffering = parsePendingRewardOffering(
            extra.get("pendingRewardOffering"),
            abilityCatalog,
            rewardClaimHandler
        );
        List<RewardGrantSpec> pendingRewardQueue = parseRewardGrantSpecs(
            extra.get("pendingRewardQueue"),
            "extraState.pendingRewardQueue",
            abilityCatalog,
            rewardClaimHandler
        );
        if (pendingRewardOffering == null && !pendingRewardQueue.isEmpty()) {
            throw new RunRestoreException(
                "extraState.pendingRewardQueue",
                "pendingRewardQueue requires an active pendingRewardOffering"
            );
        }
        boolean pendingRewardCompletesNode = parseOptionalBoolean(
            extra.get("pendingRewardCompletesNode"),
            "extraState.pendingRewardCompletesNode",
            false
        );

        EnemyEncounterKey pendingTriggeredEnemyEncounter = null;
        if (extra.get("pendingTriggeredEnemyEncounterId") != null) {
            int id = parsePositiveInt(
                extra.get("pendingTriggeredEnemyEncounterId"),
                "extraState.pendingTriggeredEnemyEncounterId"
            );
            int triggeredFloor = extra.get("pendingTriggeredEnemyEncounterFloor") != null
                ? parsePositiveInt(
                    extra.get("pendingTriggeredEnemyEncounterFloor"),
                    "extraState.pendingTriggeredEnemyEncounterFloor"
                )
                : record.currentFloor();
            if (triggeredFloor > config.totalFloors()) {
                throw new RunRestoreException(
                    "extraState.pendingTriggeredEnemyEncounterFloor",
                    "Triggered enemy encounter floor " + triggeredFloor
                        + " exceeds configured totalFloors " + config.totalFloors()
                );
            }
            pendingTriggeredEnemyEncounter = new EnemyEncounterKey(triggeredFloor, id);
        } else if (extra.get("pendingTriggeredEnemyEncounterFloor") != null) {
            throw new RunRestoreException(
                "extraState.pendingTriggeredEnemyEncounterFloor",
                "pendingTriggeredEnemyEncounterFloor requires pendingTriggeredEnemyEncounterId"
            );
        }

        List<RewardGrantSpec> pendingPostCombatRewardGrants;
        if (extra.get("pendingPostCombatRewardGrants") != null) {
            if (extra.get("pendingTriggeredEncounterRewards") != null) {
                throw new RunRestoreException(
                    "extraState.pendingTriggeredEncounterRewards",
                    "Specify either pendingPostCombatRewardGrants or legacy pendingTriggeredEncounterRewards, not both"
                );
            }
            pendingPostCombatRewardGrants = parseRewardGrantSpecs(
                extra.get("pendingPostCombatRewardGrants"),
                "extraState.pendingPostCombatRewardGrants",
                abilityCatalog,
                rewardClaimHandler
            );
        } else {
            List<Reward> legacyTriggeredRewards = parseRewardList(
                extra.get("pendingTriggeredEncounterRewards"),
                "extraState.pendingTriggeredEncounterRewards",
                abilityCatalog,
                rewardClaimHandler,
                true
            );
            pendingPostCombatRewardGrants = legacyTriggeredRewards.isEmpty()
                ? List.of()
                : List.of(RewardGrantSpec.fixedChoices(RewardQuality.MEDIUM, legacyTriggeredRewards));
        }

        if (pendingTriggeredEnemyEncounter == null && !pendingPostCombatRewardGrants.isEmpty()) {
            throw new RunRestoreException(
                "extraState.pendingPostCombatRewardGrants",
                "Post-combat encounter rewards require pendingTriggeredEnemyEncounterId"
            );
        }

        validatePhaseInvariants(
            phase,
            currentFloorMap,
            currentNode,
            revealedNodeIds,
            nodesEntered,
            floorEncounterPools != null,
            generatedContents,
            pendingRewardOffering,
            pendingRewardQueue,
            pendingRewardCompletesNode,
            pendingTriggeredEnemyEncounter
        );

        return new RestoredRunData(
            record.runId(),
            record.seed(),
            sessionRandom,
            config,
            rewardPoolCatalog,
            abilityCatalog,
            recoveryHealModifier,
            rewardClaimHandler,
            breakthroughEffects,
            activeTalentIds,
            activeUpgradeIds,
            activeDifficultyModifierIds,
            floorMaps,
            floorEncounterPools,
            Collections.unmodifiableSet(initialOccurred),
            mapGenerationRngState,
            generatedContents,
            assignedEncountersByNode,
            revealedNodeIds,
            occurredEncounters,
            record.currentFloor(),
            record.currentColumn(),
            record.currentNodeId(),
            phase,
            realm,
            bonusPassiveSlots,
            record.currentHp(),
            record.maxHp(),
            record.speed(),
            spiritRoots,
            record.cultivationPoints(),
            record.karmaEarnedInRun(),
            abilityLoadout,
            spiritStacks,
            abilityPotencyBonus,
            nodesEntered,
            discardedRewardIds,
            runEvents,
            pendingRewardOffering,
            pendingRewardQueue,
            pendingRewardCompletesNode,
            pendingTriggeredEnemyEncounter,
            pendingPostCombatRewardGrants
        );
    }

    private static void validatePhaseInvariants(
        RunPhase phase,
        FloorMapGenerator.FloorMap currentFloorMap,
        FloorMapGenerator.Node currentNode,
        Set<String> revealedNodeIds,
        List<String> nodesEntered,
        boolean hasEncounterPools,
        Map<String, NodeContent> generatedContents,
        RewardSelector.RewardOffering pendingRewardOffering,
        List<RewardGrantSpec> pendingRewardQueue,
        boolean pendingRewardCompletesNode,
        EnemyEncounterKey pendingTriggeredEnemyEncounter
    ) {
        String currentNodeId = currentNode.id();
        boolean isStart = currentFloorMap.isStartNode(currentNodeId);
        boolean isEnd = currentFloorMap.isEndNode(currentNodeId);
        NodeContent currentContent = generatedContents.get(currentNodeId);
        boolean isStartEncounter = isStart
            && currentFloorMap.floor() == 1
            && currentContent != null
            && currentContent.nonCombatEncounter().isPresent();
        if (!isStart && !revealedNodeIds.contains(currentNodeId)) {
            throw new RunRestoreException(
                "extraState.revealedNodeIds",
                "Active non-start node '" + currentNodeId + "' must be marked revealed"
            );
        }

        switch (phase) {
            case BETWEEN_NODES -> {
                if (isEnd) {
                    throw new RunRestoreException(
                        "currentNodeId",
                        "Cannot remain in phase BETWEEN_NODES on floor end node '" + currentNodeId + "'"
                    );
                }
                if (pendingRewardOffering != null || pendingRewardCompletesNode || !pendingRewardQueue.isEmpty()) {
                    throw new RunRestoreException(
                        "extraState.pendingRewardOffering",
                        "Pending reward state is not valid in phase BETWEEN_NODES"
                    );
                }
                if (pendingTriggeredEnemyEncounter != null) {
                    throw new RunRestoreException(
                        "extraState.pendingTriggeredEnemyEncounterId",
                        "pendingTriggeredEnemyEncounterId is not valid in phase BETWEEN_NODES"
                    );
                }
            }
            case RESOLVING_NODE -> {
                if (isStart && !isStartEncounter) {
                    throw new RunRestoreException(
                        "currentNodeId",
                        "Start node '" + currentNodeId + "' cannot be in phase RESOLVING_NODE"
                    );
                }
                if (nodesEntered.isEmpty() || !nodesEntered.getLast().equals(currentNodeId)) {
                    throw new RunRestoreException(
                        "nodesEntered",
                        "Last entered node must match active RESOLVING_NODE '" + currentNodeId + "'"
                    );
                }
                if (pendingRewardOffering != null || pendingRewardCompletesNode || !pendingRewardQueue.isEmpty()) {
                    throw new RunRestoreException(
                        "extraState.pendingRewardOffering",
                        "Pending reward offering is not valid in phase RESOLVING_NODE"
                    );
                }
                if (currentNode.category() != null && currentNode.category().isCombat()) {
                    if (pendingTriggeredEnemyEncounter != null) {
                        throw new RunRestoreException(
                            "extraState.pendingTriggeredEnemyEncounterId",
                            "Native " + currentNode.category() + " node '" + currentNodeId
                                + "' cannot have pendingTriggeredEnemyEncounterId"
                        );
                    }
                } else if (currentNode.category() == NodeCategory.ENCOUNTER || isStartEncounter) {
                    if (hasEncounterPools) {
                        if (currentContent == null || currentContent.nonCombatEncounter().isEmpty()) {
                            throw new RunRestoreException(
                                "extraState.assignedEncountersByNode",
                                "Missing assigned non-combat encounter for active ENCOUNTER node '" + currentNodeId + "'"
                            );
                        }
                    }
                } else {
                    throw new RunRestoreException(
                        "extraState.phase",
                        "Node '" + currentNodeId + "' of category " + currentNode.category()
                            + " cannot pause in phase RESOLVING_NODE"
                    );
                }
            }
            case AWAITING_REWARD_CLAIM -> {
                if (pendingRewardOffering == null || pendingRewardOffering.choices().isEmpty()) {
                    throw new RunRestoreException(
                        "extraState.pendingRewardOffering",
                        "Phase AWAITING_REWARD_CLAIM requires a non-empty pendingRewardOffering"
                    );
                }
                if (pendingTriggeredEnemyEncounter != null) {
                    if ((currentNode.category() != NodeCategory.ENCOUNTER && !isStartEncounter) || pendingRewardCompletesNode) {
                        throw new RunRestoreException(
                            "extraState.pendingTriggeredEnemyEncounterId",
                            "pendingTriggeredEnemyEncounterId in AWAITING_REWARD_CLAIM is only valid for pre-combat ENCOUNTER rewards (pendingRewardCompletesNode = false)"
                        );
                    }
                    if (nodesEntered.isEmpty() || !nodesEntered.getLast().equals(currentNodeId)) {
                        throw new RunRestoreException(
                            "nodesEntered",
                            "Last entered node must match active ENCOUNTER node '" + currentNodeId + "'"
                        );
                    }
                    if (hasEncounterPools) {
                        if (currentContent == null || currentContent.nonCombatEncounter().isEmpty()) {
                            throw new RunRestoreException(
                                "extraState.assignedEncountersByNode",
                                "Missing assigned non-combat encounter for active ENCOUNTER node '" + currentNodeId + "'"
                            );
                        }
                    }
                } else {
                    if (pendingRewardCompletesNode && isStart && !isStartEncounter) {
                        throw new RunRestoreException(
                            "extraState.pendingRewardCompletesNode",
                            "Start node '" + currentNodeId + "' cannot complete via a node reward"
                        );
                    }
                    if (!pendingRewardCompletesNode && isEnd) {
                        throw new RunRestoreException(
                            "extraState.pendingRewardCompletesNode",
                            "Standalone rewards cannot be offered on an uncompleted floor end node '" + currentNodeId + "'"
                        );
                    }
                }
            }
            case COMPLETED -> throw new RunRestoreException(
                "extraState.phase",
                "Cannot restore a COMPLETED run as an in-progress run"
            );
        }
    }

    private static RunPhase parseRunPhase(Object raw) {
        if (raw == null) {
            return RunPhase.BETWEEN_NODES;
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new RunRestoreException("extraState.phase", "Expected non-blank phase name, got: " + raw);
        }
        try {
            RunPhase phase = RunPhase.valueOf(text.trim().toUpperCase(Locale.ROOT));
            if (phase == RunPhase.COMPLETED) {
                throw new RunRestoreException("extraState.phase", "Cannot restore a COMPLETED run as an in-progress run");
            }
            return phase;
        } catch (IllegalArgumentException ex) {
            throw new RunRestoreException("extraState.phase", "Unknown RunPhase: " + text, ex);
        }
    }

    private static List<String> validateIdList(List<String> ids, String location) {
        List<String> validated = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            String value = ids.get(i);
            if (value == null || value.isBlank()) {
                throw new RunRestoreException(location + "[" + i + "]", "ID must not be null or blank");
            }
            validated.add(value);
        }
        return List.copyOf(validated);
    }

    private static List<String> parseStringList(Object raw, String location) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> rawList)) {
            throw new RunRestoreException(location, "Expected JSON array/list, got: " + raw.getClass().getSimpleName());
        }
        List<String> result = new ArrayList<>(rawList.size());
        for (int i = 0; i < rawList.size(); i++) {
            Object item = rawList.get(i);
            if (!(item instanceof String text) || text.isBlank()) {
                throw new RunRestoreException(location + "[" + i + "]", "Expected non-blank string, got: " + item);
            }
            result.add(text);
        }
        return List.copyOf(result);
    }

    private static List<String> validateNodeReferenceList(
        List<String> nodeIds,
        String location,
        Map<String, NodeLocation> nodesById,
        Set<String> allowedStartNodeIds
    ) {
        List<String> validated = new ArrayList<>(nodeIds.size());
        for (int i = 0; i < nodeIds.size(); i++) {
            String nodeId = nodeIds.get(i);
            if (nodeId == null || nodeId.isBlank()) {
                throw new RunRestoreException(location + "[" + i + "]", "Node ID must not be blank");
            }
            NodeLocation loc = nodesById.get(nodeId);
            if (loc == null) {
                throw new RunRestoreException(
                    location + "[" + i + "]",
                    "Node '" + nodeId + "' does not exist in the generated run maps"
                );
            }
            if (loc.floorMap().isStartNode(nodeId) && !allowedStartNodeIds.contains(nodeId)) {
                throw new RunRestoreException(
                    location + "[" + i + "]",
                    "Start node '" + nodeId + "' is not a valid entered/revealed node"
                );
            }
            validated.add(nodeId);
        }
        return List.copyOf(validated);
    }

    private static Set<EncounterKey> parseEncounterKeySet(Object raw, String location, int totalFloors) {
        if (raw == null) {
            return new LinkedHashSet<>();
        }
        if (!(raw instanceof List<?> rawList)) {
            throw new RunRestoreException(location, "Expected list of occurred encounters");
        }
        Set<EncounterKey> keys = new LinkedHashSet<>();
        for (int i = 0; i < rawList.size(); i++) {
            String itemLoc = location + "[" + i + "]";
            Object item = rawList.get(i);
            if (!(item instanceof Map<?, ?> map)) {
                throw new RunRestoreException(itemLoc, "Expected object with floor and id");
            }
            int floor = parsePositiveInt(map.get("floor"), itemLoc + ".floor");
            if (floor > totalFloors) {
                throw new RunRestoreException(
                    itemLoc + ".floor",
                    "Encounter floor " + floor + " exceeds totalFloors " + totalFloors
                );
            }
            int id = parsePositiveInt(map.get("id"), itemLoc + ".id");
            keys.add(new EncounterKey(floor, id));
        }
        return keys;
    }

    private static Map<String, Integer> parseAssignedEncounters(
        Object raw,
        Map<String, NodeLocation> nodesById,
        Map<Integer, List<NonCombatEncounterDefinition>> floorEncounterPools,
        Set<EncounterKey> occurredEncounters,
        Map<String, NodeContent> generatedContents
    ) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new RunRestoreException("extraState.assignedEncountersByNode", "Expected map of nodeId -> encounterId");
        }
        if (!rawMap.isEmpty() && floorEncounterPools == null) {
            throw new RunRestoreException(
                "extraState.assignedEncountersByNode",
                "Cannot restore pool-assigned encounter nodes without floorEncounterPools"
            );
        }
        Map<String, Integer> assigned = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
            if (!(entry.getKey() instanceof String nodeId) || nodeId.isBlank()) {
                throw new RunRestoreException("extraState.assignedEncountersByNode", "Encounter node key must be a non-blank string");
            }
            String entryLoc = "extraState.assignedEncountersByNode." + nodeId;
            NodeLocation loc = nodesById.get(nodeId);
            if (loc == null) {
                throw new RunRestoreException(entryLoc, "Unknown node ID '" + nodeId + "'");
            }
            boolean isFloor1Start = loc.floor() == 1 && loc.floorMap().isStartNode(nodeId);
            if (loc.node().category() != NodeCategory.ENCOUNTER && !isFloor1Start) {
                throw new RunRestoreException(
                    entryLoc,
                    "Node '" + nodeId + "' has category " + loc.node().category() + ", expected ENCOUNTER"
                );
            }
            int encounterId = parsePositiveInt(entry.getValue(), entryLoc);
            EncounterKey key = new EncounterKey(loc.floor(), encounterId);
            if (!occurredEncounters.contains(key)) {
                throw new RunRestoreException(
                    entryLoc,
                    "Assigned encounter " + encounterId + " on floor " + loc.floor() + " is missing from occurredEncounters"
                );
            }
            List<NonCombatEncounterDefinition> pool = floorEncounterPools.getOrDefault(loc.floor(), List.of());
            NonCombatEncounterDefinition definition = null;
            for (NonCombatEncounterDefinition candidate : pool) {
                if (candidate.id() == encounterId) {
                    definition = candidate;
                    break;
                }
            }
            if (definition == null) {
                throw new RunRestoreException(
                    entryLoc,
                    "Encounter ID " + encounterId + " was not found in floor " + loc.floor() + " encounter pool"
                );
            }
            generatedContents.put(nodeId, NodeContent.forNonCombatEncounter(nodeId, loc.floor(), definition));
            assigned.put(nodeId, encounterId);
        }
        return Collections.unmodifiableMap(assigned);
    }

    private static Map<SpiritCategory, Integer> parseSpiritStacks(Object raw) {
        EnumMap<SpiritCategory, Integer> stacks = new EnumMap<>(SpiritCategory.class);
        if (raw == null) {
            return stacks;
        }
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new RunRestoreException("extraState.spiritStacks", "Expected map of SpiritCategory -> stacks");
        }
        for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
            if (!(entry.getKey() instanceof String keyText) || keyText.isBlank()) {
                throw new RunRestoreException("extraState.spiritStacks", "Spirit category key must be a non-blank string");
            }
            SpiritCategory category = SpiritCategory.fromJson(keyText);
            if (category == null) {
                throw new RunRestoreException("extraState.spiritStacks." + keyText, "Unknown SpiritCategory: " + keyText);
            }
            int count = parseNonNegativeInt(entry.getValue(), "extraState.spiritStacks." + keyText);
            if (count > 0) {
                stacks.put(category, count);
            }
        }
        return stacks;
    }

    private static Map<String, Double> parseAbilityPotencyBonuses(Object raw, AbilityLoadout loadout) {
        Map<String, Double> bonuses = new LinkedHashMap<>();
        if (raw == null) {
            return bonuses;
        }
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new RunRestoreException(
                "extraState.abilityPotencyBonusPercent",
                "Expected map of abilityId -> bonusPercent"
            );
        }
        for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
            if (!(entry.getKey() instanceof String abilityId) || abilityId.isBlank()) {
                throw new RunRestoreException(
                    "extraState.abilityPotencyBonusPercent",
                    "Ability ID key must be a non-blank string"
                );
            }
            String entryLoc = "extraState.abilityPotencyBonusPercent." + abilityId;
            if (!loadout.owns(abilityId)) {
                throw new RunRestoreException(
                    entryLoc,
                    "Ability potency bonus references unequipped ability '" + abilityId + "'"
                );
            }
            double bonus = parseFiniteDouble(entry.getValue(), entryLoc);
            if (bonus < 0.0) {
                throw new RunRestoreException(entryLoc, "Ability potency bonus must be non-negative, got " + bonus);
            }
            if (bonus > 0.0) {
                bonuses.put(abilityId, bonus);
            }
        }
        return bonuses;
    }

    private static RewardSelector.RewardOffering parsePendingRewardOffering(
        Object raw,
        Map<String, Ability> abilityCatalog,
        RewardClaimHandler rewardClaimHandler
    ) {
        if (raw == null) {
            return null;
        }
        String loc = "extraState.pendingRewardOffering";
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new RunRestoreException(loc, "Expected pendingRewardOffering object");
        }
        int realm = parsePositiveInt(rawMap.get("realm"), loc + ".realm");
        if (realm < RealmProgression.MIN_REALM || realm > RealmProgression.MAX_REALM) {
            throw new RunRestoreException(loc + ".realm", "Offering realm must be in 1..5, got " + realm);
        }
        Object rawQuality = rawMap.get("quality");
        if (!(rawQuality instanceof String qualityText) || qualityText.isBlank()) {
            throw new RunRestoreException(loc + ".quality", "Expected non-blank RewardQuality name");
        }
        RewardQuality quality;
        try {
            quality = RewardQuality.valueOf(qualityText.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RunRestoreException(loc + ".quality", "Unknown RewardQuality: " + qualityText, ex);
        }
        boolean usedBackupPool = parseOptionalBoolean(
            rawMap.get("usedBackupPool"),
            loc + ".usedBackupPool",
            false
        );
        List<Reward> choices = parseRewardList(
            rawMap.get("choices"),
            loc + ".choices",
            abilityCatalog,
            rewardClaimHandler,
            false
        );
        return new RewardSelector.RewardOffering(realm, quality, usedBackupPool, choices);
    }

    private static List<RewardGrantSpec> parseRewardGrantSpecs(
        Object raw,
        String location,
        Map<String, Ability> abilityCatalog,
        RewardClaimHandler rewardClaimHandler
    ) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> rawList)) {
            throw new RunRestoreException(location, "Expected list of reward grant specs");
        }
        CatalogRewardClaimHandler catalogHandler = rewardClaimHandler instanceof CatalogRewardClaimHandler typed
            ? typed
            : null;
        List<RewardGrantSpec> specs = new ArrayList<>(rawList.size());
        for (int i = 0; i < rawList.size(); i++) {
            String itemLoc = location + "[" + i + "]";
            Object item = rawList.get(i);
            if (!(item instanceof Map<?, ?> map)) {
                throw new RunRestoreException(itemLoc, "Expected reward grant spec object");
            }
            Object rawKind = map.get("kind");
            if (!(rawKind instanceof String kindText) || kindText.isBlank()) {
                throw new RunRestoreException(itemLoc + ".kind", "Expected non-blank reward grant kind");
            }
            switch (kindText.trim().toLowerCase(Locale.ROOT)) {
                case "specific_reward" -> {
                    Object rawId = map.get("rewardId");
                    if (!(rawId instanceof String rewardId) || rewardId.isBlank()) {
                        throw new RunRestoreException(itemLoc + ".rewardId", "Expected non-blank rewardId");
                    }
                    String trimmedId = rewardId.trim();
                    if (catalogHandler != null
                        && !abilityCatalog.containsKey(trimmedId)
                        && !catalogHandler.rewardsById().containsKey(trimmedId)) {
                        throw new RunRestoreException(
                            itemLoc + ".rewardId",
                            "Specific reward '" + trimmedId + "' is missing from both ability and non-ability catalogs"
                        );
                    }
                    specs.add(RewardGrantSpec.specificReward(trimmedId));
                }
                case "realm_quality_pool" -> {
                    Integer explicitRealm = null;
                    if (map.get("realm") != null) {
                        explicitRealm = parsePositiveInt(map.get("realm"), itemLoc + ".realm");
                        if (explicitRealm < RealmProgression.MIN_REALM || explicitRealm > RealmProgression.MAX_REALM) {
                            throw new RunRestoreException(
                                itemLoc + ".realm",
                                "Realm must be in 1..5, got " + explicitRealm
                            );
                        }
                    }
                    RewardQuality quality = parseRewardQuality(map.get("quality"), itemLoc + ".quality");
                    int count = parsePositiveInt(map.get("count"), itemLoc + ".count");
                    specs.add(RewardGrantSpec.realmQualityPool(explicitRealm, quality, count));
                }
                case "named_csv_pool" -> {
                    Object rawPool = map.get("pool");
                    if (!(rawPool instanceof String poolText) || poolText.isBlank()) {
                        throw new RunRestoreException(itemLoc + ".pool", "Expected non-blank CSV pool name");
                    }
                    int count = parsePositiveInt(map.get("count"), itemLoc + ".count");
                    specs.add(RewardGrantSpec.namedCsvPool(poolText.trim(), count));
                }
                case "fixed_choices" -> {
                    RewardQuality quality = parseRewardQuality(map.get("quality"), itemLoc + ".quality");
                    List<Reward> choices = parseRewardList(
                        map.get("choices"),
                        itemLoc + ".choices",
                        abilityCatalog,
                        rewardClaimHandler,
                        false
                    );
                    specs.add(RewardGrantSpec.fixedChoices(quality, choices));
                }
                default -> throw new RunRestoreException(
                    itemLoc + ".kind",
                    "Unknown reward grant kind: " + kindText
                );
            }
        }
        return List.copyOf(specs);
    }

    private static RewardQuality parseRewardQuality(Object raw, String location) {
        if (!(raw instanceof String qualityText) || qualityText.isBlank()) {
            throw new RunRestoreException(location, "Expected non-blank RewardQuality name");
        }
        try {
            return RewardQuality.valueOf(qualityText.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RunRestoreException(location, "Unknown RewardQuality: " + qualityText, ex);
        }
    }

    private static List<Reward> parseRewardList(
        Object raw,
        String location,
        Map<String, Ability> abilityCatalog,
        RewardClaimHandler rewardClaimHandler,
        boolean allowNullOrEmpty
    ) {
        if (raw == null) {
            if (allowNullOrEmpty) {
                return List.of();
            }
            throw new RunRestoreException(location, "Expected non-empty reward list");
        }
        if (!(raw instanceof List<?> rawList)) {
            throw new RunRestoreException(location, "Expected list of rewards");
        }
        if (!allowNullOrEmpty && rawList.isEmpty()) {
            throw new RunRestoreException(location, "Reward offering choices must not be empty");
        }
        CatalogRewardClaimHandler catalogHandler = rewardClaimHandler instanceof CatalogRewardClaimHandler typed
            ? typed
            : null;
        List<Reward> rewards = new ArrayList<>(rawList.size());
        Set<String> seenIds = new LinkedHashSet<>();
        for (int i = 0; i < rawList.size(); i++) {
            String itemLoc = location + "[" + i + "]";
            Object item = rawList.get(i);
            if (!(item instanceof Map<?, ?> map)) {
                throw new RunRestoreException(itemLoc, "Expected reward object");
            }
            Object rawId = map.get("id");
            if (!(rawId instanceof String id) || id.isBlank()) {
                throw new RunRestoreException(itemLoc + ".id", "Reward id must be a non-blank string");
            }
            if (!seenIds.add(id)) {
                throw new RunRestoreException(itemLoc + ".id", "Duplicate reward id in offering: " + id);
            }
            if (catalogHandler != null
                && !abilityCatalog.containsKey(id)
                && !catalogHandler.rewardsById().containsKey(id)) {
                throw new RunRestoreException(
                    itemLoc + ".id",
                    "Offered reward '" + id + "' is missing from both ability and non-ability reward catalogs"
                );
            }
            double baseDropRate = map.get("baseDropRate") == null
                ? 0.0
                : parseFiniteDouble(map.get("baseDropRate"), itemLoc + ".baseDropRate");
            if (baseDropRate < 0.0) {
                throw new RunRestoreException(
                    itemLoc + ".baseDropRate",
                    "Reward baseDropRate must be non-negative, got " + baseDropRate
                );
            }
            Map<Element, Double> elementModifiers = new EnumMap<>(Element.class);
            Object rawMods = map.get("elementModifiers");
            if (rawMods != null) {
                if (!(rawMods instanceof Map<?, ?> modMap)) {
                    throw new RunRestoreException(itemLoc + ".elementModifiers", "Expected map of Element -> modifier");
                }
                for (Map.Entry<?, ?> modEntry : modMap.entrySet()) {
                    if (!(modEntry.getKey() instanceof String elemText) || elemText.isBlank()) {
                        throw new RunRestoreException(itemLoc + ".elementModifiers", "Element key must be a non-blank string");
                    }
                    Element element;
                    try {
                        element = Element.valueOf(elemText.trim().toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException ex) {
                        throw new RunRestoreException(
                            itemLoc + ".elementModifiers." + elemText,
                            "Unknown Element: " + elemText,
                            ex
                        );
                    }
                    double modVal = parseFiniteDouble(
                        modEntry.getValue(),
                        itemLoc + ".elementModifiers." + elemText
                    );
                    elementModifiers.put(element, modVal);
                }
            }
            rewards.add(new Reward(id, baseDropRate, elementModifiers));
        }
        return List.copyOf(rewards);
    }

    private static long parseExactLong(Object raw, String location) {
        if (raw instanceof Long || raw instanceof Integer || raw instanceof Short || raw instanceof Byte) {
            return ((Number) raw).longValue();
        }
        if (raw instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ex) {
                throw new RunRestoreException(location, "Invalid 64-bit integer string: " + text, ex);
            }
        }
        throw new RunRestoreException(location, "Expected exact 64-bit integer, got: " + raw);
    }

    private static int parsePositiveInt(Object raw, String location) {
        int value = parseExactInt(raw, location);
        if (value < 1) {
            throw new RunRestoreException(location, "Expected positive integer >= 1, got " + value);
        }
        return value;
    }

    private static int parseNonNegativeInt(Object raw, String location) {
        int value = parseExactInt(raw, location);
        if (value < 0) {
            throw new RunRestoreException(location, "Expected non-negative integer >= 0, got " + value);
        }
        return value;
    }

    private static int parseExactInt(Object raw, String location) {
        if (raw instanceof Integer || raw instanceof Short || raw instanceof Byte) {
            return ((Number) raw).intValue();
        }
        if (raw instanceof Long longVal && longVal >= Integer.MIN_VALUE && longVal <= Integer.MAX_VALUE) {
            return longVal.intValue();
        }
        throw new RunRestoreException(location, "Expected 32-bit integer, got: " + raw);
    }

    private static double parseFiniteDouble(Object raw, String location) {
        if (raw instanceof Number number && Double.isFinite(number.doubleValue())) {
            return number.doubleValue();
        }
        throw new RunRestoreException(location, "Expected finite number, got: " + raw);
    }

    private static boolean parseOptionalBoolean(Object raw, String location, boolean defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        if (raw instanceof Boolean flag) {
            return flag;
        }
        throw new RunRestoreException(location, "Expected boolean, got: " + raw);
    }
}

package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.UpgradeTree;
import karmic.run.NonCombatEncounterModels.EncounterDecision;
import karmic.run.NonCombatEncounterModels.EncounterKey;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared fixtures for non-combat encounter (event) tests. */
final class EncounterTestSupport {

    static final Map<Element, Double> ZERO_MODS = Map.of(
        Element.METAL, 0.0,
        Element.WOOD, 0.0,
        Element.WATER, 0.0,
        Element.FIRE, 0.0,
        Element.EARTH, 0.0
    );

    static final Ability STARTER = selfAbility("a1", "Starter");

    private EncounterTestSupport() {}

    static Ability selfAbility(String id, String name) {
        return new Ability(id, name, AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of());
    }

    static NonCombatEncounterDefinition simpleEvent(int id, String name, int weight) {
        return new NonCombatEncounterDefinition(
            id,
            name,
            weight,
            List.of(),
            new EncounterDecision(
                "Prompt for " + name,
                List.of(new EncounterOption(1, "Continue", List.of(), List.of()))
            ),
            List.of()
        );
    }

    static long countEncounterNodes(FloorMapGenerator.FloorMap map) {
        return map.allNodes().stream().filter(n -> n.category() == NodeCategory.ENCOUNTER).count();
    }

    static InitializedRunState starterState(long seed, List<String> activeIds) {
        Map<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element e : Element.values()) {
            roots.put(e, 10);
        }
        return new InitializedRunState(
            seed,
            new Realm(1, 2, 0),
            100,
            100,
            10.0,
            roots,
            0,
            List.of(),
            List.of(),
            Set.of(),
            activeIds,
            List.of(),
            List.of()
        );
    }

    static RunSession poolBackedSession(
        long seed,
        RunConfig config,
        Map<Integer, List<NonCombatEncounterDefinition>> floorPools,
        Set<EncounterKey> initialOccurred
    ) {
        return new RunSession(
            "run-" + seed,
            starterState(seed, List.of(STARTER.id())),
            new MetaProgressionState(new UpgradeTree(List.of())),
            new GameRandom(seed),
            config,
            RewardPoolCatalog.builder().build(),
            Map.of(STARTER.id(), STARTER),
            floorPools,
            initialOccurred,
            NodeContentGenerator.deferredPlaceholder(),
            RecoveryHealModifier.identity(),
            RewardClaimHandler.noOp(),
            List.of()
        );
    }

    /** Standard 7-floor run of only ENCOUNTER nodes with a single-card ("m1") Realm 1 MEDIUM pool. */
    static RunSession encounterOnlySession(long seed, MetaProgressionState meta) {
        RunConfig config = new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            Map.of(
                NodeCategory.COMBAT, 0,
                NodeCategory.BOUNTY, 0,
                NodeCategory.ENCOUNTER, 100,
                NodeCategory.RECOVERY, 0
            ),
            10,
            10,
            100,
            0,
            List.of(100, 300, 600, 1000)
        );
        Ability mediumRewardAbility = selfAbility("m1", "Medium Ability");
        RewardPoolCatalog catalog = RewardPoolCatalog.builder()
            .putPool(1, RewardQuality.MEDIUM, List.of(new Reward("m1", 10.0, ZERO_MODS)))
            .build();
        return new RunSession(
            "run-" + seed,
            starterState(seed, List.of(STARTER.id())),
            meta,
            new GameRandom(seed),
            config,
            catalog,
            Map.of(STARTER.id(), STARTER, mediumRewardAbility.id(), mediumRewardAbility)
        );
    }
}

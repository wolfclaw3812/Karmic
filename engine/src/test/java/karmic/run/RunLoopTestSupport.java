package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared fixtures for the run-loop, breakthrough and progression tests. */
final class RunLoopTestSupport {

    static final Map<Element, Double> ZERO_MODS = Map.of(
        Element.METAL, 0.0,
        Element.WOOD, 0.0,
        Element.WATER, 0.0,
        Element.FIRE, 0.0,
        Element.EARTH, 0.0
    );

    private RunLoopTestSupport() {}

    static Map<NodeCategory, Integer> onlyCategory(NodeCategory only) {
        Map<NodeCategory, Integer> weights = new EnumMap<>(NodeCategory.class);
        for (NodeCategory category : List.of(
            NodeCategory.COMBAT, NodeCategory.BOUNTY, NodeCategory.ENCOUNTER, NodeCategory.RECOVERY
        )) {
            weights.put(category, category == only ? 100 : 0);
        }
        return Map.copyOf(weights);
    }

    /** Standard-map config whose regular nodes all belong to {@code only}. */
    static RunConfig singleCategoryConfig(
        NodeCategory only,
        int cultivationPerNode,
        int karmaPerNode,
        int victoryKarma,
        int defeatKarma,
        List<Integer> thresholds
    ) {
        return new RunConfig(
            7,
            FloorMapGenerator.MapConfig.standard(),
            onlyCategory(only),
            cultivationPerNode,
            karmaPerNode,
            victoryKarma,
            defeatKarma,
            thresholds
        );
    }

    static InitializedRunState initialState(long seed, int currentHp, int maxHp, Set<String> activeModIds) {
        Map<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element e : Element.values()) {
            roots.put(e, 10);
        }
        return new InitializedRunState(
            seed,
            new Realm(1, 2, 0),
            currentHp,
            maxHp,
            10.0,
            roots,
            0,
            List.of(),
            List.of(),
            activeModIds,
            List.of("a1", "a2"),
            List.of(),
            List.of()
        );
    }

    /**
     * Realm 1 session holding actives a1/a2, with a Realm 1 MEDIUM pool (m1..m4),
     * a Realm 5 LOW pool (r5_low_1..3) and a backup pool (b1..b3).
     */
    static RunSession createSession(
        long seed,
        RunConfig config,
        MetaProgressionState meta,
        int maxHp,
        int currentHp
    ) {
        Map<String, Ability> abilities = Map.ofEntries(
            Map.entry("a1", active("a1")),
            Map.entry("a2", active("a2")),
            Map.entry("m1", active("m1")),
            Map.entry("m2", active("m2")),
            Map.entry("m3", active("m3")),
            Map.entry("m4", active("m4")),
            Map.entry("r5_low_1", active("r5_low_1")),
            Map.entry("r5_low_2", active("r5_low_2")),
            Map.entry("r5_low_3", active("r5_low_3")),
            Map.entry("b1", active("b1")),
            Map.entry("b2", active("b2")),
            Map.entry("b3", active("b3"))
        );
        RewardPoolCatalog catalog = RewardPoolCatalog.builder()
            .putPool(1, RewardQuality.MEDIUM, rewards("m1", "m2", "m3", "m4"))
            .putPool(5, RewardQuality.LOW, rewards("r5_low_1", "r5_low_2", "r5_low_3"))
            .backupPool(rewards("b1", "b2", "b3"))
            .build();
        return new RunSession(
            "run-" + seed,
            initialState(seed, currentHp, maxHp, Set.of()),
            meta,
            new GameRandom(seed),
            config,
            catalog,
            abilities
        );
    }

    static List<Reward> rewards(String... ids) {
        return java.util.Arrays.stream(ids).map(id -> new Reward(id, 10.0, ZERO_MODS)).toList();
    }

    static Ability active(String id) {
        return Ability.withEffectIds(
            id, id, AbilityType.ACTIVE, List.of(QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), List.of("e1")
        );
    }
}

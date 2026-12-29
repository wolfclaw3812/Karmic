package karmic.run;

import karmic.data.VariablesConfig;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.map.FloorMapGenerator;

import java.util.List;
import java.util.Map;
import java.util.Objects;

public record RunConfig(
    int totalFloors,
    FloorMapGenerator.MapConfig mapConfig,
    Map<NodeCategory, Integer> nodeCategoryWeights,
    int baseCultivationPointsPerNode,
    int baseKarmaPointsPerNode,
    int karmaPointsOnVictory,
    int karmaPointsOnDefeat,
    List<Integer> realmBreakthroughThresholds,
    Integer floor1OpeningEncounterId
) {
    public RunConfig(
        int totalFloors,
        FloorMapGenerator.MapConfig mapConfig,
        Map<NodeCategory, Integer> nodeCategoryWeights,
        int baseCultivationPointsPerNode,
        int baseKarmaPointsPerNode,
        int karmaPointsOnVictory,
        int karmaPointsOnDefeat,
        List<Integer> realmBreakthroughThresholds
    ) {
        this(
            totalFloors,
            mapConfig,
            nodeCategoryWeights,
            baseCultivationPointsPerNode,
            baseKarmaPointsPerNode,
            karmaPointsOnVictory,
            karmaPointsOnDefeat,
            realmBreakthroughThresholds,
            null
        );
    }

    public RunConfig {
        if (totalFloors < 1 || totalFloors > FloorMapGenerator.STANDARD_TOTAL_FLOORS) {
            throw new IllegalArgumentException(
                "totalFloors must be between 1 and " + FloorMapGenerator.STANDARD_TOTAL_FLOORS
            );
        }
        Objects.requireNonNull(mapConfig, "mapConfig must not be null");
        Objects.requireNonNull(nodeCategoryWeights, "nodeCategoryWeights must not be null");
        if (baseCultivationPointsPerNode < 0) {
            throw new IllegalArgumentException("baseCultivationPointsPerNode must be non-negative");
        }
        if (baseKarmaPointsPerNode < 0) {
            throw new IllegalArgumentException("baseKarmaPointsPerNode must be non-negative");
        }
        if (karmaPointsOnVictory < 0) {
            throw new IllegalArgumentException("karmaPointsOnVictory must be non-negative");
        }
        if (karmaPointsOnDefeat < 0) {
            throw new IllegalArgumentException("karmaPointsOnDefeat must be non-negative");
        }
        Objects.requireNonNull(realmBreakthroughThresholds, "realmBreakthroughThresholds must not be null");
        if (realmBreakthroughThresholds.size() != RealmProgression.MAX_REALM - RealmProgression.MIN_REALM) {
            throw new IllegalArgumentException(
                "realmBreakthroughThresholds must contain 4 cumulative thresholds for Realms 2 through 5"
            );
        }
        int previous = 0;
        for (Integer threshold : realmBreakthroughThresholds) {
            if (threshold == null || threshold < 0) {
                throw new IllegalArgumentException("Breakthrough thresholds must be non-negative");
            }
            if (threshold < previous) {
                throw new IllegalArgumentException("Cumulative Breakthrough thresholds must be non-decreasing");
            }
            previous = threshold;
        }
        if (floor1OpeningEncounterId != null && floor1OpeningEncounterId < 1) {
            throw new IllegalArgumentException("floor1OpeningEncounterId must be >= 1 when specified");
        }
        nodeCategoryWeights = Map.copyOf(nodeCategoryWeights);
        realmBreakthroughThresholds = List.copyOf(realmBreakthroughThresholds);
    }

    public static RunConfig fromVariables(VariablesConfig variables) {
        Objects.requireNonNull(variables, "variables must not be null");
        return new RunConfig(
            variables.requireInt("total_floors"),
            variables.floorMapConfig(),
            FloorMapGenerator.categoryWeightsFromVariables(variables),
            variables.requireInt("base_cultivation_points_per_node"),
            variables.requireInt("base_karma_points_per_node"),
            variables.requireInt("karma_points_on_victory"),
            variables.requireInt("karma_points_on_defeat"),
            variables.realmBreakthroughThresholds(),
            RunSession.OPENING_ENCOUNTER_ID
        );
    }

    public int thresholdForRealm(int targetRealm) {
        if (targetRealm < 2 || targetRealm > RealmProgression.MAX_REALM) {
            throw new IllegalArgumentException("targetRealm must be in 2..5");
        }
        return realmBreakthroughThresholds.get(targetRealm - 2);
    }
}

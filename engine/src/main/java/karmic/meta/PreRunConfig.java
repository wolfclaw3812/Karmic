package karmic.meta;

import karmic.data.VariablesConfig;
import karmic.engine.EngineContracts.TalentRarity;

import java.util.EnumMap;
import java.util.Map;

public record PreRunConfig(
    int minSpiritRoot,
    int maxSpiritRoot,
    int baseRootRerollCost,
    int baseTalentRerollCost,
    int playerStartingMaxHp,
    double playerStartingSpeed,
    Map<TalentRarity, Integer> talentRarityWeights
) {
    public static final int ABSOLUTE_MAX_SPIRIT_ROOT = 1024;

    public PreRunConfig {
        if (minSpiritRoot < 0) {
            throw new IllegalArgumentException("minSpiritRoot must be non-negative");
        }
        if (maxSpiritRoot < minSpiritRoot || maxSpiritRoot > ABSOLUTE_MAX_SPIRIT_ROOT) {
            throw new IllegalArgumentException(
                "maxSpiritRoot must be in [minSpiritRoot, " + ABSOLUTE_MAX_SPIRIT_ROOT + "]"
            );
        }
        if (baseRootRerollCost < 0) {
            throw new IllegalArgumentException("baseRootRerollCost must be non-negative");
        }
        if (baseTalentRerollCost < 0) {
            throw new IllegalArgumentException("baseTalentRerollCost must be non-negative");
        }
        if (playerStartingMaxHp < 1) {
            throw new IllegalArgumentException("playerStartingMaxHp must be at least 1");
        }
        if (!Double.isFinite(playerStartingSpeed) || playerStartingSpeed < 0) {
            throw new IllegalArgumentException("playerStartingSpeed must be finite and non-negative");
        }
        talentRarityWeights = normalizeTalentRarityWeights(talentRarityWeights);
    }

    public PreRunConfig(
        int minSpiritRoot,
        int maxSpiritRoot,
        int baseRootRerollCost,
        int baseTalentRerollCost,
        int playerStartingMaxHp,
        double playerStartingSpeed
    ) {
        this(
            minSpiritRoot,
            maxSpiritRoot,
            baseRootRerollCost,
            baseTalentRerollCost,
            playerStartingMaxHp,
            playerStartingSpeed,
            uniformTalentRarityWeights()
        );
    }

    public static Map<TalentRarity, Integer> uniformTalentRarityWeights() {
        EnumMap<TalentRarity, Integer> weights = new EnumMap<>(TalentRarity.class);
        for (TalentRarity rarity : TalentRarity.values()) {
            weights.put(rarity, 1);
        }
        return Map.copyOf(weights);
    }

    private static Map<TalentRarity, Integer> normalizeTalentRarityWeights(Map<TalentRarity, Integer> raw) {
        if (raw == null || raw.isEmpty()) {
            return uniformTalentRarityWeights();
        }
        EnumMap<TalentRarity, Integer> normalized = new EnumMap<>(TalentRarity.class);
        long total = 0;
        for (TalentRarity rarity : TalentRarity.values()) {
            int weight = raw.getOrDefault(rarity, 0);
            if (weight < 0) {
                throw new IllegalArgumentException("talentRarityWeights." + rarity.jsonKey() + " must be non-negative");
            }
            normalized.put(rarity, weight);
            total += weight;
        }
        if (total <= 0) {
            throw new IllegalArgumentException("talentRarityWeights must have at least one positive weight");
        }
        return Map.copyOf(normalized);
    }

    public static PreRunConfig fromVariables(VariablesConfig variables) {
        return new PreRunConfig(
            variables.requireInt("min_spirit_root"),
            variables.requireInt("max_spirit_root"),
            variables.requireInt("base_root_reroll_cost"),
            variables.requireInt("base_talent_reroll_cost"),
            variables.requireInt("player_starting_max_hp"),
            variables.requireInt("player_starting_speed"),
            variables.talentRarityWeightsByTier()
        );
    }
}

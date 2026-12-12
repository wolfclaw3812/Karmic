package karmic.meta;

import karmic.data.VariablesConfig;

public record PreRunConfig(
    int minSpiritRoot,
    int maxSpiritRoot,
    int baseRootRerollCost,
    int baseTalentRerollCost,
    int playerStartingMaxHp,
    double playerStartingSpeed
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
    }

    public static PreRunConfig fromVariables(VariablesConfig variables) {
        return new PreRunConfig(
            variables.requireInt("min_spirit_root"),
            variables.requireInt("max_spirit_root"),
            variables.requireInt("base_root_reroll_cost"),
            variables.requireInt("base_talent_reroll_cost"),
            variables.requireInt("player_starting_max_hp"),
            variables.requireInt("player_starting_speed")
        );
    }
}

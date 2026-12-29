package karmic.run;

import karmic.engine.EngineContracts.NonAbilityReward;
import karmic.engine.EngineContracts.NonAbilityRewardEffect;
import karmic.engine.EngineContracts.Reward;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Applies data-driven non-ability reward effects (cultivation, run-permanent max HP, healing)
 * to the active RunSession when claimed.
 */
public final class CatalogRewardClaimHandler implements RewardClaimHandler {
    private final Map<String, NonAbilityReward> rewardsById;

    public CatalogRewardClaimHandler(Collection<NonAbilityReward> rewards) {
        Objects.requireNonNull(rewards, "rewards must not be null");
        Map<String, NonAbilityReward> copy = new LinkedHashMap<>();
        for (NonAbilityReward reward : rewards) {
            Objects.requireNonNull(reward, "reward must not be null");
            copy.put(reward.id(), reward);
        }
        this.rewardsById = Map.copyOf(copy);
    }

    public Map<String, NonAbilityReward> rewardsById() {
        return rewardsById;
    }

    @Override
    public void onClaimNonAbilityReward(RunSession session, Reward reward) {
        Objects.requireNonNull(session, "session must not be null");
        Objects.requireNonNull(reward, "reward must not be null");
        NonAbilityReward definition = rewardsById.get(reward.id());
        if (definition == null) {
            return;
        }
        for (NonAbilityRewardEffect effect : definition.effects()) {
            switch (effect.type()) {
                case ADD_CULTIVATION -> session.addCultivationPoints(effect.amount());
                case INCREASE_MAX_HP -> session.increaseMaxHp(effect.amount());
                case HEAL_HP -> session.healHp(effect.amount());
                case HEAL_HP_PERCENT -> session.healHpPercent(effect.fraction());
            }
        }
    }
}

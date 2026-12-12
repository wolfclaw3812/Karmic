package karmic.run;

import karmic.engine.EngineContracts.Reward;

/**
 * Optional handler invoked when a claimed reward is not an ability in the ability catalog.
 */
@FunctionalInterface
public interface RewardClaimHandler {
    void onClaimNonAbilityReward(RunSession session, Reward reward);

    static RewardClaimHandler noOp() {
        return (session, reward) -> {};
    }
}

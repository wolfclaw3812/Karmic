package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.SpiritGrowthEvent;
import karmic.engine.EngineContracts.SpiritGrowthSpec;
import karmic.engine.EngineContracts.SpiritPercentTrigger;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.run.RunLoopTestSupport.ZERO_MODS;
import static karmic.run.RunLoopTestSupport.active;
import static karmic.run.RunLoopTestSupport.onlyCategory;
import static karmic.run.RunLoopTestSupport.rewards;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Global Spirit growth is capped per completion event; individual percent growth scales per ability
 * and is cleared when that ability is overwritten.
 */
final class SpiritGrowthRunTest {

    private RunSession session;

    @BeforeEach
    void setUp() {
        RunConfig config = new RunConfig(
            7,
            new FloorMapGenerator.MapConfig(2, 2, 1, 1, 1, 1), // 2 single-node columns, then the floor end node
            onlyCategory(NodeCategory.COMBAT),
            10,
            5,
            20,
            0,
            List.of(100, 200, 300, 400)
        );
        Ability highSpirit = new Ability(
            "high_spirit", "High Spirit", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(), null, 4, Set.of(),
            SpiritGrowthSpec.individualPercent(List.of(
                new SpiritPercentTrigger(SpiritGrowthEvent.ON_COMBAT_COMPLETED, 8.0, null),
                new SpiritPercentTrigger(SpiritGrowthEvent.ON_ENEMY_DEFEATED_BY_ABILITY, 12.0, null),
                new SpiritPercentTrigger(SpiritGrowthEvent.ON_COMBAT_ENDED_ABOVE_HP_PERCENT, 15.0, 80.0)
            ))
        );
        Map<String, Ability> catalogAbilities = Map.of(
            "sub_1", globalGrowth("sub_1", SpiritCategory.SUBLIMITY, SpiritGrowthEvent.ON_NODE_COMPLETED),
            "sub_2", globalGrowth("sub_2", SpiritCategory.SUBLIMITY, SpiritGrowthEvent.ON_NODE_COMPLETED),
            "trans_seed", globalGrowth("trans_seed", SpiritCategory.TRANSCENDANCE, SpiritGrowthEvent.ON_FLOOR_COMPLETED),
            "high_spirit", highSpirit,
            "r_1", active("r_1"),
            "r_2", active("r_2"),
            "r_3", active("r_3"),
            "r_4", active("r_4")
        );
        RewardPoolCatalog pool = RewardPoolCatalog.builder()
            .putPool(4, RewardQuality.MEDIUM, rewards("r_1", "r_2", "r_3", "r_4"))
            .backupPool(List.of(new Reward("r_4", 10.0, ZERO_MODS)))
            .build();
        InitializedRunState init = new InitializedRunState(
            77L,
            RealmProgression.realmForLevel(4),
            90,
            100,
            10.0,
            Map.of(Element.METAL, 10, Element.WOOD, 10, Element.WATER, 10, Element.FIRE, 10, Element.EARTH, 10),
            1000,
            List.of(),
            List.of(),
            Set.of(),
            List.of("sub_1", "sub_2", "trans_seed", "high_spirit"),
            List.of(),
            List.of()
        );
        session = new RunSession(
            "spirit-run", init, new MetaProgressionState(new UpgradeTree(List.of())),
            new GameRandom(77L), config, pool, catalogAbilities
        );
    }

    /** Node 1: combat won at 85/100 HP (>= 80%), with high_spirit landing a defeat. */
    private void winFirstCombatAboveHpThresholdWithHighSpiritFinisher() {
        session.enterNode(session.availableNextNodeIds().getFirst());
        session.resolveCombat(CombatResolution.victory(85, Set.of("high_spirit")));
    }

    /** Node 2: combat won at 50/100 HP (< 80%). */
    private void winSecondCombatBelowHpThreshold() {
        winFirstCombatAboveHpThresholdWithHighSpiritFinisher();
        session.declineRewards();
        session.enterNode(session.availableNextNodeIds().getFirst());
        session.resolveCombat(CombatResolution.victory(50));
    }

    /** Claims the node 2 reward into active slot 3, overwriting high_spirit. */
    private void overwriteHighSpiritAfterSecondCombat() {
        winSecondCombatBelowHpThreshold();
        String offeredId = session.pendingRewardOffering().orElseThrow().choices().getFirst().id();
        session.claimReward(offeredId, 3);
    }

    @Test
    void individualPercentGrowthStacksEveryTriggeredCondition() {
        winFirstCombatAboveHpThresholdWithHighSpiritFinisher();

        // 8% (completed) + 12% (defeat by ability) + 15% (ended above 80% HP) = 35%.
        assertEquals(35.0, session.abilityPotencyBonusPercent("high_spirit"), 1e-9);
    }

    @Test
    void globalGrowthIsCappedAtOneStackPerCompletionDespiteDuplicateSources() {
        winFirstCombatAboveHpThresholdWithHighSpiritFinisher();
        session.declineRewards();

        assertEquals(1, session.spiritStacks(SpiritCategory.SUBLIMITY));
        assertEquals(0, session.spiritStacks(SpiritCategory.TRANSCENDANCE));
    }

    @Test
    void laterCombatOnlyAddsPercentForConditionsItMet() {
        winSecondCombatBelowHpThreshold();

        assertEquals(43.0, session.abilityPotencyBonusPercent("high_spirit"), 1e-9);
    }

    @Test
    void overwritingAbilityClearsItsIndividualBonus() {
        overwriteHighSpiritAfterSecondCombat();

        assertEquals(0.0, session.abilityPotencyBonusPercent("high_spirit"), 1e-9);
    }

    @Test
    void claimingNodeRewardCompletesNodeAndGrantsGlobalGrowth() {
        overwriteHighSpiritAfterSecondCombat();

        assertEquals(2, session.spiritStacks(SpiritCategory.SUBLIMITY));
    }

    @Test
    void floorCompletionGrantsFloorCompletedGlobalGrowth() {
        overwriteHighSpiritAfterSecondCombat();

        while (session.currentFloor() == 1) {
            session.enterNode(session.availableNextNodeIds().getFirst());
            session.resolveCombat(CombatResolution.victory(50));
            if (session.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
                session.declineRewards();
            }
        }

        assertEquals(2, session.currentFloor());
        assertEquals(1, session.spiritStacks(SpiritCategory.TRANSCENDANCE));
    }

    private static Ability globalGrowth(String id, SpiritCategory category, SpiritGrowthEvent event) {
        return new Ability(
            id, id, AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF), List.of(), null, 1, Set.of(),
            SpiritGrowthSpec.global(category, event, 1)
        );
    }
}

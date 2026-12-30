package karmic.run;

import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemyEncounterKey;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.NonAbilityReward;
import karmic.engine.EngineContracts.NonAbilityRewardEffect;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.UpgradeTree;
import karmic.run.NonCombatEncounterModels.EncounterDecision;
import karmic.run.NonCombatEncounterModels.EncounterEffect;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static karmic.run.EncounterTestSupport.ZERO_MODS;
import static karmic.run.EncounterTestSupport.selfAbility;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A single encounter option that grants rewards before and after an encounter-triggered cross-floor fight.
 * Option 1 effects, in order:
 * <ol>
 *   <li>grant_reward("a_pre") — pre-combat #1</li>
 *   <li>grant_reward("a_starter") — pre-combat #2, already owned so it falls back to the backup pool</li>
 *   <li>hp_tax (custom, -15 HP)</li>
 *   <li>start_enemy_encounter_pool("enemy_encounters_floor2.json")</li>
 *   <li>grant_reward_pool(current realm, HIGH, count 2) — post-combat, after the standard MEDIUM reward</li>
 *   <li>grant_reward("heal_small") — post-combat, heals 10</li>
 * </ol>
 */
final class EncounterRewardSequencingTest {

    private static final EnemyEncounterKey FLOOR_2_FIGHT = new EnemyEncounterKey(2, 3);

    private final Ability starter = selfAbility("a_starter", "Starter");
    private final Ability preAbility = selfAbility("a_pre", "Pre Gift");
    private final Ability medAbility = selfAbility("a_med", "Medium Drop");
    private final NonAbilityReward healReward = new NonAbilityReward(
        "heal_small", "Restorative Draught", "Heal 10", List.of(NonAbilityRewardEffect.healHp(10))
    );
    private final NonAbilityReward backupInsight = new NonAbilityReward(
        "backup_cult", "Backup Insight", "+2 Cultivation", List.of(NonAbilityRewardEffect.addCultivation(2))
    );

    private RunConfig config;
    private RewardPoolCatalog rewardPools;
    private Map<String, Ability> abilityCatalog;
    private Map<Integer, List<NonCombatEncounterDefinition>> floorPools;
    private CatalogRewardClaimHandler claimHandler;
    private RunSession session;

    @BeforeEach
    void resolveTrialOption() {
        Ability highAbility1 = selfAbility("a_high_1", "High Drop 1");
        Ability highAbility2 = selfAbility("a_high_2", "High Drop 2");
        abilityCatalog = Map.of(
            starter.id(), starter,
            preAbility.id(), preAbility,
            medAbility.id(), medAbility,
            highAbility1.id(), highAbility1,
            highAbility2.id(), highAbility2
        );
        claimHandler = new CatalogRewardClaimHandler(List.of(healReward, backupInsight));
        rewardPools = RewardPoolCatalog.builder()
            .backupPool(List.of(new Reward(backupInsight.id(), 5.0, ZERO_MODS)))
            .putPool(1, RewardQuality.MEDIUM, List.of(new Reward(medAbility.id(), 10.0, ZERO_MODS)))
            .putPool(1, RewardQuality.HIGH, List.of(
                new Reward(preAbility.id(), 10.0, ZERO_MODS),
                new Reward(highAbility1.id(), 10.0, ZERO_MODS),
                new Reward(highAbility2.id(), 10.0, ZERO_MODS)
            ))
            .build();
        NonCombatEncounterDefinition trial = new NonCombatEncounterDefinition(
            1,
            "Cross-Floor Trial",
            100,
            List.of(),
            new EncounterDecision("Accept the trial?", List.of(new EncounterOption(
                1,
                "Accept",
                List.of(
                    EncounterEffect.grantReward(preAbility.id()),
                    EncounterEffect.grantReward(starter.id()),
                    EncounterEffect.custom("hp_tax", Map.of("amount", 15)),
                    EncounterEffect.startEnemyEncounterPool("enemy_encounters_floor2.json"),
                    EncounterEffect.grantRewardPoolByQuality(null, RewardQuality.HIGH, 2),
                    EncounterEffect.grantReward(healReward.id())
                ),
                List.of()
            ))),
            List.of()
        );
        floorPools = Map.of(1, List.of(trial), 2, List.of());
        config = new RunConfig(
            2,
            new FloorMapGenerator.MapConfig(1, 1, 1, 1, 1, 1),
            Map.of(
                NodeCategory.COMBAT, 1,
                NodeCategory.BOUNTY, 0,
                NodeCategory.ENCOUNTER, 100_000,
                NodeCategory.RECOVERY, 0
            ),
            10,
            5,
            50,
            0,
            List.of(100, 200, 300, 400)
        );
        InitializedRunState initial = new InitializedRunState(
            42L,
            RealmProgression.realmForLevel(1),
            100,
            100,
            10.0,
            EncounterTestSupport.starterState(42L, List.of()).spiritRoots(),
            0,
            List.of(),
            List.of(),
            Set.of(),
            List.of(starter.id()),
            List.of(),
            List.of()
        );
        session = new RunSession(
            "run-seq",
            initial,
            new MetaProgressionState(new UpgradeTree(List.of())),
            new GameRandom(42L),
            config,
            rewardPools,
            abilityCatalog,
            floorPools,
            Set.of(),
            NodeContentGenerator.deferredPlaceholder(),
            RecoveryHealModifier.identity(),
            claimHandler,
            List.of()
        );

        session.enterNode(session.availableNextNodeIds().get(0));
        session.resolveEncounterOption(1, resolver());
    }

    private EncounterOptionResolver resolver() {
        EnemyEncounterDefinition floor2Fight = new EnemyEncounterDefinition(
            FLOOR_2_FIGHT.id(), "Floor 2 Challenger", 10, List.of(new EnemySpawn(1, 2)), List.of(), List.of()
        );
        return EncounterOptionResolver.builder()
            .enemyEncounterPoolsByFloor(Map.of(1, List.of(), 2, List.of(floor2Fight)))
            .knownRewardIds(Set.of(
                "a_starter", "a_pre", "a_med", "a_high_1", "a_high_2", healReward.id(), backupInsight.id()
            ))
            .registerEffectHandler("hp_tax", (effect, floor, rng, builder) ->
                builder.addHpDelta(-((Number) effect.params().get("amount")).intValue()))
            .build();
    }

    private RunSession restore(RunSession source) {
        return RunSession.restore(
            source.toInProgressRunRecord(),
            new MetaProgressionState(new UpgradeTree(List.of())),
            config,
            rewardPools,
            abilityCatalog,
            floorPools,
            NodeContentGenerator.deferredPlaceholder(),
            RecoveryHealModifier.identity(),
            claimHandler,
            List.of()
        );
    }

    private static List<String> offeredIds(RunSession s) {
        return s.pendingRewardOffering().orElseThrow().choices().stream().map(Reward::id).toList();
    }

    /** Restores mid pre-combat queue and claims both pre-combat rewards. */
    private RunSession drainPreCombatQueueAfterRestore() {
        RunSession restored = restore(session);
        restored.claimReward(preAbility.id());
        restored.claimReward(backupInsight.id());
        return restored;
    }

    /** Wins the staged fight at 60 HP, restores at the MEDIUM offer and overwrites slot 1 with "a_med". */
    private RunSession claimMediumRewardAfterRestore() {
        RunSession afterPre = drainPreCombatQueueAfterRestore();
        afterPre.resolveCombat(CombatResolution.victory(60));
        RunSession restoredPost = restore(afterPre);
        // Realm 1 has 2 active slots (a_starter, a_pre), so overwrite slot 1.
        restoredPost.claimReward(medAbility.id(), 1);
        return restoredPost;
    }

    @Test
    void customEffectAppliesImmediatelyAndCrossFloorFightIsStaged() {
        assertEquals(85, session.currentHp());
        assertEquals(Optional.of(FLOOR_2_FIGHT), session.pendingTriggeredEnemyEncounter());
    }

    @Test
    void firstPreCombatGrantIsOfferedWithoutCompletingNode() {
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, session.phase());
        assertFalse(session.pendingRewardCompletesNode());
        assertEquals(List.of(preAbility.id()), offeredIds(session));
    }

    @Test
    void combatIsBlockedUntilPreCombatRewardsAreResolved() {
        assertThrows(IllegalStateException.class, () -> session.resolveCombat(CombatResolution.victory(80)));
    }

    @Test
    void restoreMidPreCombatQueuePreservesPhaseAndStagedFight() {
        RunSession restored = restore(session);

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, restored.phase());
        assertEquals(Optional.of(FLOOR_2_FIGHT), restored.pendingTriggeredEnemyEncounter());
    }

    @Test
    void claimingSpecificAbilityRewardEquipsIt() {
        RunSession restored = restore(session);

        restored.claimReward(preAbility.id());

        assertTrue(restored.abilityLoadout().owns(preAbility.id()));
    }

    @Test
    void alreadyOwnedSpecificRewardFallsBackToOneBackupPoolChoice() {
        RunSession restored = restore(session);
        restored.claimReward(preAbility.id());

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, restored.phase());
        assertTrue(restored.pendingRewardOffering().orElseThrow().usedBackupPool());
        assertEquals(List.of(backupInsight.id()), offeredIds(restored));
    }

    @Test
    void claimingNonAbilityBackupRewardAppliesItsEffect() {
        assertEquals(2, drainPreCombatQueueAfterRestore().cultivationPoints());
    }

    @Test
    void drainingPreCombatQueueReturnsToResolvingTheStagedFight() {
        RunSession restored = drainPreCombatQueueAfterRestore();

        assertEquals(RunPhase.RESOLVING_NODE, restored.phase());
        assertEquals(Optional.of(FLOOR_2_FIGHT), restored.pendingTriggeredEnemyEncounter());
    }

    @Test
    void winningStagedFightClearsItAndOffersMediumRewardFirst() {
        RunSession restored = drainPreCombatQueueAfterRestore();

        restored.resolveCombat(CombatResolution.victory(60));

        assertTrue(restored.pendingTriggeredEnemyEncounter().isEmpty());
        assertEquals(60, restored.currentHp());
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, restored.phase());
        assertEquals(RewardQuality.MEDIUM, restored.pendingRewardOffering().orElseThrow().quality());
        assertEquals(List.of(medAbility.id()), offeredIds(restored));
    }

    @Test
    void postCombatPoolGrantRollsLazilyAgainstLiveLoadoutAfterRestore() {
        RunSession restoredPost = claimMediumRewardAfterRestore();

        // "a_pre" was overwritten by "a_med", so it is eligible again in the HIGH pool roll.
        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, restoredPost.phase());
        assertEquals(RewardQuality.HIGH, restoredPost.pendingRewardOffering().orElseThrow().quality());
        assertEquals(2, restoredPost.pendingRewardOffering().orElseThrow().choices().size());
    }

    @Test
    void finalSpecificRewardHealsAndCompletesNode() {
        RunSession restoredPost = claimMediumRewardAfterRestore();
        restoredPost.claimReward(restoredPost.pendingRewardOffering().orElseThrow().choices().get(0).id(), 1);
        assertEquals(List.of(healReward.id()), offeredIds(restoredPost));

        restoredPost.claimReward(healReward.id());

        assertEquals(70, restoredPost.currentHp());
        assertEquals(RunPhase.BETWEEN_NODES, restoredPost.phase());
        assertEquals(1, restoredPost.currentFloor());
        assertEquals(1, restoredPost.currentColumn());
    }
}

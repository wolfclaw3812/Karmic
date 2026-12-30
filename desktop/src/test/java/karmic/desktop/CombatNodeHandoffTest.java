package karmic.desktop;

import karmic.combat.BuiltInCombatDifficultyEffects;
import karmic.combat.CombatSession;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.data.EngineDataBootstrap;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.meta.MetaProgressionState;
import karmic.meta.PermanentUpgradeNode;
import karmic.meta.UpgradeEffectInvocation;
import karmic.run.CombatResolution;
import karmic.run.NodeContent;
import karmic.run.RewardQuality;
import karmic.run.RunConfig;
import karmic.run.RunPhase;
import karmic.run.RunSession;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A combat node entered with difficulty modifiers active, checkpointed mid-node, restored, and handed off
 * to a {@link CombatSession}.
 */
final class CombatNodeHandoffTest {
    private static final int ENCOUNTER_ID = 10;
    private static final int FARMER_ENEMY_ID = 3;
    private static final String HP_MODIFIER = "difficulty_1";
    private static final String SPEED_MODIFIER = "difficulty_2";
    private static final String PLAYER_NAME = "Cultivator";

    @TempDir
    static Path tempRoot;

    private static EngineDataBootstrap bootstrap;
    private static RunConfig combatOnlyConfig;
    private static EnemyTemplate farmer;

    private NodeContent entered;
    private RunSession restoredRun;
    private CombatSession combat;

    @BeforeAll
    static void bootstrapWithSingleFarmerEncounter() throws IOException {
        LiveDataFixture.copyLiveProjectData(tempRoot);
        Files.writeString(
            LiveDataFixture.enemyPoolFile(tempRoot, 1),
            """
            {
              "entries": [
                {
                  "id": %d,
                  "name": "Farmer Skirmish",
                  "weight": 10,
                  "spawns": [{ "slot": 1, "enemyID": %d }],
                  "preDialogue": [{ "speakerID": %d, "text": "Stay off my field!" }],
                  "postDialogue": []
                }
              ]
            }
            """.formatted(ENCOUNTER_ID, FARMER_ENEMY_ID, FARMER_ENEMY_ID)
        );
        bootstrap = EngineDataBootstrap.start(tempRoot);
        combatOnlyConfig = LiveDataFixture.singleCategoryConfig(bootstrap.runConfig(), NodeCategory.COMBAT);
        farmer = bootstrap.enemyTemplatesById().get(FARMER_ENEMY_ID);
    }

    @BeforeEach
    void enterCombatNodeThenCheckpointAndRestore() throws IOException {
        MetaProgressionState meta = metaWithModifiersActive();
        RunSession run = LiveDataFixture.createRun(
            bootstrap, "combat-handoff-save-restore", 77L, meta, combatOnlyConfig, LiveDataFixture.uniformSpiritRoots(5)
        );
        entered = run.enterNode(run.availableNextNodeIds().getFirst());
        restoredRun = LiveDataFixture.saveAndRestore(
            tempRoot.resolve("saves").resolve("profile.json"), bootstrap, run, meta, combatOnlyConfig
        );
        combat = bootstrap.createCombatSession(restoredRun, PLAYER_NAME);
    }

    @Test
    void enteringCombatNodeRollsTheFloorPoolEncounter() {
        assertEquals(ENCOUNTER_ID, entered.enemyEncounterId().orElseThrow());
    }

    @Test
    void restoredCombatSessionCarriesEncounterPreDialogue() {
        assertEquals(1, combat.snapshot().preDialogue().size());
    }

    @Test
    void combatSessionUsesRequestedPlayerName() {
        assertEquals(PLAYER_NAME, combat.player().name());
    }

    @Test
    void enemyKeepsTemplateStatsUntilCombatStarts() {
        assertEquals(farmer.maxHp(), combat.participant(1).maxHp());
        assertEquals(farmer.speed(), combat.participant(1).speed(), 1e-9);
    }

    @Test
    void startingCombatAppliesActiveMaxHpModifier() {
        double percent = activeModifierPercent(BuiltInCombatDifficultyEffects.ENEMY_MAX_HP_PERCENT);
        assertTrue(percent > 0, "fixture requires a positive HP modifier on " + HP_MODIFIER);
        int expectedHp = (int) Math.floor(farmer.maxHp() * (1.0 + percent));

        combat.startCombat();

        assertEquals(expectedHp, combat.participant(1).maxHp());
        assertEquals(expectedHp, combat.participant(1).currentHp());
    }

    @Test
    void startingCombatAppliesActiveSpeedModifier() {
        double percent = activeModifierPercent(BuiltInCombatDifficultyEffects.ENEMY_SPEED_PERCENT);
        assertTrue(percent > 0, "fixture requires a positive speed modifier on " + SPEED_MODIFIER);

        combat.startCombat();

        assertEquals(farmer.speed() * (1.0 + percent), combat.participant(1).speed(), 1e-9);
    }

    @Test
    void victoryOnRestoredRunAwaitsMediumRewardClaim() {
        restoredRun.resolveCombat(CombatResolution.victory(50));

        assertEquals(RunPhase.AWAITING_REWARD_CLAIM, restoredRun.phase());
        assertEquals(RewardQuality.MEDIUM, restoredRun.pendingRewardOffering().orElseThrow().quality());
    }

    private static MetaProgressionState metaWithModifiersActive() {
        MetaProgressionState meta = new MetaProgressionState(bootstrap.upgradeTree());
        List<PermanentUpgradeNode> nodes = bootstrap.upgradeTree().nodesInTopologicalOrder();
        meta.earnKarma(nodes.stream().mapToInt(PermanentUpgradeNode::cost).sum());
        for (PermanentUpgradeNode node : nodes) {
            meta.purchaseUpgrade(node.id());
        }
        meta.activateDifficultyModifier(HP_MODIFIER);
        meta.activateDifficultyModifier(SPEED_MODIFIER);
        return meta;
    }

    private static double activeModifierPercent(String effectId) {
        return List.of(HP_MODIFIER, SPEED_MODIFIER).stream()
            .map(id -> bootstrap.upgradeTree().findDifficultyModifier(id).orElseThrow())
            .flatMap(modifier -> modifier.effects().stream())
            .filter(effect -> effect.effectId().equals(effectId))
            .map(UpgradeEffectInvocation::params)
            .mapToDouble(params -> ((Number) params.get("percent")).doubleValue())
            .sum();
    }
}

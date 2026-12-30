package karmic.desktop;

import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.data.ContentLoadResult;
import karmic.data.EngineDataBootstrap;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.run.NodeContentGenerator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;

import static karmic.desktop.LiveDataFixture.encounter;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cross-validation of enemy encounter pool entries against enemy templates and spawn limits. */
final class EnemyEncounterPoolValidationTest {
    private static final int VALID_DUEL_ID = 1;
    private static final int EVENT_ONLY_ID = 2;
    private static final int UNKNOWN_ENEMY_ID = 3;
    private static final int TOO_MANY_ENEMIES_ID = 4;

    @TempDir
    static Path tempRoot;

    private static EngineDataBootstrap bootstrap;
    private static ContentLoadResult<EnemyEncounterDefinition> floor1;

    @BeforeAll
    static void bootstrapWithMixedValidityFloorOnePool() throws IOException {
        LiveDataFixture.copyLiveProjectData(tempRoot);
        LiveDataFixture.writeEnemyPool(
            tempRoot,
            1,
            encounter(VALID_DUEL_ID, "Valid Duel", 5, 2),
            encounter(EVENT_ONLY_ID, "Event-Only Boss", 0, 16),
            encounter(UNKNOWN_ENEMY_ID, "Missing Enemy Template", 10, 999),
            encounter(TOO_MANY_ENEMIES_ID, "Too Many Enemies", 10, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15)
        );
        bootstrap = EngineDataBootstrap.start(tempRoot);
        floor1 = bootstrap.enemyEncounterPools().get(1);
    }

    @Test
    void keepsValidEncountersIncludingWeightZeroOnes() {
        assertEquals(
            Set.of(VALID_DUEL_ID, EVENT_ONLY_ID),
            floor1.validEntries().stream().map(EnemyEncounterDefinition::id).collect(Collectors.toSet())
        );
    }

    @Test
    void rejectsEncounterReferencingUnknownEnemy() throws IOException {
        assertTrue(floor1.invalidEntries().stream().anyMatch(i -> i.id().equals(String.valueOf(UNKNOWN_ENEMY_ID))));
        assertTrue(warnings().contains("unknown enemyID: 999"));
    }

    @Test
    void rejectsEncounterExceedingMaxEnemiesPerCombat() throws IOException {
        int maxEnemies = bootstrap.variables().requireInt("max_enemies_per_combat");
        assertTrue(floor1.invalidEntries().stream().anyMatch(i -> i.id().equals(String.valueOf(TOO_MANY_ENEMIES_ID))));
        assertTrue(warnings().contains("exceeds max_enemies_per_combat (" + maxEnemies + ")"));
    }

    @Test
    void combatNodesOnlyRollPositiveWeightValidEncounters() {
        NodeContentGenerator generator = bootstrap.nodeContentGenerator();
        FloorMapGenerator.Node combatNode = new FloorMapGenerator.Node("f1-c1", 1, 0, NodeCategory.COMBAT);
        GameRandom random = new GameRandom(123L);
        for (int i = 0; i < 20; i++) {
            EnemyEncounterDefinition selected = generator.generate(1, combatNode, random).enemyEncounter().orElseThrow();
            assertEquals(VALID_DUEL_ID, selected.id());
        }
    }

    private static String warnings() throws IOException {
        return Files.readString(bootstrap.warningLog().path());
    }
}

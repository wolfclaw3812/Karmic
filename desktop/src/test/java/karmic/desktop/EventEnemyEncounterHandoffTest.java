package karmic.desktop;

import karmic.combat.CombatSession;
import karmic.data.EngineDataBootstrap;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.run.EncounterResolution;
import karmic.run.NonCombatEncounterModels.EncounterEffect;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.RunConfig;
import karmic.run.RunSession;
import karmic.map.FloorMapGenerator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static karmic.desktop.LiveDataFixture.encounter;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** A non-combat encounter option can start a weight-0 (event-only) enemy encounter. */
final class EventEnemyEncounterHandoffTest {
    private static final int EVENT_ENCOUNTER_ID = 99;
    private static final String EVENT_ENCOUNTER_NAME = "Event-Only Guardian";
    private static final int GUARDIAN_ENEMY_ID = 16;

    @TempDir
    static Path tempRoot;

    private static EngineDataBootstrap bootstrap;
    private static RunConfig encounterOnlyConfig;

    private CombatSession combat;

    @BeforeAll
    static void bootstrapWithEventOnlyEncounter() throws IOException {
        LiveDataFixture.copyLiveProjectData(tempRoot);
        LiveDataFixture.writeEnemyPool(
            tempRoot,
            1,
            encounter(1, "Regular Fight", 1, 2),
            encounter(EVENT_ENCOUNTER_ID, EVENT_ENCOUNTER_NAME, 0, GUARDIAN_ENEMY_ID)
        );
        bootstrap = EngineDataBootstrap.start(tempRoot);
        RunConfig base = LiveDataFixture.withMapConfig(
            bootstrap.runConfig(), new FloorMapGenerator.MapConfig(2, 2, 1, 1, 1, 1)
        );
        encounterOnlyConfig = LiveDataFixture.withWeights(base, Map.of(
            NodeCategory.COMBAT, 0,
            NodeCategory.BOUNTY, 0,
            NodeCategory.ENCOUNTER, 100,
            NodeCategory.RECOVERY, 1
        ));
    }

    @BeforeEach
    void chooseEncounterOptionThatStartsEventCombat() {
        RunSession run = LiveDataFixture.createRun(bootstrap, "event-combat-handoff", 19L, encounterOnlyConfig);
        run.enterNode(run.availableNextNodeIds().getFirst());
        EncounterOption fightOption = new EncounterOption(
            1,
            "Challenge Guardian",
            List.of(EncounterEffect.startEnemyEncounter(EVENT_ENCOUNTER_ID)),
            List.of()
        );
        EncounterResolution resolution = bootstrap.encounterOptionResolver()
            .resolveOption(fightOption, run.currentFloor(), run.random());
        run.resolveEncounter(resolution);
        combat = bootstrap.startCombatForCurrentNode(run);
    }

    @Test
    void combatUsesTheEventTriggeredEncounter() {
        assertEquals(EVENT_ENCOUNTER_ID, combat.snapshot().encounterId());
        assertEquals(EVENT_ENCOUNTER_NAME, combat.snapshot().encounterName());
    }

    @Test
    void combatSpawnsTheEncounterEnemyFromItsTemplate() {
        assertEquals(bootstrap.enemyTemplatesById().get(GUARDIAN_ENEMY_ID).maxHp(), combat.participant(1).maxHp());
    }
}

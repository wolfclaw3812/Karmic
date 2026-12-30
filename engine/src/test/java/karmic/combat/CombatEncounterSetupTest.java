package karmic.combat;

import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.data.ContentLoadResult;
import karmic.engine.EffectRegistries;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static karmic.combat.CombatTestSupport.DEFAULT_CONFIG;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatEncounterSetupTest {

    @Nested
    class EncounterPoolLoading {
        @TempDir
        Path tempDir;

        private EnemyEncounterPoolLoader loader() throws IOException {
            return new EnemyEncounterPoolLoader(new WarningLog(tempDir.resolve("warnings.log")));
        }

        private List<EnemyEncounterDefinition> loadZeroWeightPool() throws IOException {
            Path pool = tempDir.resolve("zero_weight_pool.json");
            Files.writeString(pool, """
                {
                  "entries": [
                    {
                      "id": 1,
                      "name": "Zero Weight Dialogue",
                      "weight": 0,
                      "spawns": [{ "slot": 1, "enemyID": 1 }],
                      "preDialogue": [
                        { "speakerID": 0, "speakerName": "Player", "text": "Line 1" },
                        { "speakerID": 1, "speakerName": "Foe", "text": "Line 2" }
                      ],
                      "postDialogue": [
                        { "speakerID": 0, "speakerName": "Player", "text": "Done" }
                      ]
                    }
                  ]
                }
                """);
            ContentLoadResult<EnemyEncounterDefinition> result = loader().loadPool(pool);
            assertTrue(result.invalidEntries().isEmpty());
            return result.validEntries();
        }

        private List<EnemyEncounterDefinition> weightedPool() {
            return List.of(
                new EnemyEncounterDefinition(1, "Zero", 0, List.of(new EnemySpawn(1, 1)), List.of(), List.of()),
                new EnemyEncounterDefinition(2, "Five", 5, List.of(new EnemySpawn(1, 1)), List.of(), List.of()),
                new EnemyEncounterDefinition(3, "Ten", 10, List.of(new EnemySpawn(1, 1)), List.of(), List.of())
            );
        }

        @Test
        void projectFloorOnePoolLoadsCleanlyAndYieldsASelection() throws IOException {
            ContentLoadResult<EnemyEncounterDefinition> result = loader().loadPool(
                Path.of("data", "pools", "enemy_encounters_floor1.json")
            );

            assertTrue(result.invalidEntries().isEmpty(), () -> "Invalid entries: " + result.invalidEntries());
            assertFalse(result.validEntries().isEmpty());
            assertTrue(EnemyEncounterPoolLoader.selectWeighted(result.validEntries(), new GameRandom(1L)).isPresent());
        }

        @Test
        void zeroWeightEntryParsesWeightAndDialogueHooks() throws IOException {
            List<EnemyEncounterDefinition> entries = loadZeroWeightPool();

            assertEquals(1, entries.size());
            assertEquals(0, entries.get(0).weight());
            assertEquals(2, entries.get(0).preDialogue().size());
            assertEquals(1, entries.get(0).postDialogue().size());
        }

        @Test
        void allZeroWeightPoolSelectsNothing() throws IOException {
            assertTrue(EnemyEncounterPoolLoader.selectWeighted(loadZeroWeightPool(), new GameRandom(1L)).isEmpty());
        }

        @Test
        void weightedSelectionIsDeterministicForASeed() {
            GameRandom rngA = new GameRandom(77L);
            GameRandom rngB = new GameRandom(77L);
            for (int i = 0; i < 20; i++) {
                assertEquals(
                    EnemyEncounterPoolLoader.selectWeighted(weightedPool(), rngA).orElseThrow().id(),
                    EnemyEncounterPoolLoader.selectWeighted(weightedPool(), rngB).orElseThrow().id()
                );
            }
        }

        @Test
        void zeroWeightEntryIsNeverSelected() {
            GameRandom rng = new GameRandom(77L);
            for (int i = 0; i < 20; i++) {
                assertNotEquals(1, EnemyEncounterPoolLoader.selectWeighted(weightedPool(), rng).orElseThrow().id(),
                    "Weight-0 encounter must never be rolled");
            }
        }
    }

    @Nested
    class EntityIdAssignment {
        private final EnemyTemplate goblin = new EnemyTemplate(1, "Goblin", 20, 10.0, Map.of(), 0, List.of(), List.of());
        private final EnemyTemplate orc = new EnemyTemplate(2, "Orc", 30, 10.0, Map.of(), 0, List.of(), List.of());

        /** Spawns intentionally listed out of slot order: slot 5 (Orc) before slot 2 (Goblin). */
        private CombatSession session() {
            EffectRegistries registries = new EffectRegistries();
            registries.initialize(EffectRegistries.Definitions.empty());
            EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
                1, "Slot Order", 10, List.of(new EnemySpawn(5, 2), new EnemySpawn(2, 1)), List.of(), List.of()
            );
            PlayerCombatSetup player = new PlayerCombatSetup("Hero", 50, 50, 20.0, Map.of(), 0, List.of(), List.of());
            return new CombatSession(DEFAULT_CONFIG, registries, new GameRandom(1L), player, encounter, Map.of(1, goblin, 2, orc));
        }

        @Test
        void playerIsEntityZeroInSlotZero() {
            CombatSession session = session();

            assertEquals(0, session.player().entityId());
            assertEquals(0, session.player().slot());
        }

        @Test
        void enemiesReceiveEntityIdsInAscendingSlotOrder() {
            CombatSession session = session();

            assertEquals(2, session.participant(1).slot());
            assertEquals("Goblin", session.participant(1).name());
            assertEquals(5, session.participant(2).slot());
            assertEquals("Orc", session.participant(2).name());
        }

        @Test
        void playerSideSummonReceivesTheNextEntityId() {
            CombatParticipant ally = session().summonParticipant(CombatSide.PLAYER_SIDE, 2, goblin);

            assertEquals(3, ally.entityId());
            assertEquals(2, ally.slot());
            assertEquals(CombatSide.PLAYER_SIDE, ally.side());
        }

        @Test
        void summonIntoAnOccupiedLivingSlotIsRejected() {
            CombatSession session = session();

            assertThrows(IllegalStateException.class, () -> session.summonParticipant(CombatSide.ENEMY_SIDE, 2, orc));
        }

        @Test
        void entityIdsKeepIncreasingWhenSummoningIntoAVacatedSlot() {
            CombatSession session = session();
            session.summonParticipant(CombatSide.PLAYER_SIDE, 2, goblin);
            session.participant(1).setAlive(false);

            CombatParticipant reinforcement = session.summonParticipant(CombatSide.ENEMY_SIDE, 2, orc);

            assertEquals(4, reinforcement.entityId());
            assertEquals(2, reinforcement.slot());
        }
    }
}

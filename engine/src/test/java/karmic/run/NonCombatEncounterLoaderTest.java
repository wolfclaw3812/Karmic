package karmic.run;

import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterPoolLoader;
import karmic.data.ContentLoadResult;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.run.NonCombatEncounterModels.EncounterEffect;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

final class NonCombatEncounterLoaderTest {

    @TempDir
    Path tempDir;

    private WarningLog log;

    @BeforeEach
    void setUp() throws IOException {
        log = new WarningLog(tempDir.resolve("warnings.log"));
    }

    private ContentLoadResult<NonCombatEncounterDefinition> loadEncounters(String json) throws IOException {
        Path file = Files.createTempFile(tempDir, "encounters", ".json");
        Files.writeString(file, json);
        return new NonCombatEncounterPoolLoader(log).loadPool(file);
    }

    /** Wraps a single option's effects JSON array in a one-entry encounter pool. */
    private static String singleOptionPool(String effectsJson) {
        return """
            {
              "entries": [
                {
                  "id": 1,
                  "name": "Single",
                  "weight": 1,
                  "decision": {
                    "prompt": "P",
                    "options": [ { "id": 1, "label": "Go", "effects": %s } ]
                  }
                }
              ]
            }
            """.formatted(effectsJson);
    }

    private void assertSingleOptionRejected(String effectsJson) throws IOException {
        ContentLoadResult<NonCombatEncounterDefinition> result = loadEncounters(singleOptionPool(effectsJson));

        assertTrue(result.validEntries().isEmpty());
        assertEquals(1, result.invalidEntries().size());
    }

    @Nested
    final class StartEnemyEncounterEffect {

        private ContentLoadResult<NonCombatEncounterDefinition> encounters;
        private ContentLoadResult<EnemyEncounterDefinition> enemyEncounters;

        @BeforeEach
        void loadAmbushAndEventOnlyPack() throws IOException {
            encounters = loadEncounters("""
                {
                  "entries": [
                    {
                      "id": 1,
                      "name": "Ambush",
                      "weight": 5,
                      "preDialogue": [],
                      "decision": {
                        "prompt": "A pack blocks the road.",
                        "options": [
                          {
                            "id": 1,
                            "label": "Fight",
                            "effects": [
                              "lose_hp_small",
                              { "id": "start_enemy_encounter", "enemyEncounterID": 99 }
                            ],
                            "outcomeDialogue": [
                              { "speakerID": 0, "speakerName": "Player", "text": "Here they come!" }
                            ]
                          },
                          { "id": 2, "label": "Sneak away", "effects": [], "outcomeDialogue": [] }
                        ]
                      },
                      "postDialogue": []
                    },
                    {
                      "id": 2,
                      "name": "Disabled Event",
                      "weight": 0,
                      "decision": {
                        "prompt": "Disabled",
                        "options": [ { "id": 1, "label": "Leave", "effects": [] } ]
                      }
                    }
                  ]
                }
                """);
            Path enemyFile = tempDir.resolve("enemy_encounters.json");
            Files.writeString(enemyFile, """
                {
                  "entries": [
                    {
                      "id": 99,
                      "name": "Event-Only Pack",
                      "weight": 0,
                      "spawns": [
                        { "slot": 1, "enemyID": 15 },
                        { "slot": 2, "enemyID": 15 }
                      ],
                      "preDialogue": [],
                      "postDialogue": []
                    }
                  ]
                }
                """);
            enemyEncounters = new EnemyEncounterPoolLoader(log).loadPool(enemyFile);
        }

        private EncounterOption option(int optionId) {
            return NonCombatEncounterPoolLoader.findById(encounters.validEntries(), 1).orElseThrow()
                .decision().findOption(optionId).orElseThrow();
        }

        @Test
        void loadsAllEntriesIncludingWeightZeroEvents() {
            assertTrue(encounters.invalidEntries().isEmpty());
            assertEquals(2, encounters.validEntries().size());
        }

        @Test
        void weightedSelectionNeverPicksWeightZeroEvent() {
            NonCombatEncounterDefinition selected = NonCombatEncounterPoolLoader
                .selectWeighted(encounters.validEntries(), new GameRandom(1))
                .orElseThrow();

            assertEquals(1, selected.id());
        }

        @Test
        void weightZeroEnemyEncounterIsNotSelectableFromPool() {
            assertTrue(enemyEncounters.invalidEntries().isEmpty());
            assertTrue(EnemyEncounterPoolLoader.selectWeighted(enemyEncounters.validEntries(), new GameRandom(1)).isEmpty());
        }

        @Test
        void fightOptionExposesTriggeredEnemyEncounterId() {
            assertEquals(Optional.of(99), option(1).triggeredEnemyEncounterId());
        }

        @Test
        void triggeredWeightZeroEnemyEncounterResolvesById() {
            EnemyEncounterDefinition triggered = NonCombatEncounterPoolLoader
                .resolveTriggeredEnemyEncounter(option(1), enemyEncounters.validEntries())
                .orElseThrow();

            assertEquals(99, triggered.id());
            assertEquals("Event-Only Pack", triggered.name());
            assertEquals(2, triggered.spawns().size());
        }

        @Test
        void optionWithoutCombatTriggerResolvesNoEnemyEncounter() {
            EncounterOption sneak = option(2);

            assertTrue(sneak.triggeredEnemyEncounterId().isEmpty());
            assertTrue(NonCombatEncounterPoolLoader
                .resolveTriggeredEnemyEncounter(sneak, enemyEncounters.validEntries())
                .isEmpty());
        }
    }

    @Nested
    final class MalformedCombatTriggers {

        @Test
        void rejectsStartEnemyEncounterWithoutId() throws IOException {
            assertSingleOptionRejected("[{ \"id\": \"start_enemy_encounter\" }]");
        }

        @Test
        void rejectsBareStartEnemyEncounterString() throws IOException {
            assertSingleOptionRejected("[\"start_enemy_encounter\"]");
        }

        @Test
        void rejectsMultipleStartEnemyEncounterEffects() throws IOException {
            assertSingleOptionRejected("""
                [
                  { "id": "start_enemy_encounter", "enemyEncounterID": 1 },
                  { "id": "start_enemy_encounter", "enemyEncounterID": 2 }
                ]
                """);
        }

        @Test
        void rejectsMixedSpecificAndPoolCombatTriggers() throws IOException {
            assertSingleOptionRejected("""
                [
                  { "id": "start_enemy_encounter", "enemyEncounterID": 1 },
                  { "id": "start_enemy_encounter_pool", "pool": "current_floor" }
                ]
                """);
        }

        @Test
        void rejectsRewardPoolWithOutOfRangeRealmAndZeroCount() throws IOException {
            assertSingleOptionRejected("[{ \"id\": \"grant_reward_pool\", \"realm\": 9, \"quality\": \"MEDIUM\", \"count\": 0 }]");
        }
    }

    @Nested
    final class ParameterizedEffects {

        private EncounterOption richOption;

        @BeforeEach
        void loadRichOption() throws IOException {
            ContentLoadResult<NonCombatEncounterDefinition> result = loadEncounters(singleOptionPool("""
                [
                  { "id": "grant_reward", "rewardID": "cultivation_small" },
                  { "id": "start_enemy_encounter_pool", "pool": "enemy_encounters_floor2.json" },
                  { "id": "grant_reward_pool", "realm": "current", "quality": "HIGH", "count": 4 },
                  { "id": "grant_reward_pool", "pool": "pool_backup.csv", "count": 2 },
                  { "id": "custom_curse", "hpLoss": 5 }
                ]
                """));
            assertTrue(result.invalidEntries().isEmpty());
            richOption = result.validEntries().get(0).decision().findOption(1).orElseThrow();
        }

        @Test
        void preservesEffectOrder() {
            assertEquals(5, richOption.effects().size());
        }

        @Test
        void parsesSpecificRewardGrant() {
            assertEquals(new EncounterEffect.GrantReward("cultivation_small"), richOption.effects().get(0));
        }

        @Test
        void parsesEnemyEncounterPoolFileAndResolvesItsFloor() {
            EncounterEffect effect = richOption.effects().get(1);

            assertEquals(new EncounterEffect.StartEnemyEncounterPool("enemy_encounters_floor2.json"), effect);
            assertEquals(2, ((EncounterEffect.StartEnemyEncounterPool) effect).resolveFloor(1));
        }

        @Test
        void parsesCurrentRealmQualityRewardPool() {
            assertEquals(new EncounterEffect.GrantRewardPool(null, null, RewardQuality.HIGH, 4), richOption.effects().get(2));
        }

        @Test
        void parsesNamedCsvRewardPool() {
            assertEquals(new EncounterEffect.GrantRewardPool("pool_backup.csv", null, null, 2), richOption.effects().get(3));
        }

        @Test
        void parsesUnknownEffectAsCustomEffectWithParams() {
            assertEquals(
                new EncounterEffect.CustomEncounterEffect("custom_curse", Map.of("hpLoss", 5)),
                richOption.effects().get(4)
            );
        }

        @Test
        void explicitRealmRewardPoolDefaultsToMaxRewardChoices() throws IOException {
            ContentLoadResult<NonCombatEncounterDefinition> result = loadEncounters(singleOptionPool(
                "[{ \"id\": \"grant_reward_pool\", \"realm\": 2, \"quality\": \"EXCEPTIONAL\" }]"
            ));

            assertEquals(
                new EncounterEffect.GrantRewardPool(null, 2, RewardQuality.EXCEPTIONAL, RewardSelector.MAX_REWARD_CHOICES),
                result.validEntries().get(0).decision().findOption(1).orElseThrow().effects().get(0)
            );
        }
    }
}

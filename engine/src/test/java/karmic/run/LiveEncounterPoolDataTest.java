package karmic.run;

import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemyEncounterKey;
import karmic.combat.EnemyEncounterPoolLoader;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import karmic.map.FloorMapGenerator;
import karmic.run.NonCombatEncounterModels.EncounterEffect;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks the live workspace encounter pools in {@code data/pools}. Expectations are derived from the data files
 * themselves so content tuning does not break these tests; only structural invariants are asserted.
 */
final class LiveEncounterPoolDataTest {

    private static final Path DATA_DIR = Path.of("data");
    private static final Path POOLS_DIR = DATA_DIR.resolve("pools");
    private static final int FLOORS = 7;

    @TempDir
    Path tempDir;

    private WarningLog log;

    @BeforeEach
    void setUp() throws IOException {
        log = new WarningLog(tempDir.resolve("warnings.log"));
    }

    @Test
    void floor1NonCombatPoolLoadsWithoutInvalidEntries() throws IOException {
        ContentLoadResult<NonCombatEncounterDefinition> pool =
            new NonCombatEncounterPoolLoader(log).loadPool(POOLS_DIR.resolve("encounters_floor1.json"));

        assertTrue(pool.invalidEntries().isEmpty(), () -> "Invalid entries: " + pool.invalidEntries());
        assertFalse(pool.validEntries().isEmpty());
    }

    @Test
    void floor1EnemyPoolLoadsEveryEntryInTheFile() throws IOException {
        Path file = POOLS_DIR.resolve("enemy_encounters_floor1.json");
        int entriesInFile = new ObjectMapper().readTree(file.toFile()).required("entries").size();

        ContentLoadResult<EnemyEncounterDefinition> pool = new EnemyEncounterPoolLoader(log).loadPool(file);

        assertTrue(pool.invalidEntries().isEmpty(), () -> "Invalid entries: " + pool.invalidEntries());
        assertEquals(entriesInFile, pool.validEntries().size());
    }

    @Test
    void floor1CombatTriggersReferenceExistingFloor1EnemyEncounters() throws IOException {
        List<EnemyEncounterDefinition> enemies = loadEnemyPools().get(1);

        for (NonCombatEncounterDefinition event : loadFloor1Events()) {
            for (EncounterOption option : event.decision().options()) {
                option.triggeredEnemyEncounterId().ifPresent(id -> assertTrue(
                    EnemyEncounterPoolLoader.findById(enemies, id).isPresent(),
                    "Event " + event.id() + " option " + option.id() + " references missing enemy encounter " + id
                ));
            }
        }
    }

    @Test
    void allFloorNonCombatPoolsLoadWithoutInvalidEntries() throws IOException {
        Map<Integer, ContentLoadResult<NonCombatEncounterDefinition>> loaded =
            new NonCombatEncounterPoolLoader(log).loadFloorPools(POOLS_DIR, FLOORS);

        for (int floor = 1; floor <= FLOORS; floor++) {
            ContentLoadResult<NonCombatEncounterDefinition> pool = loaded.get(floor);
            assertNotNull(pool, "Missing pool for floor " + floor);
            assertTrue(pool.invalidEntries().isEmpty(), "Floor " + floor + " has invalid entries");
        }
    }

    @Test
    void possibleEncounterCountIsDistinctPositiveWeightIds() throws IOException {
        for (Map.Entry<Integer, List<NonCombatEncounterDefinition>> entry : loadValidFloorPools().entrySet()) {
            int expected = (int) entry.getValue().stream()
                .filter(e -> e.weight() > 0)
                .map(NonCombatEncounterDefinition::id)
                .distinct()
                .count();
            assertEquals(expected, NonCombatEncounterPoolLoader.countPossibleEncounters(entry.getValue()),
                "Floor " + entry.getKey());
        }
    }

    @Test
    void floor1HasAtLeastOnePositiveWeightEvent() throws IOException {
        assertTrue(NonCombatEncounterPoolLoader.countPossibleEncounters(loadValidFloorPools().get(1)) > 0);
    }

    @Test
    void generatedRunsNeverHaveMoreEventNodesThanPossibleEventsPerFloor() throws IOException {
        Map<Integer, List<NonCombatEncounterDefinition>> pools = loadValidFloorPools();
        RunConfig config = new RunConfig(
            FLOORS,
            FloorMapGenerator.MapConfig.standard(),
            Map.of(
                NodeCategory.COMBAT, 50,
                NodeCategory.BOUNTY, 20,
                NodeCategory.ENCOUNTER, 25,
                NodeCategory.RECOVERY, 20
            ),
            1,
            1,
            5,
            0,
            List.of(9, 21, 36, 55)
        );

        for (long seed = 1L; seed <= 25L; seed++) {
            RunSession session = EncounterTestSupport.poolBackedSession(seed, config, pools, Set.of());
            for (int floor = 1; floor <= FLOORS; floor++) {
                int possibleEvents = NonCombatEncounterPoolLoader.countPossibleEncounters(pools.get(floor));
                long eventNodes = EncounterTestSupport.countEncounterNodes(session.floorMap(floor));
                assertTrue(eventNodes <= possibleEvents,
                    "Seed " + seed + " floor " + floor + " generated " + eventNodes
                        + " event nodes with only " + possibleEvents + " possible events");
            }
        }
    }

    // --- Live option resolution (effects -> EncounterResolution) ---

    @Test
    void liveFloor1OptionsQueueRewardGrantsAroundTheirCombatTrigger() throws IOException {
        EncounterOptionResolver resolver = liveResolver();
        int checked = 0;
        for (LiveOption live : resolvableFloor1Options()) {
            EncounterResolution resolution = resolver.resolveOption(live.option(), 1, new GameRandom(10L + checked));

            List<RewardGrantSpec> expectedPre = new ArrayList<>();
            List<RewardGrantSpec> expectedPost = new ArrayList<>();
            boolean afterCombat = false;
            for (EncounterEffect effect : live.option().effects()) {
                if (effect instanceof EncounterEffect.StartEnemyEncounter
                    || effect instanceof EncounterEffect.StartEnemyEncounterPool) {
                    afterCombat = true;
                } else {
                    (afterCombat ? expectedPost : expectedPre).add(RewardGrantSpec.fromEncounterEffect(effect));
                }
            }
            assertEquals(expectedPre, resolution.preCombatRewardGrants(), live.describe());
            assertEquals(expectedPost, resolution.postCombatRewardGrants(), live.describe());
            checked++;
        }
        assertTrue(checked > 0, "Expected live floor 1 options to verify");
    }

    @Test
    void liveFloor1SpecificCombatTriggersStageThatFloor1Fight() throws IOException {
        EncounterOptionResolver resolver = liveResolver();
        int checked = 0;
        for (LiveOption live : resolvableFloor1Options()) {
            if (live.option().triggeredEnemyEncounterId().isEmpty()) {
                continue;
            }
            EncounterResolution resolution = resolver.resolveOption(live.option(), 1, new GameRandom(11L));

            assertEquals(
                new EnemyEncounterKey(1, live.option().triggeredEnemyEncounterId().get()),
                resolution.triggeredEnemyEncounterKey(1).orElseThrow(),
                live.describe()
            );
            checked++;
        }
        assertTrue(checked > 0, "Expected at least one live floor 1 option with start_enemy_encounter");
    }

    @Test
    void liveFloor1PoolCombatTriggersRollPositiveWeightFightFromTargetFloor() throws IOException {
        EncounterOptionResolver resolver = liveResolver();
        int checked = 0;
        for (LiveOption live : resolvableFloor1Options()) {
            for (EncounterEffect effect : live.option().effects()) {
                if (!(effect instanceof EncounterEffect.StartEnemyEncounterPool poolEffect)) {
                    continue;
                }
                EncounterResolution resolution = resolver.resolveOption(live.option(), 1, new GameRandom(13L));

                EnemyEncounterKey rolled = resolution.triggeredEnemyEncounterKey(1).orElseThrow();
                assertEquals(poolEffect.resolveFloor(1), rolled.floor(), live.describe());
                assertTrue(resolver.findEnemyEncounter(rolled).orElseThrow().weight() > 0,
                    "Pool-rolled enemy encounter must have positive weight: " + live.describe());
                checked++;
            }
        }
        assertTrue(checked > 0, "Expected at least one live floor 1 option with start_enemy_encounter_pool");
    }

    @Test
    void liveFloor1NamedRewardPoolsReferenceExistingCsvFiles() throws IOException {
        int checked = 0;
        for (LiveOption live : resolvableFloor1Options()) {
            for (EncounterEffect effect : live.option().effects()) {
                if (effect instanceof EncounterEffect.GrantRewardPool pool && pool.usesPoolFile()) {
                    assertTrue(Files.isRegularFile(POOLS_DIR.resolve(pool.pool())),
                        "Missing reward pool file " + pool.pool() + ": " + live.describe());
                    checked++;
                }
            }
        }
        assertTrue(checked > 0, "Expected at least one live floor 1 named reward pool grant");
    }

    @Test
    void liveOpeningEncounterExistsAndStartsWithoutCombat() throws IOException {
        NonCombatEncounterDefinition opening = NonCombatEncounterPoolLoader
            .findById(loadFloor1Events(), RunSession.OPENING_ENCOUNTER_ID)
            .orElseThrow();

        for (EncounterOption option : opening.decision().options()) {
            EncounterResolution resolution = liveResolver().resolveOption(option, 1, new GameRandom(12L));
            assertFalse(resolution.triggersEnemyEncounter(), "Opening option " + option.id());
        }
    }

    private record LiveOption(NonCombatEncounterDefinition event, EncounterOption option) {
        String describe() {
            return "event " + event.id() + " ('" + event.name() + "') option " + option.id();
        }
    }

    /** Floor 1 options whose effects are all built-in (custom effects need registered handlers). */
    private List<LiveOption> resolvableFloor1Options() throws IOException {
        List<LiveOption> options = new ArrayList<>();
        for (NonCombatEncounterDefinition event : loadFloor1Events()) {
            for (EncounterOption option : event.decision().options()) {
                boolean builtInOnly = option.effects().stream()
                    .noneMatch(e -> e instanceof EncounterEffect.CustomEncounterEffect);
                if (builtInOnly) {
                    options.add(new LiveOption(event, option));
                }
            }
        }
        return options;
    }

    private EncounterOptionResolver liveResolver() throws IOException {
        Set<String> knownRewardIds = new HashSet<>();
        new ContentLoader(log).loadRewards(DATA_DIR.resolve("rewards.json"))
            .validEntries()
            .forEach(r -> knownRewardIds.add(r.id()));
        return EncounterOptionResolver.builder()
            .enemyEncounterPoolsByFloor(loadEnemyPools())
            .knownRewardIds(knownRewardIds)
            .build();
    }

    private List<NonCombatEncounterDefinition> loadFloor1Events() throws IOException {
        return new NonCombatEncounterPoolLoader(log).loadPool(POOLS_DIR.resolve("encounters_floor1.json")).validEntries();
    }

    private Map<Integer, List<EnemyEncounterDefinition>> loadEnemyPools() throws IOException {
        Map<Integer, List<EnemyEncounterDefinition>> pools = new LinkedHashMap<>();
        new EnemyEncounterPoolLoader(log).loadFloorPools(POOLS_DIR, FLOORS)
            .forEach((floor, result) -> pools.put(floor, result.validEntries()));
        return pools;
    }

    private Map<Integer, List<NonCombatEncounterDefinition>> loadValidFloorPools() throws IOException {
        Map<Integer, List<NonCombatEncounterDefinition>> pools = new LinkedHashMap<>();
        new NonCombatEncounterPoolLoader(log).loadFloorPools(POOLS_DIR, FLOORS)
            .forEach((floor, result) -> pools.put(floor, result.validEntries()));
        return pools;
    }
}

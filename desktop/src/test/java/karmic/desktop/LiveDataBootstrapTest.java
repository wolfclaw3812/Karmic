package karmic.desktop;

import karmic.combat.BuiltInCombatDifficultyEffects;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.data.EngineDataBootstrap;
import karmic.engine.EngineContracts.Talent;
import karmic.localization.Localization;
import karmic.map.FloorMapGenerator;
import karmic.meta.PreRunUpgradeEffects;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Boots the engine through the desktop module's definitions against a temp copy of the live data tree. */
final class LiveDataBootstrapTest {
    @TempDir
    static Path tempRoot;

    private static EngineDataBootstrap bootstrap;

    @BeforeAll
    static void bootstrapFromCopiedLiveData() throws IOException {
        LiveDataFixture.copyLiveProjectData(tempRoot);
        bootstrap = EngineDataBootstrap.start(tempRoot, KarmicDesktopApp.bootstrapDefinitions());
    }

    @Test
    void initializesEffectRegistries() {
        assertTrue(bootstrap.effectRegistries().isInitialized());
    }

    @Test
    void writesWarningLogUnderProjectLogsDirectory() {
        assertTrue(Files.isRegularFile(tempRoot.resolve("logs").resolve("warnings.log")));
    }

    @Test
    void configuresStandardFloorCount() {
        assertEquals(FloorMapGenerator.STANDARD_TOTAL_FLOORS, bootstrap.variables().requireInt("total_floors"));
    }

    @Test
    void loadsTalentsWithoutInvalidEntriesOrWarnings() throws IOException {
        assertTrue(bootstrap.talents().invalidEntries().isEmpty());
        assertFalse(bootstrap.talents().validEntries().isEmpty());
        assertFalse(warningLog().contains("talents.json"));
    }

    @Test
    void localizesTalentNamesFromData() throws IOException {
        for (Talent talent : bootstrap.talents().validEntries()) {
            assertEquals(talent.name(), bootstrap.localization().text(Localization.talentNameKey(talent.id())));
        }
    }

    @Test
    void loadsEnemiesWithoutInvalidEntriesOrWarnings() throws IOException {
        assertTrue(bootstrap.enemies().invalidEntries().isEmpty());
        assertFalse(bootstrap.enemies().validEntries().isEmpty());
        assertFalse(warningLog().contains("enemies.json"));
    }

    @Test
    void localizesEnemyNamesFromData() throws IOException {
        for (EnemyTemplate enemy : bootstrap.enemies().validEntries()) {
            assertEquals(enemy.name(), bootstrap.localization().text(Localization.enemyNameKey(enemy.enemyId())));
        }
    }

    @Test
    void localizesBasicAttackAbilityName() throws IOException {
        assertFalse(bootstrap.localization().text(Localization.abilityNameKey("basic_1_attack")).isBlank());
    }

    @Test
    void localeWithoutCatalogFallsBackToEnglish() throws IOException {
        Localization french = bootstrap.loadLocalization(Locale.FRENCH);
        for (EnemyTemplate enemy : bootstrap.enemies().validEntries()) {
            String key = Localization.enemyNameKey(enemy.enemyId());
            assertEquals(bootstrap.localization().text(key), french.text(key));
        }
    }

    @Test
    void loadsOneEnemyEncounterPoolPerFloor() {
        assertEquals(bootstrap.variables().requireInt("total_floors"), bootstrap.enemyEncounterPools().size());
    }

    @Test
    void floorOneEnemyEncounterPoolIsAuthored() {
        assertFalse(bootstrap.validEnemyEncounterPools().get(1).isEmpty());
        assertTrue(bootstrap.isFloorCombatAvailable(1));
    }

    @ParameterizedTest
    @MethodSource("floors")
    void enemyEncounterPoolHasNoInvalidEntries(int floor) {
        assertTrue(bootstrap.enemyEncounterPools().get(floor).invalidEntries().isEmpty());
    }

    @ParameterizedTest
    @MethodSource("floors")
    void floorCombatIsAvailableExactlyWhenItsPoolHasValidEncounters(int floor) {
        assertEquals(
            !bootstrap.validEnemyEncounterPools().get(floor).isEmpty(),
            bootstrap.isFloorCombatAvailable(floor)
        );
    }

    @Test
    void everyAuthoredEncounterSpawnsKnownEnemies() {
        for (List<EnemyEncounterDefinition> pool : bootstrap.validEnemyEncounterPools().values()) {
            for (EnemyEncounterDefinition encounter : pool) {
                for (EnemySpawn spawn : encounter.spawns()) {
                    assertTrue(
                        bootstrap.enemyTemplatesById().containsKey(spawn.enemyId()),
                        "Encounter " + encounter.id() + " spawns unknown enemy " + spawn.enemyId()
                    );
                }
            }
        }
    }

    @Test
    void loadsUpgradeTreeFromAllValidUpgrades() {
        assertTrue(bootstrap.upgrades().invalidEntries().isEmpty());
        assertFalse(bootstrap.upgradeTree().isEmpty());
        assertEquals(bootstrap.upgrades().validEntries().size(), bootstrap.upgradeTree().size());
    }

    @Test
    void loadsDifficultyModifiersIntoUpgradeTree() {
        assertTrue(bootstrap.difficultyModifiers().invalidEntries().isEmpty());
        assertFalse(bootstrap.upgradeTree().difficultyModifiers().isEmpty());
        assertEquals(
            bootstrap.difficultyModifiers().validEntries().size(),
            bootstrap.upgradeTree().difficultyModifiers().size()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
        PreRunUpgradeEffects.ADD_MAX_HP,
        PreRunUpgradeEffects.REDUCE_ROOT_REROLL_BASE_COST,
        BuiltInCombatDifficultyEffects.ENEMY_MAX_HP_PERCENT,
        BuiltInCombatDifficultyEffects.ENEMY_SPEED_PERCENT
    })
    void registersBuiltInUpgradeAndDifficultyEffects(String effectId) {
        assertTrue(bootstrap.effectRegistries().upgradeAndModifier().find(effectId).isPresent());
    }

    static IntStream floors() {
        return IntStream.rangeClosed(1, FloorMapGenerator.STANDARD_TOTAL_FLOORS);
    }

    private static String warningLog() throws IOException {
        return Files.readString(tempRoot.resolve("logs").resolve("warnings.log"));
    }
}

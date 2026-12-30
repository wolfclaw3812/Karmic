package karmic.run;

import karmic.data.DataLoadException;
import karmic.data.VariablesConfig;
import karmic.data.VariablesLoader;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class RealmThresholdAndKarmaConversionTest {

    @TempDir
    Path tempDir;

    private WarningLog warningLog;
    private VariablesLoader loader;

    @BeforeEach
    void setUp() throws Exception {
        warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        loader = new VariablesLoader(warningLog);
    }

    @Test
    void cultivationCubeRootConversionIsExactAndRoundsDown() {
        assertEquals(0, RealmProgression.cultivationToKarma(0));
        assertEquals(1, RealmProgression.cultivationToKarma(1));
        assertEquals(1, RealmProgression.cultivationToKarma(7));
        assertEquals(2, RealmProgression.cultivationToKarma(8));
        assertEquals(2, RealmProgression.cultivationToKarma(26));
        assertEquals(3, RealmProgression.cultivationToKarma(27));
        assertEquals(4, RealmProgression.cultivationToKarma(64));
        assertEquals(9, RealmProgression.cultivationToKarma(999));
        assertEquals(10, RealmProgression.cultivationToKarma(1000));
        assertEquals(100, RealmProgression.cultivationToKarma(1_000_000));
    }

    @Test
    void loadsFourResolvedBreakthroughThresholdsInOrder() throws Exception {
        VariablesConfig resolved = load("10", "30", "70", "150");

        assertEquals(List.of(10, 30, 70, 150), resolved.realmBreakthroughThresholds());
    }

    @Test
    void runConfigMapsThresholdsToTargetRealms() throws Exception {
        RunConfig runConfig = RunConfig.fromVariables(load("10", "30", "70", "150"));

        assertEquals(10, runConfig.thresholdForRealm(2));
        assertEquals(30, runConfig.thresholdForRealm(3));
        assertEquals(70, runConfig.thresholdForRealm(4));
        assertEquals(150, runConfig.thresholdForRealm(5));
    }

    @Test
    void todoThresholdsAreReportedUnresolvedAndCannotBeRead() throws Exception {
        VariablesConfig withTodos = load("\"TODO\"", "\"TODO\"", "\"TODO\"", "\"TODO\"");

        assertTrue(withTodos.unresolvedKeys().containsAll(VariablesLoader.REALM_BREAKTHROUGH_THRESHOLD_KEYS));
        assertThrows(IllegalStateException.class, withTodos::realmBreakthroughThresholds);
    }

    @Test
    void decreasingThresholdsAreRejectedAndLogged() throws Exception {
        Path decreasingFile = write("50", "\"TODO\"", "40", "100");

        assertThrows(DataLoadException.class, () -> loader.load(decreasingFile));
        assertTrue(Files.readString(warningLog.path())
            .contains("realm_4_breakthrough_threshold must not be less than realm_2_breakthrough_threshold"));
    }

    private VariablesConfig load(String r2, String r3, String r4, String r5) throws Exception {
        return loader.load(write(r2, r3, r4, r5));
    }

    private Path write(String r2, String r3, String r4, String r5) throws Exception {
        Path file = tempDir.resolve("variables.json");
        Files.writeString(file, variablesJson(r2, r3, r4, r5));
        return file;
    }

    private static String variablesJson(String r2, String r3, String r4, String r5) {
        return """
            {
              "max_nested_trigger_depth": 10,
              "max_enemies_per_combat": 10,
              "max_qi_per_element": 1024,
              "max_spirit_root": 1024,
              "min_spirit_root": 0,
              "max_status_stacks": 65535,
              "vulnerable_attack_multiplier": 1.4,
              "weak_attack_multiplier": 0.75,
              "ferocity_attack_multiplier": 1.1,
              "total_floors": 7,
              "min_columns_per_floor": 8,
              "max_columns_per_floor": 8,
              "min_nodes_per_column": 1,
              "max_nodes_per_column": 4,
              "min_node_connections": 1,
              "max_node_connections": 3,
              "node_category_weights": {
                "combat": 20,
                "bounty": 20,
                "encounter": 20,
                "recovery": 20
              },
              "talent_rarity_weights": {
                "common": 60,
                "uncommon": 25,
                "rare": 12,
                "legendary": 3
              },
              "base_talent_reroll_cost": 5,
              "base_root_reroll_cost": 2,
              "base_cultivation_points_per_node": 2,
              "base_karma_points_per_node": 1,
              "karma_points_on_victory": 5,
              "karma_points_on_defeat": 0,
              "realm_2_breakthrough_threshold": %s,
              "realm_3_breakthrough_threshold": %s,
              "realm_4_breakthrough_threshold": %s,
              "realm_5_breakthrough_threshold": %s,
              "realm_1_base_qi_drawn": "TODO",
              "realm_2_base_qi_drawn": "TODO",
              "realm_3_base_qi_drawn": "TODO",
              "realm_4_base_qi_drawn": "TODO",
              "realm_5_base_qi_drawn": "TODO",
              "player_starting_max_hp": "TODO",
              "player_starting_speed": "TODO"
            }
            """.formatted(r2, r3, r4, r5);
    }
}

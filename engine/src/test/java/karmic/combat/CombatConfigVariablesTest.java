package karmic.combat;

import karmic.data.DataLoadException;
import karmic.data.VariablesConfig;
import karmic.data.VariablesLoader;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatConfigVariablesTest {

    @TempDir
    Path tempDir;
    private WarningLog warningLog;
    private VariablesLoader loader;

    @BeforeEach
    void setUp() throws IOException {
        warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        loader = new VariablesLoader(warningLog);
    }

    private Path writeVariables(String name, String r1, String r2, String r3, String r4, String r5) throws IOException {
        Path file = tempDir.resolve(name);
        Files.writeString(file, variablesJson(r1, r2, r3, r4, r5));
        return file;
    }

    private VariablesConfig loadResolved() throws Exception {
        return loader.load(writeVariables("variables-resolved.json", "2", "3", "4", "5", "6"));
    }

    @Test
    void baseQiDrawnLoadsInRealmOrder() throws Exception {
        VariablesConfig resolved = loadResolved();

        assertEquals(List.of(2, 3, 4, 5, 6), resolved.baseQiDrawnByRealm());
        assertEquals(2, resolved.baseQiDrawnForRealm(1));
        assertEquals(6, resolved.baseQiDrawnForRealm(5));
    }

    @Test
    void combatConfigExposesBaseQiDrawnForEachRealm() throws Exception {
        CombatConfig config = CombatConfig.fromVariables(loadResolved());

        for (int realm = 1; realm <= 5; realm++) {
            assertEquals(realm + 1, config.baseQiDrawnForRealm(realm));
        }
    }

    @Test
    void combatConfigRejectsRealmsOutsideOneToFive() throws Exception {
        CombatConfig config = CombatConfig.fromVariables(loadResolved());

        assertThrows(IllegalArgumentException.class, () -> config.baseQiDrawnForRealm(0));
        assertThrows(IllegalArgumentException.class, () -> config.baseQiDrawnForRealm(6));
    }

    @Test
    void todoValuesAreReportedUnresolvedAndCannotBeRead() throws Exception {
        String todo = "\"TODO\"";
        VariablesConfig withTodos = loader.load(writeVariables("variables-todo.json", todo, todo, todo, todo, todo));

        assertTrue(withTodos.unresolvedKeys().containsAll(VariablesLoader.BASE_QI_DRAWN_BY_REALM_KEYS));
        assertThrows(IllegalStateException.class, withTodos::baseQiDrawnByRealm);
    }

    @Test
    void negativeValueFailsLoadingAndLogsAWarning() throws Exception {
        Path negative = writeVariables("variables-negative.json", "2", "-1", "4", "5", "6");

        assertThrows(DataLoadException.class, () -> loader.load(negative));
        assertTrue(Files.readString(warningLog.path()).contains("realm_2_base_qi_drawn must not be negative"));
    }

    private static String variablesJson(String r1, String r2, String r3, String r4, String r5) {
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
              "base_cultivation_points_per_node": 1,
              "base_karma_points_per_node": 1,
              "karma_points_on_victory": 5,
              "karma_points_on_defeat": 0,
              "realm_2_breakthrough_threshold": 9,
              "realm_3_breakthrough_threshold": 21,
              "realm_4_breakthrough_threshold": 36,
              "realm_5_breakthrough_threshold": 55,
              "realm_1_base_qi_drawn": %s,
              "realm_2_base_qi_drawn": %s,
              "realm_3_base_qi_drawn": %s,
              "realm_4_base_qi_drawn": %s,
              "realm_5_base_qi_drawn": %s,
              "player_starting_max_hp": "TODO",
              "player_starting_speed": "TODO"
            }
            """.formatted(r1, r2, r3, r4, r5);
    }
}

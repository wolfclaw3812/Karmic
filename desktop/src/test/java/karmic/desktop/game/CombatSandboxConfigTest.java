package karmic.desktop.game;

import karmic.combat.CombatSession;
import karmic.combat.CombatSnapshot.CombatPhase;
import karmic.data.EngineDataBootstrap;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.game.CombatSandboxConfig.EncounterChoice;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatSandboxConfigTest {
    private static EngineDataBootstrap bootstrap;
    private static List<Ability> actives;
    private static List<Ability> passives;

    @BeforeAll
    static void loadBootstrap() throws Exception {
        Path root = Files.isDirectory(Path.of("data"))
            ? Path.of("").toAbsolutePath().normalize()
            : Path.of("..").toAbsolutePath().normalize();
        bootstrap = EngineDataBootstrap.start(root, KarmicDesktopApp.bootstrapDefinitions(), Locale.ENGLISH);
        actives = bootstrap.abilities().validEntries().stream().filter(a -> a.type() == AbilityType.ACTIVE).toList();
        passives = bootstrap.abilities().validEntries().stream().filter(a -> a.type() == AbilityType.PASSIVE).toList();
        assertTrue(actives.size() >= 5, "slot-capacity tests need at least 5 active abilities in live data");
        assertTrue(passives.size() >= 2, "slot-capacity tests need at least 2 passive abilities in live data");
    }

    @Test
    void defaultsStartAtRealmOne() {
        assertEquals(1, CombatSandboxConfig.defaults(bootstrap).realmLevel());
    }

    @Test
    void defaultsUsePlayerStartingHealthFromVariables() {
        assertEquals(
            bootstrap.variables().requireInt("player_starting_max_hp"),
            CombatSandboxConfig.defaults(bootstrap).health()
        );
    }

    @Test
    void defaultsUsePlayerStartingSpeedFromVariables() {
        double expectedSpeed = bootstrap.variables().findDouble("player_starting_speed")
            .orElseGet(() -> bootstrap.variables().findInt("player_starting_speed").orElse(20));
        assertEquals(expectedSpeed, CombatSandboxConfig.defaults(bootstrap).speed());
    }

    @Test
    void defaultsPreselectAnEncounter() {
        assertNotNull(CombatSandboxConfig.defaults(bootstrap).selectedEncounter());
    }

    @Test
    void encounterDiscoveryIncludesFloorOneEncounters() {
        List<EncounterChoice> encounters = CombatSandboxConfig.allEncounters(bootstrap);
        assertTrue(encounters.stream().anyMatch(e -> e.floor() == 1));
    }

    @Test
    void realmOneAllowsTwoActiveAbilities() {
        CombatSandboxConfig config = CombatSandboxConfig.defaults(bootstrap);
        assertTrue(config.addActive(actives.get(0)));
        assertTrue(config.addActive(actives.get(1)));
        assertFalse(config.addActive(actives.get(2)));
    }

    @Test
    void duplicateActiveAbilityIsRejected() {
        CombatSandboxConfig config = CombatSandboxConfig.defaults(bootstrap);
        assertTrue(config.addActive(actives.get(0)));
        assertFalse(config.addActive(actives.get(0)));
    }

    @Test
    void realmOneAllowsNoPassiveAbilities() {
        assertFalse(CombatSandboxConfig.defaults(bootstrap).addPassive(passives.get(0)));
    }

    @Test
    void loweringRealmClampsEquippedAbilitiesToNewCapacity() {
        // Realm 4 allows 8 actives and 3 passives; Realm 2 allows 4 actives and 1 passive.
        CombatSandboxConfig config = CombatSandboxConfig.defaults(bootstrap);
        config.setRealmLevel(4);
        for (int i = 0; i < 5; i++) {
            assertTrue(config.addActive(actives.get(i)));
        }
        assertTrue(config.addPassive(passives.get(0)));
        assertTrue(config.addPassive(passives.get(1)));

        config.setRealmLevel(2);

        assertEquals(4, config.activeAbilities().size());
        assertEquals(1, config.passiveAbilities().size());
    }

    @Test
    void createdSessionIsNotStartedAndUsesConfiguredStats() {
        CombatSession session = configuredSession();

        assertEquals(CombatPhase.NOT_STARTED, session.phase());
        assertEquals(123, session.player().maxHp());
        assertEquals(123, session.player().currentHp());
        assertEquals(42.5, session.player().speed());
        assertEquals(50, session.player().spiritRoots().get(Element.FIRE));
    }

    @Test
    void createdSessionEquipsConfiguredAbilities() {
        CombatSession session = configuredSession();

        assertEquals(List.of(actives.get(0)), session.player().activeAbilities());
        assertEquals(List.of(passives.get(0)), session.player().passiveAbilities());
    }

    @Test
    void createdSessionUsesRealmBaseQiDraw() {
        assertEquals(bootstrap.combatConfig().baseQiDrawnForRealm(3), configuredSession().player().baseQiDrawCount());
    }

    @Test
    void createdSessionCanBeStarted() {
        CombatSession session = configuredSession();

        session.startCombat();

        assertTrue(
            session.phase() == CombatPhase.AWAITING_PLAYER_ACTION
                || session.phase() == CombatPhase.ENEMY_TURN
                || session.phase() == CombatPhase.ENDED
        );
    }

    @Test
    void rejectsNonPositiveHealth() {
        assertThrows(IllegalArgumentException.class, () -> CombatSandboxConfig.defaults(bootstrap).setHealth(0));
    }

    @Test
    void rejectsNegativeSpeed() {
        assertThrows(IllegalArgumentException.class, () -> CombatSandboxConfig.defaults(bootstrap).setSpeed(-1.0));
    }

    @Test
    void rejectsRealmAboveMaximum() {
        assertThrows(IllegalArgumentException.class, () -> CombatSandboxConfig.defaults(bootstrap).setRealmLevel(6));
    }

    @Test
    void creatingSessionWithoutEncounterFails() {
        CombatSandboxConfig config = CombatSandboxConfig.defaults(bootstrap);
        config.setSelectedEncounter(null);
        assertThrows(IllegalStateException.class, () -> config.createCombatSession(bootstrap, 1L));
    }

    /** Realm 3, 123 HP, 42.5 Speed, 50 Fire root, first active + first passive equipped. */
    private static CombatSession configuredSession() {
        CombatSandboxConfig config = CombatSandboxConfig.defaults(bootstrap);
        config.setRealmLevel(3);
        config.setHealth(123);
        config.setSpeed(42.5);
        config.setSpiritRoot(Element.FIRE, 50);
        config.addActive(actives.get(0));
        config.addPassive(passives.get(0));
        return config.createCombatSession(bootstrap, 99L);
    }
}

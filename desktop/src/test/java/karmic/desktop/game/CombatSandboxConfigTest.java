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

    @BeforeAll
    static void loadBootstrap() throws Exception {
        Path root = Files.isDirectory(Path.of("data"))
            ? Path.of("").toAbsolutePath().normalize()
            : Path.of("..").toAbsolutePath().normalize();
        bootstrap = EngineDataBootstrap.start(root, KarmicDesktopApp.bootstrapDefinitions(), Locale.ENGLISH);
    }

    @Test
    void defaultsAndEncounterDiscoveryLoadLiveContent() {
        CombatSandboxConfig config = CombatSandboxConfig.defaults(bootstrap);
        assertEquals(1, config.realmLevel());
        assertEquals(bootstrap.variables().requireInt("player_starting_max_hp"), config.health());
        double expectedSpeed = bootstrap.variables().findDouble("player_starting_speed")
            .orElseGet(() -> bootstrap.variables().findInt("player_starting_speed").orElse(20));
        assertEquals(expectedSpeed, config.speed());
        assertNotNull(config.selectedEncounter());

        List<EncounterChoice> encounters = CombatSandboxConfig.allEncounters(bootstrap);
        assertFalse(encounters.isEmpty());
        assertTrue(encounters.stream().anyMatch(e -> e.floor() == 1));
    }

    @Test
    void enforcesAbilitySlotCapacitiesAndClampsWhenLoweringRealm() {
        CombatSandboxConfig config = CombatSandboxConfig.defaults(bootstrap);
        List<Ability> actives = bootstrap.abilities().validEntries().stream()
            .filter(a -> a.type() == AbilityType.ACTIVE)
            .toList();
        List<Ability> passives = bootstrap.abilities().validEntries().stream()
            .filter(a -> a.type() == AbilityType.PASSIVE)
            .toList();
        assertTrue(actives.size() >= 6);
        assertTrue(passives.size() >= 2);

        // Realm 1 allows 2 actives and 0 passives.
        assertTrue(config.addActive(actives.get(0)));
        assertTrue(config.addActive(actives.get(1)));
        assertFalse(config.addActive(actives.get(2)));
        assertFalse(config.addActive(actives.get(0))); // duplicate rejected
        assertFalse(config.addPassive(passives.get(0)));

        // Raise to Realm 4 (8 actives, 3 passives), equip more, then lower to Realm 2 (4 actives, 1 passive).
        config.setRealmLevel(4);
        assertTrue(config.addActive(actives.get(2)));
        assertTrue(config.addActive(actives.get(3)));
        assertTrue(config.addActive(actives.get(4)));
        assertTrue(config.addPassive(passives.get(0)));
        assertTrue(config.addPassive(passives.get(1)));
        assertEquals(5, config.activeAbilities().size());
        assertEquals(2, config.passiveAbilities().size());

        config.setRealmLevel(2);
        assertEquals(4, config.activeAbilities().size());
        assertEquals(1, config.passiveAbilities().size());
    }

    @Test
    void createsAndStartsStandaloneCombatSessionWithConfiguredStatsAndAbilities() {
        CombatSandboxConfig config = CombatSandboxConfig.defaults(bootstrap);
        config.setRealmLevel(3);
        config.setHealth(123);
        config.setSpeed(42.5);
        config.setSpiritRoot(Element.FIRE, 50);

        Ability active = bootstrap.abilities().validEntries().stream()
            .filter(a -> a.type() == AbilityType.ACTIVE)
            .findFirst()
            .orElseThrow();
        Ability passive = bootstrap.abilities().validEntries().stream()
            .filter(a -> a.type() == AbilityType.PASSIVE)
            .findFirst()
            .orElseThrow();
        config.addActive(active);
        config.addPassive(passive);

        CombatSession session = config.createCombatSession(bootstrap, 99L);
        assertEquals(CombatPhase.NOT_STARTED, session.phase());
        assertEquals(123, session.player().maxHp());
        assertEquals(123, session.player().currentHp());
        assertEquals(42.5, session.player().speed());
        assertEquals(List.of(active), session.player().activeAbilities());
        assertEquals(List.of(passive), session.player().passiveAbilities());
        assertEquals(bootstrap.combatConfig().baseQiDrawnForRealm(3), session.player().baseQiDrawCount());
        assertEquals(50, session.player().spiritRoots().get(Element.FIRE));

        session.startCombat();
        assertTrue(
            session.phase() == CombatPhase.AWAITING_PLAYER_ACTION
                || session.phase() == CombatPhase.ENEMY_TURN
                || session.phase() == CombatPhase.ENDED
        );
    }

    @Test
    void rejectsInvalidStatsAndMissingEncounter() {
        CombatSandboxConfig config = CombatSandboxConfig.defaults(bootstrap);
        assertThrows(IllegalArgumentException.class, () -> config.setHealth(0));
        assertThrows(IllegalArgumentException.class, () -> config.setSpeed(-1.0));
        assertThrows(IllegalArgumentException.class, () -> config.setRealmLevel(6));

        config.setSelectedEncounter(null);
        assertThrows(IllegalStateException.class, () -> config.createCombatSession(bootstrap, 1L));
    }
}

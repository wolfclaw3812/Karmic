package karmic.combat;

import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.combat.CombatSnapshot.CombatPhase;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.data.VariablesConfig;
import karmic.data.VariablesLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.Element;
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

import static karmic.combat.CombatTestSupport.defaultRegistries;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Combat checks against live project files (data/, tools/, temp_abilities.json). */
class ProjectContentCombatTest {

    private static final String BASIC_ATTACK = "basic_1_attack";

    private static Ability loadBasicAttack(EffectRegistries registries, Path tempDir) throws IOException {
        ContentLoadResult<Ability> loaded = new ContentLoader(new WarningLog(tempDir.resolve("warnings.log")))
            .loadAbilities(Path.of("data", "abilities.json"), registries.ability());
        return loaded.validEntries().stream()
            .filter(ability -> ability.id().equals(BASIC_ATTACK))
            .findFirst()
            .orElseThrow(() -> new AssertionError(BASIC_ATTACK + " should load validly from data/abilities.json"));
    }

    @Test
    void editorLingeringCatalogMatchesRegisteredEffects() throws IOException {
        assertEquals(LingeringEffectCatalog.javascript(),
            Files.readString(Path.of("tools", "lingering-effects.js")).replace("\r\n", "\n"),
            "Run gradle :engine:generateLingeringEffectCatalog to refresh the lingering effect catalog");
    }

    @Test
    void tempAbilitiesJsonLoadsEveryEntryValidly(@TempDir Path tempDir) throws IOException {
        Path file = Path.of("temp_abilities.json");
        int declaredEntries = new ObjectMapper().readTree(file.toFile()).get("abilities").size();

        ContentLoadResult<Ability> loaded = new ContentLoader(new WarningLog(tempDir.resolve("warnings.log")))
            .loadAbilities(file, defaultRegistries().ability());

        assertEquals(List.of(), loaded.invalidEntries(), () -> "Invalid abilities: " + loaded.invalidEntries());
        assertEquals(declaredEntries, loaded.validEntries().size());
    }

    @Nested
    class BasicAttack {
        @TempDir
        Path tempDir;

        /** Player with 1 FIRE drawn per turn uses basic_1_attack once on a 20 HP dummy. */
        private CombatSession sessionAfterBasicAttack() throws IOException {
            EffectRegistries registries = defaultRegistries();
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Hero", 50, 50, 100.0, Map.of(Element.FIRE, 10), 1, List.of(loadBasicAttack(registries, tempDir)), List.of()
            );
            CombatSession session = startedSession(registries, 1L, player, encounter(1), Map.of(1, dummy(1, 20)));
            session.activatePlayerAbility(BASIC_ATTACK, 1);
            return session;
        }

        @Test
        void dealsThreeAttackDamage() throws IOException {
            assertEquals(17, sessionAfterBasicAttack().participant(1).currentHp(),
                "basic_1_attack must deal 3 Attack damage (20 -> 17)");
        }

        @Test
        void spendsOneQi() throws IOException {
            assertEquals(0, sessionAfterBasicAttack().player().qiPool().total(), "basic_1_attack must spend 1 ANY Qi");
        }
    }

    /** Realm 1 duel using data/variables.json: 100 HP player vs 5 HP enemy, both equipped only with basic_1_attack. */
    @Nested
    class RealmOneDuel {
        @TempDir
        Path tempDir;

        private CombatSession newDuel() throws IOException {
            WarningLog log = new WarningLog(tempDir.resolve("warnings.log"));
            VariablesConfig variables = new VariablesLoader(log).load(Path.of("data", "variables.json"));
            CombatConfig combatConfig = CombatConfig.fromVariables(variables);
            int realmOneQiDraw = combatConfig.baseQiDrawnForRealm(1);
            double startingSpeed = variables.requireInt("player_starting_speed");
            EffectRegistries registries = defaultRegistries();
            Ability basicAttack = loadBasicAttack(registries, tempDir);
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Player", 100, 100, startingSpeed, Map.of(), realmOneQiDraw, List.of(basicAttack), List.of()
            );
            EnemyTemplate enemy = new EnemyTemplate(
                1, "Opponent", 5, startingSpeed, Map.of(), realmOneQiDraw, List.of(basicAttack), List.of()
            );
            return new CombatSession(combatConfig, registries, new GameRandom(1L), player, encounter(1), Map.of(1, enemy));
        }

        private void fightUntilOutcome(CombatSession session) {
            session.startCombat();
            int guard = 0;
            while (session.outcome() == CombatOutcome.ONGOING && guard++ < 100) {
                if (session.phase() == CombatPhase.ENEMY_TURN) {
                    session.executeCurrentEnemyTurn();
                    continue;
                }
                while (session.outcome() == CombatOutcome.ONGOING
                    && session.phase() == CombatPhase.AWAITING_PLAYER_ACTION
                    && session.player().qiPool().total() > 0) {
                    session.activatePlayerAbility(BASIC_ATTACK, 1);
                }
                if (session.outcome() == CombatOutcome.ONGOING && session.phase() == CombatPhase.AWAITING_PLAYER_ACTION) {
                    session.endPlayerTurn();
                }
            }
        }

        @Test
        void bothSidesAreEquippedWithOnlyTheBasicAttack() throws IOException {
            CombatSession session = newDuel();

            assertEquals(2, session.participants().size());
            for (CombatParticipant participant : List.of(session.player(), session.participant(1))) {
                assertEquals(List.of(BASIC_ATTACK), participant.activeAbilities().stream().map(Ability::id).toList());
                assertTrue(participant.passiveAbilities().isEmpty());
            }
        }

        @Test
        void playerWinsUsingOnlyTheBasicAttack() throws IOException {
            CombatSession session = newDuel();

            fightUntilOutcome(session);

            assertEquals(CombatOutcome.VICTORY, session.outcome());
            assertEquals(CombatOutcome.VICTORY, session.snapshot().outcome());
            assertTrue(session.toCombatResolution().victory());
            assertTrue(session.player().isAlive());
            assertFalse(session.participant(1).isAlive());
            assertEquals(0, session.participant(1).currentHp());
        }
    }
}

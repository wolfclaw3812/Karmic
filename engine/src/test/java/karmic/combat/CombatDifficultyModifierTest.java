package karmic.combat;

import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.engine.EffectRegistries;
import karmic.engine.GameRandom;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static karmic.combat.CombatTestSupport.DEFAULT_CONFIG;
import static karmic.combat.CombatTestSupport.encounter;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CombatDifficultyModifierTest {

    private static final List<CombatStartDifficultyEffect.Invocation> TEN_PERCENT_HP_AND_SPEED = List.of(
        new CombatStartDifficultyEffect.Invocation(BuiltInCombatDifficultyEffects.ENEMY_MAX_HP_PERCENT, Map.of("percent", 0.10)),
        new CombatStartDifficultyEffect.Invocation(BuiltInCombatDifficultyEffects.ENEMY_SPEED_PERCENT, Map.of("percent", 0.10))
    );

    private final EnemyTemplate brute = new EnemyTemplate(1, "Brute", 35, 10.0, Map.of(), 0, List.of(), List.of());
    private final EnemyTemplate swift = new EnemyTemplate(2, "Swift", 20, 25.0, Map.of(), 0, List.of(), List.of());

    private static EffectRegistries registriesWithDifficultyEffects() {
        EffectRegistries.Definitions defaults = BuiltInCombatEffects.defaultDefinitions();
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            defaults.immediate(), defaults.lingering(), defaults.status(), defaults.runStart(),
            BuiltInCombatDifficultyEffects.all()
        ));
        return registries;
    }

    /** Hero (50 HP, Speed 20) vs Brute (35 HP, Speed 10) and Swift (20 HP, Speed 25) with +10% HP and Speed modifiers. */
    private CombatSession unstartedSession() {
        PlayerCombatSetup player = new PlayerCombatSetup("Hero", 50, 50, 20.0, Map.of(), 0, List.of(), List.of());
        return new CombatSession(
            DEFAULT_CONFIG, registriesWithDifficultyEffects(), new GameRandom(42L), player,
            encounter(1, 2), Map.of(1, brute, 2, swift), Map.of(), null, TEN_PERCENT_HP_AND_SPEED
        );
    }

    private CombatSession startedSession() {
        CombatSession session = unstartedSession();
        session.startCombat();
        return session;
    }

    @Test
    void modifiersAreNotAppliedBeforeCombatStarts() {
        CombatSession session = unstartedSession();

        assertEquals(35, session.participant(1).maxHp());
        assertEquals(10.0, session.participant(1).speed(), 1e-9);
    }

    @Test
    void playerIsUnaffected() {
        CombatSession session = startedSession();

        assertEquals(50, session.player().maxHp());
        assertEquals(50, session.player().currentHp());
        assertEquals(20.0, session.player().speed(), 1e-9);
    }

    @Test
    void everyInitialEnemyMaxAndCurrentHpIsScaledAndFloored() {
        CombatSession session = startedSession();

        // floor(35 * 1.1) = 38; floor(20 * 1.1) = 22.
        assertEquals(38, session.participant(1).maxHp());
        assertEquals(38, session.participant(1).currentHp());
        assertEquals(22, session.participant(2).maxHp());
        assertEquals(22, session.participant(2).currentHp());
    }

    @Test
    void everyInitialEnemySpeedIsScaled() {
        CombatSession session = startedSession();

        assertEquals(11.0, session.participant(1).speed(), 1e-9);
        assertEquals(27.5, session.participant(2).speed(), 1e-9);
    }

    @Test
    void actionValueThresholdUsesBoostedSpeedBeforeTheFirstTurn() {
        assertEquals(27.5, startedSession().snapshot().currentThreshold(), 1e-9);
    }

    @Test
    void midCombatSummonedEnemyDoesNotReceiveBattleStartModifiers() {
        CombatSession session = startedSession();

        CombatParticipant reinforcement = session.summonParticipant(CombatSide.ENEMY_SIDE, 3, brute);

        assertEquals(35, reinforcement.maxHp());
        assertEquals(35, reinforcement.currentHp());
        assertEquals(10.0, reinforcement.speed(), 1e-9);
    }
}

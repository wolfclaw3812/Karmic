package karmic.combat;

import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.data.ContentLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.EffectTargeting;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.combat.CombatTestSupport.active;
import static karmic.combat.CombatTestSupport.defaultRegistries;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.eventsOf;
import static karmic.combat.CombatTestSupport.hero;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EffectTargetingOverrideTest {

    @Test
    void groupOverrideUsesTargetsStillLivingWhenTheEffectResolves() {
        Ability spread = active("spread", TargetingRule.TARGET_ENEMY,
            EffectInvocation.of("attack", Map.of("amount", 20)),
            new EffectInvocation("next_attack_damage", Map.of("stacks", 1), EffectTargeting.ALL_ENEMIES));
        CombatSession session = startedSession(defaultRegistries(), 7, hero(50, spread), encounter(1, 1),
            Map.of(1, dummy(1, 20)));

        session.activatePlayerAbility("spread", 1);

        assertFalse(session.participant(1).isAlive());
        assertTrue(session.participant(1).lingeringEffects().isEmpty());
        assertEquals(1, session.participant(2).lingeringStacks("next_attack_damage"));
    }

    /** Abilities loaded from JSON: a passive, a starter and a combo whose effects each declare their own targeting. */
    @Nested
    class LoadedPlayerAbilities {
        @TempDir
        Path tempDir;
        private CombatSession session;
        private CombatParticipant ally;

        private void startWithSummonedAlly() throws IOException {
            Path file = tempDir.resolve("abilities.json");
            Files.writeString(file, """
                {"abilities":[
                  {"id":"passive","name":"Passive","type":"PASSIVE","cost":[],"targetingRules":["SELF"],
                   "effects":[{"id":"effect_damage","amount":1,"targeting":"ALL_ENEMIES"}]},
                  {"id":"starter","name":"Starter","type":"ACTIVE","cost":[],"targetingRules":["SELF"],
                   "effects":[{"id":"defend","amount":1}]},
                  {"id":"combo","name":"Combo","type":"ACTIVE","cost":[],"targetingRules":["TARGET_ENEMY"],
                   "effects":[{"id":"attack","amount":4},
                     {"id":"next_attack_damage","stacks":1,"targeting":"SELF"},
                     {"id":"effect_damage","amount":2,"targeting":"ALL_ENEMIES"},
                     {"id":"defend","amount":3,"targeting":"ALL_ALLIES"},
                     {"id":"defend","amount":2,"targeting":"SELF",
                      "bonusConditions":{"combinator":"OR","conditions":[{"type":"ID_EQUALS","value":"starter"}]}}]}
                ]}
                """);
            EffectRegistries registries = defaultRegistries();
            var result = new ContentLoader(new WarningLog(tempDir.resolve("warnings.log")))
                .loadAbilities(file, registries.ability());
            assertTrue(result.invalidEntries().isEmpty());
            List<Ability> abilities = result.validEntries();
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Hero", 50, 50, 100, Map.of(), 0, List.of(abilities.get(1), abilities.get(2)), List.of(abilities.get(0))
            );
            session = startedSession(registries, 4, player, encounter(1, 1), Map.of(1, dummy(1, 20)));
            ally = session.summonParticipant(CombatSide.PLAYER_SIDE, 1,
                new EnemyTemplate(2, "Ally", 20, 1, Map.of(), 0, List.of(), List.of()));
        }

        private void useStarterThenCombo() throws IOException {
            startWithSummonedAlly();
            session.activatePlayerAbility("starter", null);
            session.activatePlayerAbility("combo", 1);
        }

        @Test
        void passiveEffectOverrideHitsEveryEnemyAtCombatStart() throws IOException {
            startWithSummonedAlly();

            assertEquals(19, session.participant(1).currentHp());
            assertEquals(19, session.participant(2).currentHp());
        }

        @Test
        void attackHitsTheChosenTargetWhileAllEnemiesOverrideHitsEveryEnemy() throws IOException {
            useStarterThenCombo();

            assertEquals(13, session.participant(1).currentHp());
            assertEquals(17, session.participant(2).currentHp());
        }

        @Test
        void allAlliesAndBonusSelfOverridesGrantBlockToTheCasterSide() throws IOException {
            useStarterThenCombo();

            assertEquals(6, session.player().block());
            assertEquals(3, ally.block());
        }

        @Test
        void selfOverrideAppliesLingeringToTheCasterNotTheTarget() throws IOException {
            useStarterThenCombo();

            assertEquals(1, session.player().lingeringStacks("next_attack_damage"));
            assertTrue(session.participant(1).lingeringEffects().isEmpty());
        }

        @Test
        void activationEventKeepsAbilityLevelTargets() throws IOException {
            useStarterThenCombo();

            var activation = eventsOf(session, CombatPresentationEvent.AbilityActivated.class).stream()
                .filter(event -> event.abilityId().equals("combo")).findFirst().orElseThrow();
            assertEquals(List.of(1), activation.targetEntityIds(), "activation events keep ability-level targets");
        }
    }

    /** Enemy 1 (Speed 100) uses an ability whose effects override targeting relative to itself. */
    @Nested
    class EnemyActorOverrides {
        private CombatSession session;
        private CombatParticipant playerAlly;

        private void runEnemyTurn() {
            Ability ability = new Ability("enemy_effects", "Enemy Effects", AbilityType.ACTIVE,
                List.of(QiCostTerm.any(1)), Set.of(TargetingRule.SELF), List.of(
                    new EffectInvocation("effect_damage", Map.of("amount", 1), EffectTargeting.ALL_ENEMIES),
                    new EffectInvocation("defend", Map.of("amount", 2), EffectTargeting.ALL_ALLIES),
                    new EffectInvocation("next_attack_damage", Map.of("stacks", 1), EffectTargeting.SELF)
                ));
            EnemyTemplate actor = new EnemyTemplate(1, "Actor", 20, 100, Map.of(Element.FIRE, 1), 1,
                List.of(ability), List.of());
            EnemyTemplate other = new EnemyTemplate(2, "Other", 20, 1, Map.of(), 0, List.of(), List.of());
            session = startedSession(defaultRegistries(), 5, hero(50), encounter(1, 2), Map.of(1, actor, 2, other));
            playerAlly = session.summonParticipant(CombatSide.PLAYER_SIDE, 1, other);
            session.endPlayerTurn();
            session.executeCurrentEnemyTurn();
        }

        @Test
        void allEnemiesOverrideHitsThePlayerSide() {
            runEnemyTurn();

            assertEquals(49, session.player().currentHp());
            assertEquals(19, playerAlly.currentHp());
        }

        @Test
        void allAlliesOverrideTargetsTheEnemySide() {
            runEnemyTurn();

            assertEquals(2, session.participant(1).block());
            assertEquals(2, session.participant(2).block());
        }

        @Test
        void selfOverrideTargetsTheEnemyActor() {
            runEnemyTurn();

            assertEquals(1, session.participant(1).lingeringStacks("next_attack_damage"));
            assertTrue(session.player().lingeringEffects().isEmpty());
        }
    }
}

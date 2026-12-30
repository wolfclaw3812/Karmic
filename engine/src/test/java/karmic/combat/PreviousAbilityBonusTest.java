package karmic.combat;

import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.BonusConditionGroup;
import karmic.engine.EngineContracts.ConditionCombinator;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.PreviousAbilityCondition;
import karmic.engine.EngineContracts.PreviousAbilityConditionType;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.combat.CombatTestSupport.active;
import static karmic.combat.CombatTestSupport.defaultRegistries;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.passive;
import static karmic.combat.CombatTestSupport.registries;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreviousAbilityBonusTest {

    private static BonusConditionGroup previousIdEquals(String id) {
        return new BonusConditionGroup(ConditionCombinator.OR, List.of(
            new PreviousAbilityCondition(PreviousAbilityConditionType.ID_EQUALS, id)));
    }

    /** Records "sourceEntityId:label" for every executed record effect, so bonus execution can be observed. */
    @Nested
    class TrackingPerCombatant {
        private final List<String> effects = new ArrayList<>();
        private EffectRegistries registries;
        private PlayerCombatSetup player;
        private EnemyEncounterDefinition encounter;
        private EnemyTemplate enemy;

        private CombatSession newSession() {
            CombatEffects.CombatImmediateEffect record = new CombatEffects.CombatImmediateEffect() {
                @Override
                public String id() {
                    return "record";
                }

                @Override
                public void execute(CombatEffects.CombatEffectContext context) {
                    effects.add(context.sourceEntityId() + ":" + context.params().get("label"));
                }
            };
            registries = registries(List.of(record), List.of(), List.of());
            Ability starter = active("starter", TargetingRule.SELF, EffectInvocation.of("record", Map.of("label", "starter")));
            Ability combo = active("combo", TargetingRule.SELF,
                EffectInvocation.of("record", Map.of("label", "normal")),
                new EffectInvocation("record", Map.of("label", "bonus"), null, previousIdEquals("starter")));
            Ability enemyAbility = new Ability("enemy", "Enemy", AbilityType.ACTIVE, List.of(QiCostTerm.any(1)),
                Set.of(TargetingRule.SELF), List.of(
                    EffectInvocation.of("record", Map.of("label", "enemy")),
                    new EffectInvocation("record", Map.of("label", "enemy bonus"), null, previousIdEquals("enemy"))));
            player = new PlayerCombatSetup("Hero", 50, 50, 100, Map.of(), 0, List.of(starter, combo),
                List.of(passive("passive", EffectInvocation.of("record", Map.of("label", "passive")))));
            enemy = new EnemyTemplate(1, "Enemy", 50, 100, Map.of(Element.FIRE, 1), 1, List.of(enemyAbility), List.of());
            encounter = encounter(1);
            CombatSession session = startedSession(registries, 7, player, encounter, Map.of(1, enemy));
            effects.clear();
            return session;
        }

        private void passTurnToEnemyAndBack(CombatSession session) {
            session.endPlayerTurn();
            session.executeCurrentEnemyTurn();
        }

        @Test
        void bonusIsSkippedWithoutAQualifyingPreviousAbility() {
            CombatSession session = newSession();

            session.activatePlayerAbility("combo", null);

            assertEquals(List.of("0:normal"), effects);
        }

        @Test
        void bonusRunsAfterNormalEffectsWhenPreviousAbilityMatches() {
            CombatSession session = newSession();
            session.activatePlayerAbility("starter", null);

            session.activatePlayerAbility("combo", null);

            assertEquals(List.of("0:starter", "0:normal", "0:bonus"), effects);
        }

        @Test
        void selfTargetedAbilityRejectsAnExplicitTarget() {
            CombatSession session = newSession();

            assertThrows(IllegalArgumentException.class, () -> session.activatePlayerAbility("combo", 1));
        }

        @Test
        void rejectedActivationDoesNotReplaceThePreviousAbility() {
            CombatSession session = newSession();
            session.activatePlayerAbility("starter", null);
            assertThrows(IllegalArgumentException.class, () -> session.activatePlayerAbility("combo", 1));

            session.activatePlayerAbility("combo", null);

            assertEquals(List.of("0:normal", "0:bonus"), effects.subList(effects.size() - 2, effects.size()));
        }

        @Test
        void previousAbilityPersistsAcrossTurnsAndIsUnaffectedByEnemyActions() {
            CombatSession session = newSession();
            session.activatePlayerAbility("starter", null);
            passTurnToEnemyAndBack(session);

            session.activatePlayerAbility("combo", null);

            assertEquals(List.of("0:starter", "1:enemy", "0:normal", "0:bonus"), effects);
        }

        @Test
        void usingTheBonusAbilityReplacesThePreviousAbility() {
            CombatSession session = newSession();
            session.activatePlayerAbility("starter", null);
            session.activatePlayerAbility("combo", null);

            session.activatePlayerAbility("combo", null);

            assertEquals(List.of("0:normal"), effects.subList(effects.size() - 1, effects.size()));
        }

        @Test
        void enemyTracksItsOwnPreviousAbilityAcrossTurns() {
            CombatSession session = newSession();
            passTurnToEnemyAndBack(session);
            assertEquals(List.of("1:enemy"), effects);

            passTurnToEnemyAndBack(session);

            assertEquals(List.of("1:enemy", "1:enemy bonus"), effects.subList(effects.size() - 2, effects.size()));
        }

        @Test
        void previousAbilityDoesNotCarryIntoTheNextCombat() {
            CombatSession first = newSession();
            first.activatePlayerAbility("starter", null);
            CombatSession next = startedSession(registries, 7, player, encounter, Map.of(1, enemy));
            effects.clear();

            next.activatePlayerAbility("combo", null);

            assertEquals(List.of("0:normal"), effects);
        }
    }

    @Nested
    class LoadedFromJson {
        @TempDir
        Path tempDir;

        private CombatSession sessionFromJson(String json, int enemyHp) throws IOException {
            Path file = tempDir.resolve("abilities.json");
            Files.writeString(file, json);
            EffectRegistries registries = defaultRegistries();
            ContentLoadResult<Ability> loaded = new ContentLoader(new WarningLog(tempDir.resolve("warnings.log")))
                .loadAbilities(file, registries.ability());
            assertTrue(loaded.invalidEntries().isEmpty(), () -> "Invalid abilities: " + loaded.invalidEntries());
            PlayerCombatSetup player = new PlayerCombatSetup(
                "Hero", 50, 50, 100, Map.of(), 0, loaded.validEntries(), List.of()
            );
            return startedSession(registries, 1, player, encounter(1), Map.of(1, dummy(1, enemyHp)));
        }

        private CombatSession anyOfConditionsSession() throws IOException {
            return sessionFromJson("""
                {"abilities":[
                  {"id":"fire_sword","name":"Fire Sword","type":"ACTIVE","cost":[],
                   "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":1}]},
                  {"id":"sword_stab","name":"Stab","type":"ACTIVE","cost":[],
                   "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":1}]},
                  {"id":"stone","name":"Stone","type":"ACTIVE","cost":[],
                   "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":1}]},
                  {"id":"axe","name":"Axe","type":"ACTIVE","cost":[],
                   "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":1}]},
                  {"id":"SWORD_upper","name":"Upper","type":"ACTIVE","cost":[],
                   "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":1}]},
                  {"id":"combo","name":"Combo","type":"ACTIVE","cost":[],
                   "targetingRules":["TARGET_ENEMY"],"effects":[
                     {"id":"attack","amount":2},
                     {"id":"attack","amount":4,"bonusConditions":{"combinator":"OR","conditions":[
                       {"type":"ID_EQUALS","value":"stone"},
                       {"type":"ID_EQUALS","value":"fire_sword"},
                       {"type":"ID_CONTAINS","value":"sword"},
                       {"type":"ID_EQUALS","value":"axe"}
                     ]}}
                   ]}
                ]}
                """, 100);
        }

        @Test
        void comboWithoutPreviousAbilityDealsOnlyItsBaseDamage() throws IOException {
            CombatSession session = anyOfConditionsSession();

            session.activatePlayerAbility("combo", 1);

            assertEquals(98, session.participant(1).currentHp());
        }

        /** The bonus applies once even when several conditions match (fire_sword); ID_CONTAINS is case-sensitive. */
        @ParameterizedTest(name = "after {0} combo deals {1}")
        @CsvSource({"fire_sword, 6", "sword_stab, 6", "stone, 6", "axe, 6", "SWORD_upper, 2"})
        void orBonusAppliesAtMostOnceWhenAnyConditionMatches(String previousAbility, int expectedComboDamage) throws IOException {
            CombatSession session = anyOfConditionsSession();
            session.activatePlayerAbility(previousAbility, 1);
            int hpBeforeCombo = session.participant(1).currentHp();

            session.activatePlayerAbility("combo", 1);

            assertEquals(expectedComboDamage, hpBeforeCombo - session.participant(1).currentHp());
        }

        @Test
        void loadedBonusExecutesAfterNormalEffects() throws IOException {
            CombatSession session = sessionFromJson("""
                {"abilities":[
                  {"id":"starter","name":"Starter","type":"ACTIVE","cost":[],
                   "targetingRules":["TARGET_ENEMY"],"effects":[{"id":"attack","amount":2}]},
                  {"id":"combo","name":"Combo","type":"ACTIVE","cost":[],
                   "targetingRules":["TARGET_ENEMY"],"effects":[
                     {"id":"attack","amount":3},
                     {"id":"attack","amount":4,"bonusConditions":{"combinator":"OR","conditions":[
                       {"type":"ID_EQUALS","value":"starter"}
                     ]}}
                   ]}
                ]}
                """, 30);
            assertEquals(2, session.player().activeAbilities().size());

            session.activatePlayerAbility("starter", 1);
            session.activatePlayerAbility("combo", 1);

            assertEquals(21, session.participant(1).currentHp());
        }
    }
}

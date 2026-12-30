package karmic.combat;

import karmic.combat.CombatEffects.CombatImmediateEffect;
import karmic.combat.CombatEffects.CombatStatusEffect;
import karmic.combat.CombatPresentationEvent.AbilityActivated;
import karmic.combat.EnemyAiModels.AiCondition;
import karmic.combat.EnemyAiModels.AiRule;
import karmic.combat.EnemyAiModels.AiState;
import karmic.combat.EnemyAiModels.AiTransition;
import karmic.combat.EnemyAiModels.EnemyAiProfile;
import karmic.combat.EnemyAiModels.SelectionMode;
import karmic.combat.EnemyAiModels.StatusCondition;
import karmic.combat.EnemyAiModels.TargetPolicy;
import karmic.combat.EnemyAiModels.TransitionTrigger;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.StatusPolarity;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class EnemyTemplateAndAiTest {

    private static final CombatConfig DEFAULT_CONFIG = new CombatConfig(10, 10, 1024, 65535);

    private static final Path PROJECT_ABILITIES = Path.of("data", "abilities.json");
    private static final Path PROJECT_ENEMIES = Path.of("data", "enemies.json");
    private static final ObjectMapper RAW_JSON = new ObjectMapper(
        JsonFactory.builder().enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS).build()
    );

    @TempDir
    Path tempDir;

    // --- Project data: data/abilities.json ---

    @Test
    void projectAbilitiesJsonHasNoInvalidEntries() throws IOException {
        ContentLoadResult<Ability> abilities = loadProjectAbilities();
        assertTrue(abilities.invalidEntries().isEmpty(), "Expected no invalid entries in data/abilities.json: " + abilities.invalidEntries());
        assertFalse(abilities.validEntries().isEmpty());
    }

    @Test
    void projectAbilitiesJsonDefinesBasicAttackAbilities() throws IOException {
        List<String> ids = loadProjectAbilities().validEntries().stream().map(Ability::id).toList();
        assertTrue(ids.contains("basic_1_attack"));
        assertTrue(ids.contains("basic_2_double_attack"));
    }

    @Test
    void projectAbilityIconsMatchRawJsonAndDefaultToNull() throws IOException {
        Map<String, JsonNode> rawById = rawEntriesById(PROJECT_ABILITIES, "abilities", "id");
        for (Ability ability : loadProjectAbilities().validEntries()) {
            assertEquals(optionalText(rawById.get(ability.id()), "icon"), ability.icon(), ability.id());
        }
    }

    // --- Project data: data/enemies.json ---

    @Test
    void projectEnemiesJsonHasNoInvalidEntries() throws IOException {
        ContentLoadResult<EnemyTemplate> result = loadProjectEnemies();
        assertTrue(result.invalidEntries().isEmpty(), "Expected no invalid entries in data/enemies.json: " + result.invalidEntries());
    }

    @Test
    void projectEnemiesJsonLoadsEveryDefinedEnemyInOrder() throws IOException {
        List<Integer> rawIds = rawEnemies().stream().map(e -> e.path("id").asInt()).toList();
        List<Integer> loadedIds = loadProjectEnemies().validEntries().stream().map(EnemyTemplate::enemyId).toList();
        assertFalse(rawIds.isEmpty());
        assertEquals(rawIds, loadedIds);
    }

    @Test
    void projectEnemyAiIsPresentExactlyWhenNonEmptyInJson() throws IOException {
        Map<Integer, JsonNode> rawById = rawEnemiesById();
        for (EnemyTemplate enemy : loadProjectEnemies().validEntries()) {
            JsonNode rawAi = rawById.get(enemy.enemyId()).path("ai");
            boolean definesAi = rawAi.isObject() && rawAi.size() > 0;
            assertEquals(definesAi, !enemy.ai().isEmpty(), "AI presence for enemy " + enemy.enemyId());
        }
    }

    @Test
    void projectEnemyAbilitiesResolveToTheIdsListedInJson() throws IOException {
        Map<Integer, JsonNode> rawById = rawEnemiesById();
        for (EnemyTemplate enemy : loadProjectEnemies().validEntries()) {
            JsonNode raw = rawById.get(enemy.enemyId());
            assertEquals(textList(raw.path("activeAbilities")),
                enemy.activeAbilities().stream().map(Ability::id).toList(),
                "active abilities for enemy " + enemy.enemyId());
            assertEquals(textList(raw.path("passiveAbilities")),
                enemy.passiveAbilities().stream().map(Ability::id).toList(),
                "passive abilities for enemy " + enemy.enemyId());
        }
    }

    @Test
    void projectEnemySpriteAndPortraitMatchRawJsonAndDefaultToNull() throws IOException {
        Map<Integer, JsonNode> rawById = rawEnemiesById();
        for (EnemyTemplate enemy : loadProjectEnemies().validEntries()) {
            JsonNode raw = rawById.get(enemy.enemyId());
            assertEquals(optionalText(raw, "sprite"), enemy.sprite(), "sprite for enemy " + enemy.enemyId());
            assertEquals(optionalText(raw, "portrait"), enemy.portrait(), "portrait for enemy " + enemy.enemyId());
        }
    }

    // --- Optional presentation fields ---

    @Test
    void abilityIconIsParsedWhenPresent() throws IOException {
        ContentLoadResult<Ability> result = loadIconFixtureAbilities();
        assertEquals("slash", result.validEntries().get(0).id());
        assertEquals("icon_slash", result.validEntries().get(0).icon());
    }

    @Test
    void abilityIconDefaultsToNullWhenOmitted() throws IOException {
        ContentLoadResult<Ability> result = loadIconFixtureAbilities();
        assertEquals("no_icon", result.validEntries().get(1).id());
        assertNull(result.validEntries().get(1).icon());
    }

    @Test
    void abilityWithBlankIconIsRejected() throws IOException {
        ContentLoadResult<Ability> result = loadIconFixtureAbilities();
        assertEquals(2, result.validEntries().size());
        assertEquals(1, result.invalidEntries().size());
        assertTrue(result.validEntries().stream().noneMatch(a -> a.id().equals("bad_icon")));
    }

    private ContentLoadResult<Ability> loadIconFixtureAbilities() throws IOException {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        EffectRegistries registries = buildRegistries();

        Path abilitiesFile = tempDir.resolve("abilities.json");
        Files.writeString(abilitiesFile, """
            {
              "abilities": [
                {
                  "id": "slash",
                  "name": "Slash",
                  "type": "ACTIVE",
                  "cost": [],
                  "targetingRules": ["TARGET_ENEMY"],
                  "effects": ["ping"],
                  "icon": "icon_slash"
                },
                {
                  "id": "no_icon",
                  "name": "No Icon",
                  "type": "ACTIVE",
                  "cost": [],
                  "targetingRules": ["TARGET_ENEMY"],
                  "effects": ["ping"]
                },
                {
                  "id": "bad_icon",
                  "name": "Bad Icon",
                  "type": "ACTIVE",
                  "cost": [],
                  "targetingRules": ["TARGET_ENEMY"],
                  "effects": ["ping"],
                  "icon": "   "
                }
              ]
            }
            """);

        return new ContentLoader(warningLog).loadAbilities(abilitiesFile, registries.ability());
    }

    @Test
    void enemySpriteAndPortraitAreParsedWhenPresent() throws IOException {
        EnemyTemplate withBoth = loadPresentationFixtureEnemies().validEntries().get(0);
        assertEquals("enemy_swordsman", withBoth.sprite());
        assertEquals("portrait_swordsman", withBoth.portrait());
        assertEquals("portrait_swordsman", withBoth.resolvedPortrait());
    }

    @Test
    void enemyResolvedPortraitFallsBackToSpriteWhenPortraitOmitted() throws IOException {
        EnemyTemplate spriteOnly = loadPresentationFixtureEnemies().validEntries().get(1);
        assertEquals("enemy_bandit", spriteOnly.sprite());
        assertNull(spriteOnly.portrait());
        assertEquals("enemy_bandit", spriteOnly.resolvedPortrait());
    }

    @Test
    void enemyWithBlankSpriteIsRejected() throws IOException {
        ContentLoadResult<EnemyTemplate> result = loadPresentationFixtureEnemies();
        assertEquals(2, result.validEntries().size());
        assertEquals(1, result.invalidEntries().size());
        assertTrue(result.validEntries().stream().noneMatch(e -> e.enemyId() == 3));
    }

    private ContentLoadResult<EnemyTemplate> loadPresentationFixtureEnemies() throws IOException {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        Ability slash = activeAbility("slash", List.of(), Set.of(TargetingRule.TARGET_ENEMY), "ping");

        Path enemiesFile = tempDir.resolve("enemies.json");
        Files.writeString(enemiesFile, """
            {
              "enemies": [
                {
                  "id": 1,
                  "name": "With Both",
                  "maxHp": 20,
                  "speed": 10,
                  "spiritRoots": {},
                  "baseQiDrawCount": 1,
                  "activeAbilities": ["slash"],
                  "passiveAbilities": [],
                  "sprite": "enemy_swordsman",
                  "portrait": "portrait_swordsman"
                },
                {
                  "id": 2,
                  "name": "Sprite Only",
                  "maxHp": 20,
                  "speed": 10,
                  "spiritRoots": {},
                  "baseQiDrawCount": 1,
                  "activeAbilities": ["slash"],
                  "passiveAbilities": [],
                  "sprite": "enemy_bandit"
                },
                {
                  "id": 3,
                  "name": "Blank Sprite",
                  "maxHp": 20,
                  "speed": 10,
                  "spiritRoots": {},
                  "baseQiDrawCount": 1,
                  "activeAbilities": ["slash"],
                  "passiveAbilities": [],
                  "sprite": ""
                }
              ]
            }
            """);

        return new EnemyTemplateLoader(warningLog).loadEnemies(enemiesFile, List.of(slash));
    }

    // --- AI loading ---

    @Test
    void loaderRejectsAiRuleReferencingAbilityTheEnemyDoesNotOwn() throws IOException {
        ContentLoadResult<EnemyTemplate> result = loadAiFixtureEnemies();
        assertEquals(1, result.validEntries().size());
        assertEquals(1, result.invalidEntries().size());
        assertEquals(1, result.validEntries().get(0).enemyId());
    }

    @Test
    void loaderParsesStateMachineInitialStateAndStates() throws IOException {
        EnemyTemplate boss = loadAiFixtureEnemies().validEntries().get(0);
        assertEquals("opening", boss.ai().initialState());
        assertEquals(Set.of("opening", "enraged"), boss.ai().states().keySet());
    }

    @Test
    void loaderParsesComboRuleAbilitiesReserveQiAndTargetPolicy() throws IOException {
        EnemyTemplate boss = loadAiFixtureEnemies().validEntries().get(0);
        AiRule comboRule = boss.ai().states().get("opening").rules().get(0);
        assertTrue(comboRule.isCombo());
        assertEquals(List.of("setup", "finisher"), comboRule.abilities());
        assertTrue(comboRule.reserveQi());
        assertEquals(TargetPolicy.PLAYER, comboRule.targetPolicy());
    }

    private ContentLoadResult<EnemyTemplate> loadAiFixtureEnemies() throws IOException {
        WarningLog warningLog = new WarningLog(tempDir.resolve("warnings.log"));
        Ability setup = activeAbility("setup", List.of(QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), "noop");
        Ability finisher = activeAbility("finisher", List.of(QiCostTerm.element(Element.FIRE, 1)), Set.of(TargetingRule.TARGET_ENEMY), "noop");

        Path file = tempDir.resolve("enemies.json");
        Files.writeString(file, """
            {
              "enemies": [
                {
                  "id": 1,
                  "name": "Combo Boss",
                  "maxHp": 40,
                  "speed": 20,
                  "spiritRoots": { "FIRE": 3 },
                  "baseQiDrawCount": 3,
                  "activeAbilities": ["setup", "finisher"],
                  "passiveAbilities": [],
                  "ai": {
                    "initialState": "opening",
                    "states": {
                      "opening": {
                        "mode": "priority",
                        "rules": [
                          {
                            "combo": ["setup", "finisher"],
                            "when": { "maxUsesPerTurn": 1, "targetMissingStatus": "marked" },
                            "target": "PLAYER",
                            "reserveQi": true
                          }
                        ],
                        "transitions": [
                          { "trigger": "TURN_END", "to": "enraged", "when": { "selfHpPercentBelow": 50 } }
                        ]
                      },
                      "enraged": {
                        "mode": "weighted",
                        "rules": [
                          { "ability": "finisher", "weight": 3, "target": "LOWEST_HP" }
                        ]
                      }
                    }
                  }
                },
                {
                  "id": 2,
                  "name": "Broken Enemy",
                  "maxHp": 10,
                  "speed": 10,
                  "spiritRoots": {},
                  "baseQiDrawCount": 1,
                  "activeAbilities": ["setup"],
                  "passiveAbilities": [],
                  "ai": {
                    "mode": "priority",
                    "rules": [
                      { "ability": "not_owned" }
                    ]
                  }
                }
              ]
            }
            """);

        EnemyTemplateLoader loader = new EnemyTemplateLoader(warningLog);
        return loader.loadEnemies(file, List.of(setup, finisher));
    }

    // --- AI execution ---

    @Test
    void reserveQiRuleBanksQiInsteadOfFallingThroughWhenComboIsUnaffordable() {
        CombatSession session = startEnemyTurnSession(buildRegistries(), comboGuardTemplate());
        // Only 1 METAL: not enough for the 2-step combo, so the filler rule must not consume it.
        session.participant(1).qiPool().gain(Element.METAL, 1);
        session.executeCurrentEnemyTurn();
        assertTrue(activatedAbilityIds(session.drainPresentationEvents(), 1).isEmpty(),
            "reserveQi should bank Qi rather than spending it on filler");
    }

    @Test
    void comboPaymentPlannerPreservesSpecificElementForLaterStep() {
        // Step 1 costs ANY(1), Step 2 costs METAL(1). Naive payment would spend METAL on step 1 and starve step 2.
        CombatSession session = startEnemyTurnSession(buildRegistries(), comboGuardTemplate());
        CombatParticipant enemy = session.participant(1);
        enemy.qiPool().gain(Element.METAL, 1);
        enemy.qiPool().gain(Element.FIRE, 1);
        session.executeCurrentEnemyTurn();
        assertEquals(List.of("step1", "step2"), activatedAbilityIds(session.drainPresentationEvents(), 1),
            "Sequential payment planner must spend FIRE on step1 so METAL remains for step2");
    }

    private static EnemyTemplate comboGuardTemplate() {
        Ability step1 = activeAbility("step1", List.of(QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), "ping");
        Ability step2 = activeAbility("step2", List.of(QiCostTerm.element(Element.METAL, 1)), Set.of(TargetingRule.TARGET_ENEMY), "ping");
        Ability filler = activeAbility("filler", List.of(QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), "ping");
        EnemyAiProfile ai = EnemyAiProfile.singleState(
            SelectionMode.PRIORITY,
            List.of(
                new AiRule(List.of("step1", "step2"), AiCondition.EMPTY, 1, TargetPolicy.PLAYER, true, true, null),
                AiRule.ability("filler")
            )
        );
        return new EnemyTemplate(
            1, "Combo Guard", 30, 30.0, Map.of(), 0, List.of(step1, step2, filler), List.of(), ai
        );
    }

    @Test
    void generatorToSpenderComboWorksWhenRequireFullQiUpfrontIsFalse() {
        EffectRegistries registries = buildRegistries();
        Ability channelFire = activeAbility("channel_fire", List.of(), Set.of(TargetingRule.SELF), "gain_fire");
        Ability fireBurst = activeAbility("fire_burst", List.of(QiCostTerm.element(Element.FIRE, 2)), Set.of(TargetingRule.TARGET_ENEMY), "ping");

        AiCondition oncePerTurn = new AiCondition(
            null, null, null, null, null, null,
            null, null, null, null,
            null, null, null, null,
            1, null, null
        );
        EnemyAiProfile ai = EnemyAiProfile.singleState(
            SelectionMode.PRIORITY,
            List.of(new AiRule(List.of("channel_fire", "fire_burst"), oncePerTurn, 1, TargetPolicy.PLAYER, false, false, null))
        );

        EnemyTemplate enemyTemplate = new EnemyTemplate(
            1, "Pyromancer", 30, 30.0, Map.of(), 0, List.of(channelFire, fireBurst), List.of(), ai
        );
        CombatSession session = startEnemyTurnSession(registries, enemyTemplate);

        // Starts with 0 Qi; channel_fire generates 2 FIRE Qi, enabling fire_burst immediately.
        session.executeCurrentEnemyTurn();
        List<String> used = activatedAbilityIds(session.drainPresentationEvents(), 1);
        assertEquals(List.of("channel_fire", "fire_burst"), used);
    }

    @Test
    void lowestHpTargetPolicySelectsWeakerPlayerSideAlly() {
        AssassinFixture fixture = assassinFixture();
        fixture.session().executeCurrentEnemyTurn();
        List<AbilityActivated> acts = enemyActivations(fixture.session());
        assertEquals("mark", acts.get(0).abilityId());
        assertEquals(List.of(fixture.ally().entityId()), acts.get(0).targetEntityIds());
    }

    @Test
    void statusConditionRuleFiresOnceItsConditionIsMetWithinTheSameTurn() {
        AssassinFixture fixture = assassinFixture();
        // No bleed yet -> "mark" applies 2 bleed, which then satisfies "execute"'s bleed>=2 condition.
        fixture.session().executeCurrentEnemyTurn();
        List<AbilityActivated> acts = enemyActivations(fixture.session());
        assertEquals(List.of("mark", "execute"), acts.stream().map(AbilityActivated::abilityId).toList());
        assertEquals(List.of(fixture.ally().entityId()), acts.get(1).targetEntityIds());
    }

    @Test
    void aiStateIsUnchangedWhileTransitionConditionIsUnmet() {
        AssassinFixture fixture = assassinFixture();
        fixture.session().executeCurrentEnemyTurn();
        assertEquals("normal", fixture.enemy().currentAiState());
    }

    @Test
    void turnStartTransitionSwitchesStateWhenHpDropsBelowThreshold() {
        AssassinFixture fixture = assassinFixture();
        advanceToNextEnemyTurnAtLowHp(fixture);
        assertEquals("enraged", fixture.enemy().currentAiState());
    }

    @Test
    void transitionedStateUsesItsOwnRulesAndTargetPolicy() {
        AssassinFixture fixture = assassinFixture();
        advanceToNextEnemyTurnAtLowHp(fixture);
        List<AbilityActivated> acts = enemyActivations(fixture.session());
        assertEquals(1, acts.size());
        assertEquals("rage_hit", acts.get(0).abilityId());
        assertEquals(List.of(fixture.player().entityId()), acts.get(0).targetEntityIds());
    }

    private record AssassinFixture(
        CombatSession session,
        CombatParticipant enemy,
        CombatParticipant player,
        CombatParticipant ally
    ) {}

    private static AssassinFixture assassinFixture() {
        EffectRegistries registries = buildRegistries();
        Ability mark = activeAbility("mark", List.of(), Set.of(TargetingRule.TARGET_ENEMY), "apply_bleed");
        Ability execute = activeAbility("execute", List.of(), Set.of(TargetingRule.TARGET_ENEMY), "ping");
        Ability rageHit = activeAbility("rage_hit", List.of(), Set.of(TargetingRule.TARGET_ENEMY), "ping");

        AiCondition bleedCheck = new AiCondition(
            null, null, null, null, null, null,
            null, new StatusCondition("bleed", 2), null, null,
            null, null, null, null,
            1, null, null
        );
        AiCondition oncePerTurn = new AiCondition(
            null, null, null, null, null, null,
            null, null, null, null,
            null, null, null, null,
            1, null, null
        );
        AiCondition lowHpCondition = new AiCondition(
            50.0, null, null, null, null, null,
            null, null, null, null,
            null, null, null, null,
            null, null, null
        );

        AiState normalState = new AiState(
            SelectionMode.PRIORITY,
            List.of(
                new AiRule(List.of("execute"), bleedCheck, 1, TargetPolicy.LOWEST_HP, true, false, null),
                new AiRule(List.of("mark"), oncePerTurn, 1, TargetPolicy.LOWEST_HP, true, false, null)
            ),
            List.of(
                new AiTransition(TransitionTrigger.TURN_START, null, lowHpCondition, "enraged")
            )
        );
        AiState enragedState = new AiState(
            SelectionMode.PRIORITY,
            List.of(new AiRule(List.of("rage_hit"), oncePerTurn, 1, TargetPolicy.PLAYER, true, false, null)),
            List.of()
        );

        EnemyAiProfile ai = new EnemyAiProfile("normal", Map.of("normal", normalState, "enraged", enragedState));
        EnemyTemplate enemyTemplate = new EnemyTemplate(
            1, "Assassin", 40, 30.0, Map.of(), 0, List.of(mark, execute, rageHit), List.of(), ai
        );

        CombatSession session = startEnemyTurnSession(registries, enemyTemplate);
        CombatParticipant enemy = session.participant(1);
        CombatParticipant player = session.player();

        // A weaker player-side ally (10 HP) makes LOWEST_HP prefer it over the player (50 HP).
        EnemyTemplate allyTemplate = new EnemyTemplate(99, "Weak Ally", 10, 1.0, Map.of(), 0, List.of(), List.of());
        CombatParticipant ally = session.summonParticipant(CombatSide.PLAYER_SIDE, 2, allyTemplate);
        return new AssassinFixture(session, enemy, player, ally);
    }

    /** Runs the first enemy turn, drops the enemy below 50% HP, then executes its next turn. */
    private static void advanceToNextEnemyTurnAtLowHp(AssassinFixture fixture) {
        CombatSession session = fixture.session();
        session.executeCurrentEnemyTurn();
        assertEquals("normal", fixture.enemy().currentAiState());
        session.drainPresentationEvents();
        fixture.enemy().setCurrentHp(15);
        while (session.phase() == CombatSnapshot.CombatPhase.AWAITING_PLAYER_ACTION) {
            session.endPlayerTurn();
        }
        session.executeCurrentEnemyTurn();
    }

    private static List<AbilityActivated> enemyActivations(CombatSession session) {
        return session.drainPresentationEvents().stream()
            .filter(AbilityActivated.class::isInstance)
            .map(AbilityActivated.class::cast)
            .filter(e -> e.actorEntityId() == 1)
            .toList();
    }

    private ContentLoadResult<Ability> loadProjectAbilities() throws IOException {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        return new ContentLoader(new WarningLog(tempDir.resolve("abilities-warnings.log")))
            .loadAbilities(PROJECT_ABILITIES, registries.ability());
    }

    private ContentLoadResult<EnemyTemplate> loadProjectEnemies() throws IOException {
        List<Ability> abilities = loadProjectAbilities().validEntries();
        return new EnemyTemplateLoader(new WarningLog(tempDir.resolve("enemies-warnings.log")))
            .loadEnemies(PROJECT_ENEMIES, abilities);
    }

    private static List<JsonNode> rawEnemies() throws IOException {
        List<JsonNode> entries = new ArrayList<>();
        RAW_JSON.readTree(PROJECT_ENEMIES.toFile()).path("enemies").forEach(entries::add);
        return entries;
    }

    private static Map<Integer, JsonNode> rawEnemiesById() throws IOException {
        Map<Integer, JsonNode> byId = new LinkedHashMap<>();
        for (JsonNode entry : rawEnemies()) {
            byId.put(entry.path("id").asInt(), entry);
        }
        return byId;
    }

    private static Map<String, JsonNode> rawEntriesById(Path file, String arrayField, String idField) throws IOException {
        Map<String, JsonNode> byId = new LinkedHashMap<>();
        RAW_JSON.readTree(file.toFile()).path(arrayField).forEach(entry -> byId.put(entry.path(idField).asText(), entry));
        return byId;
    }

    private static String optionalText(JsonNode entry, String field) {
        return entry != null && entry.hasNonNull(field) ? entry.get(field).asText().trim() : null;
    }

    private static List<String> textList(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return values;
    }

    private static CombatSession startEnemyTurnSession(EffectRegistries registries, EnemyTemplate enemyTemplate) {
        EnemyEncounterDefinition encounter = new EnemyEncounterDefinition(
            1, "AI Test", 10, List.of(new EnemySpawn(1, enemyTemplate.enemyId())), List.of(), List.of()
        );
        PlayerCombatSetup player = new PlayerCombatSetup("Hero", 50, 50, 10.0, Map.of(), 0, List.of(), List.of());
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(42L), player, encounter, Map.of(enemyTemplate.enemyId(), enemyTemplate)
        );
        session.startCombat();
        session.drainPresentationEvents();
        assertEquals(CombatSnapshot.CombatPhase.ENEMY_TURN, session.phase());
        return session;
    }

    private static List<String> activatedAbilityIds(List<CombatPresentationEvent> events, int actorId) {
        return events.stream()
            .filter(AbilityActivated.class::isInstance)
            .map(AbilityActivated.class::cast)
            .filter(e -> e.actorEntityId() == actorId)
            .map(AbilityActivated::abilityId)
            .toList();
    }

    private static Ability activeAbility(
        String id,
        List<QiCostTerm> cost,
        Set<TargetingRule> rules,
        String effectId
    ) {
        return new Ability(id, id, AbilityType.ACTIVE, cost, rules, List.of(EffectInvocation.of(effectId)));
    }

    private static EffectRegistries buildRegistries() {
        EffectRegistries registries = new EffectRegistries();
        CombatImmediateEffect noop = new CombatImmediateEffect() {
            @Override public String id() { return "noop"; }
            @Override public void execute(CombatEffects.CombatEffectContext context) {}
        };
        CombatImmediateEffect ping = new CombatImmediateEffect() {
            @Override public String id() { return "ping"; }
            @Override public void execute(CombatEffects.CombatEffectContext context) {
                for (int targetId : context.targetEntityIds()) {
                    context.dealAttackDamage(context.sourceEntityId(), targetId, 2.0);
                }
            }
        };
        CombatImmediateEffect gainFire = new CombatImmediateEffect() {
            @Override public String id() { return "gain_fire"; }
            @Override public void execute(CombatEffects.CombatEffectContext context) {
                context.gainQi(context.sourceEntityId(), Element.FIRE, 2);
            }
        };
        CombatImmediateEffect applyBleed = new CombatImmediateEffect() {
            @Override public String id() { return "apply_bleed"; }
            @Override public void execute(CombatEffects.CombatEffectContext context) {
                for (int targetId : context.targetEntityIds()) {
                    context.applyStatus(context.sourceEntityId(), targetId, "bleed", 2);
                }
            }
        };
        CombatStatusEffect bleed = new CombatStatusEffect() {
            @Override public String id() { return "bleed"; }
            @Override public StatusPolarity polarity() { return StatusPolarity.NEGATIVE; }
        };
        registries.initialize(new EffectRegistries.Definitions(
            List.of(noop, ping, gainFire, applyBleed),
            List.of(),
            List.of(bleed),
            List.of(),
            List.of()
        ));
        return registries;
    }
}

package karmic.desktop.game;

import karmic.combat.CombatConfig;
import karmic.combat.CombatSnapshot;
import karmic.combat.CombatSnapshot.LingeringEffectSnapshot;
import karmic.combat.CombatSnapshot.ParticipantSnapshot;
import karmic.combat.CombatSnapshot.StatusSnapshot;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.desktop.settings.GameSettings;
import karmic.desktop.settings.LanguageResolver;
import karmic.desktop.settings.SettingsStore;
import karmic.desktop.ui.UiText;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityElementCondition;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.BonusConditionGroup;
import karmic.engine.EngineContracts.ConditionCombinator;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.HealedThisTurnCondition;
import karmic.engine.EngineContracts.HybridChildEffect;
import karmic.engine.EngineContracts.HybridChildTargeting;
import karmic.engine.EngineContracts.HybridLingeringDefinition;
import karmic.engine.EngineContracts.HybridScalingMode;
import karmic.engine.EngineContracts.HybridStackLossRule;
import karmic.engine.EngineContracts.ParticipantHasStatusCondition;
import karmic.engine.EngineContracts.ParticipantHpPercentCondition;
import karmic.engine.EngineContracts.PreviousAbilityCondition;
import karmic.engine.EngineContracts.PreviousAbilityConditionType;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.SelfHasLingeringCondition;
import karmic.engine.EngineContracts.SelfMoreBlockThanTargetCondition;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.StatusPolarity;
import karmic.engine.EngineContracts.TargetNegativeStatusTypesCondition;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.WarningLog;
import karmic.localization.Localization;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontendLogicTest {
    @Test
    void settingsRoundTripAndFallBackToDefaultsWhenMissingOrCorrupt(@TempDir Path dir) throws IOException {
        SettingsStore store = new SettingsStore(dir.resolve("saves").resolve("settings.json"));
        assertEquals(GameSettings.TextSpeed.REGULAR, store.load().textSpeed);

        GameSettings settings = new GameSettings();
        settings.windowMode = GameSettings.WindowMode.BORDERLESS;
        settings.animationSpeed = GameSettings.AnimationSpeed.FAST;
        settings.textSpeed = GameSettings.TextSpeed.INSTANT;
        settings.musicVolume = 0.25f;
        settings.skipAllDialogue = true;
        settings.developerMode = true;
        settings.language = "zh";
        store.save(settings);

        GameSettings loaded = store.load();
        assertEquals(GameSettings.WindowMode.BORDERLESS, loaded.windowMode);
        assertEquals(GameSettings.AnimationSpeed.FAST, loaded.animationSpeed);
        assertEquals(GameSettings.TextSpeed.INSTANT, loaded.textSpeed);
        assertEquals(0.25f, loaded.musicVolume, 1e-6);
        assertTrue(loaded.skipAllDialogue);
        assertTrue(loaded.developerMode);
        assertEquals("zh", loaded.language);

        Files.writeString(store.file(), "{ not json");
        assertEquals(GameSettings.SYSTEM_LANGUAGE, store.load().language);
    }

    @Test
    void languageFollowsSettingThenSystemThenEnglish() {
        assertEquals("zh", LanguageResolver.resolve("system", Locale.SIMPLIFIED_CHINESE).getLanguage());
        assertEquals("en", LanguageResolver.resolve("system", Locale.JAPANESE).getLanguage());
        assertEquals("en", LanguageResolver.resolve("en", Locale.SIMPLIFIED_CHINESE).getLanguage());
        assertEquals("en", LanguageResolver.resolve("fr", Locale.SIMPLIFIED_CHINESE).getLanguage());
    }

    @Test
    void qiPlannerAutoPicksMostPlentifulQiAndValidatesManualSwaps() {
        Map<Element, Integer> stored = Map.of(Element.FIRE, 1, Element.WATER, 3, Element.EARTH, 2);
        QiPaymentPlanner planner = new QiPaymentPlanner(
            List.of(QiCostTerm.element(Element.FIRE, 1), QiCostTerm.any(2)), stored, 10
        );
        assertEquals(Map.of(Element.FIRE, 1, Element.WATER, 2), planner.selected());
        assertTrue(planner.isValid());
        assertFalse(planner.canAdd(Element.WATER), "cannot add Qi when payment is already valid");
        assertFalse(planner.add(Element.WATER), "add() must reject extra Qi when payment is already valid");
        assertEquals(Map.of(Element.FIRE, 1, Element.WATER, 2), planner.selected());

        assertTrue(planner.remove(Element.WATER));
        assertFalse(planner.isValid());
        assertTrue(planner.canAdd(Element.EARTH));
        assertTrue(planner.add(Element.EARTH));
        assertTrue(planner.isValid());
        assertFalse(planner.canAdd(Element.EARTH));
        assertFalse(planner.add(Element.EARTH));
        assertEquals(2, planner.remaining(Element.WATER));

        assertTrue(planner.remove(Element.FIRE));
        assertTrue(planner.add(Element.WATER));
        assertFalse(planner.isValid(), "the fixed Fire cost cannot be paid with Water");

        QiPaymentPlanner single = new QiPaymentPlanner(
            List.of(QiCostTerm.singleElement(2, Set.of(Element.WATER))), stored, 10
        );
        assertEquals(Map.of(Element.EARTH, 2), single.selected());

        QiPaymentPlanner unaffordable = new QiPaymentPlanner(List.of(QiCostTerm.element(Element.METAL, 1)), stored, 10);
        assertTrue(unaffordable.selected().isEmpty());
        assertFalse(unaffordable.isValid());
    }

    @Test
    void attackEstimateAppliesStrengthSharpnessFerocityWeakAndVulnerable() {
        CombatConfig config = new CombatConfig(8, 10, 10, 65535, List.of(1, 1, 1, 1, 1), 1.5, 0.5, 1.1);
        ParticipantSnapshot attacker = participant(0, true, 0, 10,
            List.of(new StatusSnapshot("strength", StatusPolarity.POSITIVE, 2)),
            List.of(lingering("sharpness", 3), lingering("ferocity", 1)));
        ParticipantSnapshot target = participant(1, false, 0, 10,
            List.of(new StatusSnapshot("vulnerable", StatusPolarity.NEGATIVE, 1)), List.of());

        // ((6 + 2) + 3) * 1.1 * 1.5 = 18.15 -> 18
        assertEquals(18, AttackEstimator.estimate(6, 1.0, attacker, target, config));
        // Without a target: (11 * 1.1) = 12.1 -> 12
        assertEquals(12, AttackEstimator.estimate(6, 1.0, attacker, null, config));

        ParticipantSnapshot weakened = participant(0, true, 0, 10,
            List.of(new StatusSnapshot("weak", StatusPolarity.NEGATIVE, 1)), List.of());
        assertEquals(3, AttackEstimator.estimate(6, 1.0, weakened, null, config));
    }

    @Test
    void turnOrderPreviewReplaysGaugeWithTieBreaks() {
        ParticipantSnapshot player = participant(0, true, 0, 10, List.of(), List.of());
        ParticipantSnapshot fast = participant(1, false, 0, 20, List.of(), List.of());
        CombatSnapshot snapshot = new CombatSnapshot(1, "Preview", CombatSnapshot.CombatPhase.AWAITING_PLAYER_ACTION,
            CombatSnapshot.CombatOutcome.ONGOING, 1, 0, 20, List.of(player, fast), List.of(), List.of());

        // Threshold 20: the enemy (speed 20) fills every tick and the player (speed 10) every second tick;
        // when both are ready with equal gauge, the higher-Speed enemy acts first.
        assertEquals(List.of(0, 1, 1, 0, 1, 1), TurnOrderPreview.predict(snapshot, 6));
    }

    @Test
    void abilityDescriberShowsBonusConditionsOnlyWhenExpanded(@TempDir Path dir) throws IOException {
        WarningLog warnings = new WarningLog(dir.resolve("warnings.log"));
        Path localizationDir = Path.of("..", "data", "localization").normalize();
        if (!Files.exists(localizationDir)) {
            localizationDir = Path.of("data", "localization");
        }
        Map<String, String> contentNames = Map.of(
            "ability.test_bonus.name", "Test Bonus",
            "ability.sword_1_basic.name", "Basic Sword"
        );
        Localization en = Localization.load(localizationDir, Locale.ENGLISH, contentNames, warnings);
        Localization zh = Localization.load(localizationDir, Locale.CHINESE, Map.of(), warnings);
        zh.validateTranslations();
        String log = Files.readString(warnings.path());
        assertFalse(log.contains("missing translation"), "Unexpected missing translations: " + log);

        AbilityDescriber describer = new AbilityDescriber(new UiText(en, Locale.ENGLISH));
        HybridLingeringDefinition hybrid = new HybridLingeringDefinition(
            "ON_TURN_START", 1, HybridScalingMode.PER_STACK, HybridStackLossRule.onTriggerAll(),
            List.of(new HybridChildEffect(
                "defend", Map.of("amount", 3), HybridChildTargeting.SELF,
                new BonusConditionGroup(ConditionCombinator.OR, List.of(
                    new AbilityElementCondition(Element.METAL)
                ))
            ))
        );
        Ability ability = new Ability(
            "test_bonus", "Test Bonus", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(
                new EffectInvocation("attack", Map.of("amount", 5), null,
                    new BonusConditionGroup(ConditionCombinator.AND, List.of(
                        new PreviousAbilityCondition(PreviousAbilityConditionType.ID_CONTAINS, "fire"),
                        new ParticipantHasStatusCondition(true, "poison", 2)
                    ))),
                new EffectInvocation("defend", Map.of("amount", 4), null,
                    new BonusConditionGroup(ConditionCombinator.OR, List.of(
                        new PreviousAbilityCondition(PreviousAbilityConditionType.ID_EQUALS, "sword_1_basic"),
                        new HealedThisTurnCondition(10),
                        new TargetNegativeStatusTypesCondition(1),
                        new SelfHasLingeringCondition("sharpness", 1),
                        new SelfMoreBlockThanTargetCondition(),
                        new ParticipantHpPercentCondition(false, false, 50.0)
                    ))),
                EffectInvocation.hybrid(hybrid, null, null)
            )
        );

        AbilityDescriber.Description compact = describer.describe(ability, AbilityDescriber.LiveContext.NONE);
        assertEquals(List.of(
            "[Bonus] Deal 5 damage.",
            "[Bonus] Gain 4 Block.",
            "Applies a lingering trigger effect."
        ), compact.lines());
        assertTrue(compact.keywords().isEmpty());

        AbilityDescriber.Description expanded = describer.describe(ability, AbilityDescriber.LiveContext.NONE, true);
        assertEquals(List.of(
            "[Bonus — If previous ability matches \"Fire\" and target has at least 2 Poison] Deal 5 damage.",
            "[Bonus — If previous ability was Basic Sword or healed at least 10 HP this turn or target has at least 1 negative status or you have at least 1 Sharpness or you have more Block than the target or your HP is below 50%] Gain 4 Block.",
            "Gain 1 stack of Lingering Trigger (at turn start, per stack, removes all stacks on trigger):",
            "• [Bonus — If ability uses Metal Qi] Gain 3 Block."
        ), expanded.lines());
        assertEquals(Set.of("poison", "sharpness"), expanded.keywords());
    }

    @Test
    void abilityDescriberShowsFullHybridLingeringOnlyWhenExpanded(@TempDir Path dir) throws IOException {
        WarningLog warnings = new WarningLog(dir.resolve("warnings.log"));
        Path localizationDir = Path.of("..", "data", "localization").normalize();
        if (!Files.exists(localizationDir)) {
            localizationDir = Path.of("data", "localization");
        }
        Localization en = Localization.load(localizationDir, Locale.ENGLISH,
            Map.of("ability.test_hybrid.name", "Test Hybrid"), warnings);
        AbilityDescriber describer = new AbilityDescriber(new UiText(en, Locale.ENGLISH));

        HybridLingeringDefinition hybrid = new HybridLingeringDefinition(
            "ON_HEALED", 2, HybridScalingMode.FIXED, HybridStackLossRule.onTrigger(1),
            List.of(
                new HybridChildEffect("effect_damage", Map.of("amount", 4), HybridChildTargeting.ALL_ENEMIES),
                new HybridChildEffect("apply_lingering", Map.of("lingeringId", "sharpness", "stacks", 1),
                    HybridChildTargeting.SELF)
            )
        );
        Ability ability = new Ability(
            "test_hybrid", "Test Hybrid", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.hybrid(hybrid, null, null))
        );

        assertEquals(List.of("Applies a lingering trigger effect."),
            describer.describe(ability, AbilityDescriber.LiveContext.NONE).lines());

        AbilityDescriber.Description expanded = describer.describe(ability, AbilityDescriber.LiveContext.NONE, true);
        assertEquals(List.of(
            "Gain 2 stacks of Lingering Trigger (when healed, fixed, loses 1 stack on trigger):",
            "• Deal 4 effect damage. (All enemies)",
            "• Gain 1 Sharpness."
        ), expanded.lines());
        assertEquals(Set.of("sharpness"), expanded.keywords());
    }

    @Test
    void abilityDescriberShowsCurrentEffectsOnCardsAndOriginalWithScalingsWhenExpanded(@TempDir Path dir) throws IOException {
        WarningLog warnings = new WarningLog(dir.resolve("warnings.log"));
        Path localizationDir = Path.of("..", "data", "localization").normalize();
        if (!Files.exists(localizationDir)) {
            localizationDir = Path.of("data", "localization");
        }
        Localization en = Localization.load(localizationDir, Locale.ENGLISH,
            Map.of("ability.test_scaled.name", "Test Scaled"), warnings);
        AbilityDescriber describer = new AbilityDescriber(new UiText(en, Locale.ENGLISH));

        CombatConfig config = new CombatConfig(8, 10, 10, 65535, List.of(1, 1, 1, 1, 1), 1.5, 0.5, 1.1);
        ParticipantSnapshot actor = new ParticipantSnapshot(
            0, 0, CombatSide.PLAYER_SIDE, true, "Hero", null, 50, 50, 10, 10, 0, true,
            Map.of(), Map.of(), List.of(), List.of(),
            List.of(new StatusSnapshot("strength", StatusPolarity.POSITIVE, 2)),
            List.of()
        );
        ParticipantSnapshot target = participant(1, false, 0, 10,
            List.of(new StatusSnapshot("vulnerable", StatusPolarity.NEGATIVE, 1)), List.of());

        Ability ability = new Ability(
            "test_scaled", "Test Scaled", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.TARGET_ENEMY),
            List.of(
                EffectInvocation.of("attack", Map.of("amount", 6)),
                EffectInvocation.of("defend", Map.of("amount", 4)),
                EffectInvocation.of("scaled_effect", Map.of(
                    "effect", "apply_lingering",
                    "source", "SELF",
                    "metric", "BLOCK",
                    "percent", 100,
                    "lingeringId", "sharpness",
                    "consumeMetric", true
                )),
                EffectInvocation.of("scaled_effect", Map.of(
                    "effect", "defend",
                    "source", "SELF",
                    "metric", "SUBLIMITY",
                    "percent", 100,
                    "base", 8,
                    "cap", 30,
                    "repeatMetric", "TRANSCENDANCE"
                ))
            )
        );

        AbilityDescriber.LiveContext live = new AbilityDescriber.LiveContext(
            actor, target, config, 1.5, List.of(actor, target),
            Map.of(SpiritCategory.SUBLIMITY, 5, SpiritCategory.TRANSCENDANCE, 2), 0
        );

        // Current card view:
        // attack: ((6 * 1.5) + 2) * 1.5 = 16.5 -> 16
        // defend: 4 * 1.5 = 6
        // scaled sharpness from 10 Block: 10 Sharpness
        // scaled defend from 8 + 5 Sublimity = 13 * 1.5 = 19, repeated 2 times
        AbilityDescriber.Description current = describer.describe(ability, live);
        assertEquals(List.of(
            "Deal 16 damage.",
            "Gain 6 Block.",
            "Gain 10 Sharpness.",
            "Gain 19 Block. (×2)"
        ), current.lines());
        assertEquals(Set.of("sharpness"), current.keywords());

        // Expanded view: original unscaled base values and scaling formulas
        AbilityDescriber.Description expanded = describer.describe(ability, live, true);
        assertEquals(List.of(
            "Deal 6 damage.",
            "Gain 4 Block.",
            "Gain Sharpness (100% of your Block, consumes Block)",
            "Gain scaled Block (8 + 100% of your Sublimity, max 30, repeats 1× Transcendance times)"
        ), expanded.lines());
        assertEquals(Set.of("sharpness"), expanded.keywords());
    }

    private static LingeringEffectSnapshot lingering(String id, int stacks) {
        return new LingeringEffectSnapshot(id + "-1", id, "ON_ATTACK", stacks, null, null, false);
    }

    private static ParticipantSnapshot participant(
        int id, boolean player, double gauge, double speed, List<StatusSnapshot> statuses,
        List<LingeringEffectSnapshot> lingering
    ) {
        return new ParticipantSnapshot(id, id, player ? CombatSide.PLAYER_SIDE : CombatSide.ENEMY_SIDE, player,
            player ? "Hero" : "Enemy", player ? null : 1, 50, 50, 0, speed, gauge, true, Map.of(), Map.of(),
            List.of(), List.of(), statuses, lingering);
    }
}

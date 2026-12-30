package karmic.desktop.game;

import karmic.combat.CombatConfig;
import karmic.combat.CombatSnapshot;
import karmic.combat.CombatSnapshot.LingeringEffectSnapshot;
import karmic.combat.CombatSnapshot.ParticipantSnapshot;
import karmic.combat.CombatSnapshot.StatusSnapshot;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.desktop.settings.GameSettings;
import karmic.desktop.settings.SettingsStore;
import karmic.desktop.ui.UiText;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.StatusPolarity;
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
    private static final Map<Element, Integer> STORED_QI = Map.of(Element.FIRE, 1, Element.WATER, 3, Element.EARTH, 2);
    private static final CombatConfig ESTIMATE_CONFIG =
        new CombatConfig(8, 10, 10, 65535, List.of(1, 1, 1, 1, 1), 1.5, 0.5, 1.1);

    @Test
    void settingsLoadDefaultsWhenFileIsMissing(@TempDir Path dir) {
        assertEquals(GameSettings.TextSpeed.REGULAR, settingsStore(dir).load().textSpeed);
    }

    @Test
    void settingsLoadDefaultsWhenFileIsCorrupt(@TempDir Path dir) throws IOException {
        SettingsStore store = settingsStore(dir);
        GameSettings settings = new GameSettings();
        settings.language = "zh";
        store.save(settings);
        Files.writeString(store.file(), "{ not json");

        assertEquals(GameSettings.SYSTEM_LANGUAGE, store.load().language);
    }

    @Test
    void settingsRoundTripThroughStore(@TempDir Path dir) throws IOException {
        SettingsStore store = settingsStore(dir);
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
    }

    @Test
    void qiPlannerAutoPicksMostPlentifulQiForAnyCost() {
        assertEquals(Map.of(Element.FIRE, 1, Element.WATER, 2), fireAndTwoAnyPlanner().selected());
        assertTrue(fireAndTwoAnyPlanner().isValid());
    }

    @Test
    void qiPlannerRejectsExtraQiOnceValid() {
        QiPaymentPlanner planner = fireAndTwoAnyPlanner();

        assertFalse(planner.canAdd(Element.WATER));
        assertFalse(planner.add(Element.WATER));
        assertEquals(Map.of(Element.FIRE, 1, Element.WATER, 2), planner.selected());
    }

    @Test
    void qiPlannerAllowsManualSwapOfAnyQi() {
        QiPaymentPlanner planner = fireAndTwoAnyPlanner();

        assertTrue(planner.remove(Element.WATER));
        assertFalse(planner.isValid());
        assertTrue(planner.canAdd(Element.EARTH));
        assertTrue(planner.add(Element.EARTH));

        assertTrue(planner.isValid());
        assertFalse(planner.canAdd(Element.EARTH));
        assertFalse(planner.add(Element.EARTH));
        assertEquals(2, planner.remaining(Element.WATER));
    }

    @Test
    void qiPlannerCannotPayFixedElementCostWithOtherElement() {
        QiPaymentPlanner planner = fireAndTwoAnyPlanner();

        assertTrue(planner.remove(Element.FIRE));
        assertTrue(planner.add(Element.WATER));

        assertFalse(planner.isValid(), "the fixed Fire cost cannot be paid with Water");
    }

    @Test
    void qiPlannerSingleElementCostPicksMostPlentifulEligibleElement() {
        QiPaymentPlanner single = new QiPaymentPlanner(
            List.of(QiCostTerm.singleElement(2, Set.of(Element.WATER))), STORED_QI, 10
        );
        assertEquals(Map.of(Element.EARTH, 2), single.selected());
    }

    @Test
    void qiPlannerSelectsNothingWhenUnaffordable() {
        QiPaymentPlanner unaffordable = new QiPaymentPlanner(List.of(QiCostTerm.element(Element.METAL, 1)), STORED_QI, 10);
        assertTrue(unaffordable.selected().isEmpty());
        assertFalse(unaffordable.isValid());
    }

    @Test
    void attackEstimateAppliesStrengthSharpnessFerocityAndVulnerable() {
        // ((6 + 2) + 3) * 1.1 * 1.5 = 18.15 -> 18
        assertEquals(18, AttackEstimator.estimate(6, 1.0, buffedAttacker(), vulnerableTarget(), ESTIMATE_CONFIG));
    }

    @Test
    void attackEstimateWithoutTargetSkipsTargetModifiers() {
        // (11 * 1.1) = 12.1 -> 12
        assertEquals(12, AttackEstimator.estimate(6, 1.0, buffedAttacker(), null, ESTIMATE_CONFIG));
    }

    @Test
    void attackEstimateAppliesWeak() {
        ParticipantSnapshot weakened = participant(0, true, 0, 10,
            List.of(new StatusSnapshot("weak", StatusPolarity.NEGATIVE, 1)), List.of());
        assertEquals(3, AttackEstimator.estimate(6, 1.0, weakened, null, ESTIMATE_CONFIG));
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
    void chineseCatalogTranslatesEveryEnglishUiKey(@TempDir Path dir) throws IOException {
        WarningLog warnings = new WarningLog(dir.resolve("warnings.log"));
        Localization zh = Localization.load(AbilityDescriberTest.localizationDir(), Locale.CHINESE, Map.of(), warnings);

        zh.validateTranslations();

        String log = Files.readString(warnings.path());
        assertFalse(log.contains("missing translation"), "Unexpected missing translations: " + log);
    }

    @Test
    void cardViewShowsCurrentScaledValues(@TempDir Path dir) throws IOException {
        // attack: ((6 * 1.5) + 2) * 1.5 = 16.5 -> 16
        // defend: 4 * 1.5 = 6
        // scaled sharpness from 10 Block: 10 Sharpness
        // scaled defend from 8 + 5 Sublimity = 13 * 1.5 = 19, repeated 2 times
        AbilityDescriber.Description current = scaledDescriber(dir).describe(scaledAbility(), scaledLiveContext());

        assertEquals(List.of(
            "Deal 16 damage.",
            "Gain 6 Block.",
            "Gain 10 Sharpness.",
            "Gain 19 Block. (×2)"
        ), current.lines());
        assertEquals(Set.of("sharpness"), current.keywords());
    }

    @Test
    void expandedViewShowsUnscaledBaseValuesAndScalingFormulas(@TempDir Path dir) throws IOException {
        AbilityDescriber.Description expanded =
            scaledDescriber(dir).describe(scaledAbility(), scaledLiveContext(), true);

        assertEquals(List.of(
            "Deal 6 damage.",
            "Gain 4 Block.",
            "Gain Sharpness (100% of your Block, consumes Block)",
            "Gain scaled Block (8 + 100% of your Sublimity, max 30, repeats 1× Transcendance times)"
        ), expanded.lines());
        assertEquals(Set.of("sharpness"), expanded.keywords());
    }

    private static AbilityDescriber scaledDescriber(Path dir) throws IOException {
        WarningLog warnings = new WarningLog(dir.resolve("warnings.log"));
        Localization en = Localization.load(AbilityDescriberTest.localizationDir(), Locale.ENGLISH,
            Map.of("ability.test_scaled.name", "Test Scaled"), warnings);
        return new AbilityDescriber(new UiText(en, Locale.ENGLISH));
    }

    /** Actor: 10 Block, 2 Strength; target: 1 Vulnerable; 5 Sublimity, 2 Transcendance; 1.5x effect multiplier. */
    private static AbilityDescriber.LiveContext scaledLiveContext() {
        ParticipantSnapshot actor = new ParticipantSnapshot(
            0, 0, CombatSide.PLAYER_SIDE, true, "Hero", null, 50, 50, 10, 10, 0, true,
            Map.of(), Map.of(), List.of(), List.of(),
            List.of(new StatusSnapshot("strength", StatusPolarity.POSITIVE, 2)),
            List.of()
        );
        ParticipantSnapshot target = vulnerableTarget();
        return new AbilityDescriber.LiveContext(
            actor, target, ESTIMATE_CONFIG, 1.5, List.of(actor, target),
            Map.of(SpiritCategory.SUBLIMITY, 5, SpiritCategory.TRANSCENDANCE, 2), 0
        );
    }

    private static Ability scaledAbility() {
        return new Ability(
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
    }

    private static SettingsStore settingsStore(Path dir) {
        return new SettingsStore(dir.resolve("saves").resolve("settings.json"));
    }

    /** Cost: 1 Fire + 2 any, paid from {@link #STORED_QI}. */
    private static QiPaymentPlanner fireAndTwoAnyPlanner() {
        return new QiPaymentPlanner(List.of(QiCostTerm.element(Element.FIRE, 1), QiCostTerm.any(2)), STORED_QI, 10);
    }

    private static ParticipantSnapshot buffedAttacker() {
        return participant(0, true, 0, 10,
            List.of(new StatusSnapshot("strength", StatusPolarity.POSITIVE, 2)),
            List.of(lingering("sharpness", 3), lingering("ferocity", 1)));
    }

    private static ParticipantSnapshot vulnerableTarget() {
        return participant(1, false, 0, 10,
            List.of(new StatusSnapshot("vulnerable", StatusPolarity.NEGATIVE, 1)), List.of());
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

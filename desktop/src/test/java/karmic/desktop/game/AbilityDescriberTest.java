package karmic.desktop.game;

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
import karmic.engine.EngineContracts.SelfHasLingeringCondition;
import karmic.engine.EngineContracts.SelfMoreBlockThanTargetCondition;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Compact (card) vs expanded (tooltip) descriptions for bonus conditions and hybrid lingering effects. */
class AbilityDescriberTest {
    @TempDir
    Path dir;

    @Test
    void compactViewTagsBonusEffectsWithoutListingConditions() throws IOException {
        AbilityDescriber.Description compact = describer().describe(bonusAbility(), AbilityDescriber.LiveContext.NONE);

        assertEquals(List.of(
            "[Bonus] Deal 5 damage.",
            "[Bonus] Gain 4 Block.",
            "Applies a lingering trigger effect."
        ), compact.lines());
        assertTrue(compact.keywords().isEmpty());
    }

    @Test
    void expandedViewSpellsOutBonusConditions() throws IOException {
        AbilityDescriber.Description expanded =
            describer().describe(bonusAbility(), AbilityDescriber.LiveContext.NONE, true);

        assertEquals(List.of(
            "[Bonus — If previous ability matches \"Fire\" and target has at least 2 Poison] Deal 5 damage.",
            "[Bonus — If previous ability was Basic Sword or healed at least 10 HP this turn or target has at least 1 negative status or you have at least 1 Sharpness or you have more Block than the target or your HP is below 50%] Gain 4 Block.",
            "Gain 1 stack of Lingering Trigger (at turn start, per stack, removes all stacks on trigger):",
            "• [Bonus — If ability uses Metal Qi] Gain 3 Block."
        ), expanded.lines());
    }

    @Test
    void expandedViewCollectsKeywordsReferencedByConditions() throws IOException {
        AbilityDescriber.Description expanded =
            describer().describe(bonusAbility(), AbilityDescriber.LiveContext.NONE, true);

        assertEquals(Set.of("poison", "sharpness"), expanded.keywords());
    }

    @Test
    void compactViewSummarizesHybridLingeringEffect() throws IOException {
        assertEquals(List.of("Applies a lingering trigger effect."),
            describer().describe(hybridAbility(), AbilityDescriber.LiveContext.NONE).lines());
    }

    @Test
    void expandedViewListsHybridTriggerAndChildEffects() throws IOException {
        AbilityDescriber.Description expanded =
            describer().describe(hybridAbility(), AbilityDescriber.LiveContext.NONE, true);

        assertEquals(List.of(
            "Gain 2 stacks of Lingering Trigger (when healed, fixed, loses 1 stack on trigger):",
            "• Deal 4 effect damage. (All enemies)",
            "• Gain 1 Sharpness."
        ), expanded.lines());
        assertEquals(Set.of("sharpness"), expanded.keywords());
    }

    static Path localizationDir() {
        Path dir = Path.of("..", "data", "localization").normalize();
        return Files.exists(dir) ? dir : Path.of("data", "localization");
    }

    private AbilityDescriber describer() throws IOException {
        Map<String, String> contentNames = Map.of(
            "ability.test_bonus.name", "Test Bonus",
            "ability.test_hybrid.name", "Test Hybrid",
            "ability.sword_1_basic.name", "Basic Sword"
        );
        WarningLog warnings = new WarningLog(dir.resolve("warnings.log"));
        Localization en = Localization.load(localizationDir(), Locale.ENGLISH, contentNames, warnings);
        return new AbilityDescriber(new UiText(en, Locale.ENGLISH));
    }

    private static Ability bonusAbility() {
        HybridLingeringDefinition hybrid = new HybridLingeringDefinition(
            "ON_TURN_START", 1, HybridScalingMode.PER_STACK, HybridStackLossRule.onTriggerAll(),
            List.of(new HybridChildEffect(
                "defend", Map.of("amount", 3), HybridChildTargeting.SELF,
                new BonusConditionGroup(ConditionCombinator.OR, List.of(new AbilityElementCondition(Element.METAL)))
            ))
        );
        return new Ability(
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
    }

    private static Ability hybridAbility() {
        HybridLingeringDefinition hybrid = new HybridLingeringDefinition(
            "ON_HEALED", 2, HybridScalingMode.FIXED, HybridStackLossRule.onTrigger(1),
            List.of(
                new HybridChildEffect("effect_damage", Map.of("amount", 4), HybridChildTargeting.ALL_ENEMIES),
                new HybridChildEffect("apply_lingering", Map.of("lingeringId", "sharpness", "stacks", 1),
                    HybridChildTargeting.SELF)
            )
        );
        return new Ability(
            "test_hybrid", "Test Hybrid", AbilityType.ACTIVE, List.of(), Set.of(TargetingRule.SELF),
            List.of(EffectInvocation.hybrid(hybrid, null, null))
        );
    }
}

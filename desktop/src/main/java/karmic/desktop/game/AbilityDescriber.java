package karmic.desktop.game;

import karmic.combat.CombatConfig;
import karmic.combat.CombatSnapshot.ParticipantSnapshot;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.desktop.ui.UiText;
import karmic.engine.EngineContracts;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityElementCondition;
import karmic.engine.EngineContracts.BonusCondition;
import karmic.engine.EngineContracts.BonusConditionGroup;
import karmic.engine.EngineContracts.ConditionCombinator;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.HealedThisTurnCondition;
import karmic.engine.EngineContracts.HybridChildEffect;
import karmic.engine.EngineContracts.HybridChildTargeting;
import karmic.engine.EngineContracts.HybridLingeringDefinition;
import karmic.engine.EngineContracts.HybridStackLossRule;
import karmic.engine.EngineContracts.ParticipantHasStatusCondition;
import karmic.engine.EngineContracts.ParticipantHpPercentCondition;
import karmic.engine.EngineContracts.PreviousAbilityCondition;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.QiCostTerm.AnyCost;
import karmic.engine.EngineContracts.QiCostTerm.ElementCost;
import karmic.engine.EngineContracts.QiCostTerm.SingleElementCost;
import karmic.engine.EngineContracts.SelfHasLingeringCondition;
import karmic.engine.EngineContracts.SelfMoreBlockThanTargetCondition;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.StatusPolarity;
import karmic.engine.EngineContracts.TargetNegativeStatusTypesCondition;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.EngineContracts.UseCondition;
import karmic.localization.Localization;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Builds readable ability text (cost, targeting, effects) and the keyword list for tooltips.
 * When a combat context is supplied, Attack numbers are live estimates via {@link AttackEstimator}.
 */
public final class AbilityDescriber {
    private final UiText text;

    public AbilityDescriber(UiText text) {
        this.text = text;
    }

    public record Description(String name, String cost, String targeting, List<String> lines, Set<String> keywords) {}

    /** Combat/run context for current effect numbers; fields may be null or empty outside combat. */
    public record LiveContext(
        ParticipantSnapshot actor,
        ParticipantSnapshot target,
        CombatConfig config,
        double potency,
        List<ParticipantSnapshot> participants,
        Map<SpiritCategory, Integer> spiritStacks,
        int maxSingleEnemyHpLoss
    ) {
        public static final LiveContext NONE = new LiveContext(null, null, null, 1.0, List.of(), Map.of(), 0);

        public LiveContext {
            participants = participants == null ? List.of() : List.copyOf(participants);
            spiritStacks = spiritStacks == null ? Map.of() : Map.copyOf(spiritStacks);
        }

        public LiveContext(ParticipantSnapshot actor, ParticipantSnapshot target, CombatConfig config, double potency) {
            this(actor, target, config, potency, List.of(), Map.of(), 0);
        }

        public static LiveContext outsideCombat(double potency, Map<SpiritCategory, Integer> spiritStacks) {
            return new LiveContext(null, null, null, potency, List.of(), spiritStacks, 0);
        }
    }

    public Description describe(Ability ability, LiveContext live) {
        return describe(ability, live, false);
    }

    public Description describe(Ability ability, LiveContext live, boolean expanded) {
        LiveContext context = expanded || live == null ? LiveContext.NONE : live;
        List<String> lines = new ArrayList<>();
        Set<String> keywords = new LinkedHashSet<>();
        for (EffectInvocation effect : ability.effects()) {
            if (expanded && effect.hybridLingering() != null) {
                HybridLingeringDefinition hybrid = effect.hybridLingering();
                String header = describeHybridHeader(hybrid);
                if (effect.hasBonusConditions()) {
                    header = text.f("effect.bonusWithCondition",
                        "condition", describeConditionGroup(effect.bonusConditions(), keywords),
                        "effect", header);
                }
                lines.add(header);
                for (HybridChildEffect child : hybrid.effects()) {
                    lines.add(describeHybridChild(child, keywords));
                }
                continue;
            }
            String line = describeEffect(effect.effectId(), effect.params(), context, expanded, keywords);
            if (effect.hasBonusConditions()) {
                line = expanded
                    ? text.f("effect.bonusWithCondition",
                        "condition", describeConditionGroup(effect.bonusConditions(), keywords),
                        "effect", line)
                    : text.t("effect.bonusPrefix") + " " + line;
            }
            lines.add(line);
        }
        for (UseCondition condition : ability.useConditions()) {
            lines.add(text.t("ability.use." + condition.jsonKey()));
        }
        return new Description(
            text.abilityName(ability.id()),
            costText(ability.cost()),
            targetingText(ability.targetingRules()),
            List.copyOf(lines),
            Set.copyOf(keywords)
        );
    }

    public String costText(List<QiCostTerm> cost) {
        if (cost.isEmpty()) {
            return text.t("cost.free");
        }
        List<String> parts = new ArrayList<>();
        Map<Element, Integer> fixed = new TreeMap<>((a, b) ->
            QiPaymentPlanner.DISPLAY_ORDER.indexOf(a) - QiPaymentPlanner.DISPLAY_ORDER.indexOf(b));
        for (QiCostTerm term : cost) {
            if (term instanceof ElementCost elementCost) {
                fixed.merge(elementCost.element(), elementCost.amount(), Integer::sum);
            }
        }
        fixed.forEach((element, amount) -> parts.add(text.element(element) + " ×" + amount));
        for (QiCostTerm term : cost) {
            if (term instanceof SingleElementCost single) {
                parts.add(text.t("cost.oneElement") + " ×" + single.amount());
            } else if (term instanceof AnyCost any) {
                parts.add(text.t("cost.any") + " ×" + any.amount());
            }
        }
        return String.join(" + ", parts);
    }

    public String targetingText(Set<TargetingRule> rules) {
        List<String> parts = new ArrayList<>();
        for (TargetingRule rule : TargetingRule.values()) {
            if (rules.contains(rule)) {
                parts.add(text.t("target." + rule.name().toLowerCase(Locale.ROOT)));
            }
        }
        return String.join(" / ", parts);
    }

    private String describeEffect(
        String id,
        Map<String, Object> params,
        LiveContext live,
        boolean expanded,
        Set<String> keywords
    ) {
        if (EngineContracts.HYBRID_LINGERING_EFFECT_ID.equals(id)) {
            return text.t("effect.hybrid_lingering");
        }
        if ("scaled_effect".equals(id)) {
            return describeScaledEffect(params, live, expanded, keywords);
        }
        return switch (id) {
            case "attack" -> {
                double base = number(params.get("amount"));
                int value;
                if (expanded) {
                    value = (int) Math.floor(base);
                } else if (live.actor() != null && live.config() != null) {
                    value = AttackEstimator.estimate(base, live.potency(), live.actor(), live.target(), live.config());
                } else {
                    value = (int) Math.max(0, Math.floor(base * live.potency()));
                }
                yield text.f("effect.attack", "amount", value);
            }
            case "defend", "effect_damage" -> {
                double base = number(params.getOrDefault("amount", 0));
                int value = expanded
                    ? (int) Math.floor(base)
                    : (int) Math.max(0, Math.floor(base * live.potency()));
                yield text.f("effect." + id, "amount", value);
            }
            case "direct_hp", "draw_qi", "modify_max_hp", "permanent_max_hp", "remove_block" ->
                text.f("effect." + id, "amount", (int) Math.floor(number(params.getOrDefault("amount", 0))));
            case "gain_qi" -> text.f("effect.gain_qi",
                "amount", (int) number(params.get("amount")),
                "element", elementName(params.get("element")));
            case "lose_qi" -> isRandomLoseQi(params)
                ? text.f("effect.lose_qi_random", "amount", (int) number(params.get("amount")))
                : text.f("effect.lose_qi",
                    "amount", (int) number(params.get("amount")),
                    "element", elementName(params.get("element")));
            case "apply_status", "remove_status" -> {
                String status = String.valueOf(params.get("statusId"));
                keywords.add(status);
                yield text.f("effect." + id, "stacks", (int) number(params.getOrDefault("stacks", 1)),
                    "status", text.keywordName(status));
            }
            case "apply_lingering", "remove_lingering" -> {
                String lingering = String.valueOf(params.get("lingeringId"));
                keywords.add(lingering);
                yield text.f("effect." + id, "stacks", (int) number(params.getOrDefault("stacks", 1)),
                    "effect", text.keywordName(lingering));
            }
            default -> {
                if (isKeyword(id)) {
                    keywords.add(id);
                    yield text.f("effect.apply_lingering", "stacks", (int) number(params.getOrDefault("amount",
                        params.getOrDefault("stacks", 1))), "effect", text.keywordName(id));
                }
                yield genericLine(id, params);
            }
        };
    }

    private String describeScaledEffect(
        Map<String, Object> params,
        LiveContext live,
        boolean expanded,
        Set<String> keywords
    ) {
        String targetEffect = stringParam(params, "effect").toLowerCase(Locale.ROOT);
        String source = stringParam(params, "source").toUpperCase(Locale.ROOT);
        String metric = stringParam(params, "metric").toUpperCase(Locale.ROOT);
        collectScaledKeywords(params, keywords);
        if (expanded) {
            return describeScaledOriginal(targetEffect, source, metric, params);
        }
        Double measured = measureSourceMetric(params, source, metric, live);
        Integer repeats = resolveScaledRepeats(params, live);
        if (measured == null || repeats == null) {
            return describeScaledOriginal(targetEffect, source, metric, params);
        }
        double scale = scaledFactor(params);
        double base = params.containsKey("base") ? number(params.get("base")) : 0.0;
        double raw = base + measured * scale;
        if (params.containsKey("cap")) {
            raw = Math.min(raw, number(params.get("cap")));
        }
        String line = describeConcreteScaledEffect(targetEffect, raw, params, live, keywords);
        return repeats > 1 ? text.f("effect.repeatTimes", "effect", line, "count", repeats) : line;
    }

    private void collectScaledKeywords(Map<String, Object> params, Set<String> keywords) {
        for (String key : List.of("statusId", "metricStatusId", "lingeringId", "metricLingeringId")) {
            Object raw = params.get(key);
            if (raw != null) {
                String id = String.valueOf(raw);
                if (isKeyword(id)) {
                    keywords.add(id);
                }
            }
        }
    }

    private String describeConcreteScaledEffect(
        String targetEffect,
        double raw,
        Map<String, Object> params,
        LiveContext live,
        Set<String> keywords
    ) {
        return switch (targetEffect) {
            case "attack" -> {
                double baseDamage = Math.max(0.0, raw);
                int value = (live.actor() != null && live.config() != null)
                    ? AttackEstimator.estimate(baseDamage, live.potency(), live.actor(), live.target(), live.config())
                    : (int) Math.max(0, Math.floor(baseDamage * live.potency()));
                yield text.f("effect.attack", "amount", value);
            }
            case "defend", "effect_damage" -> {
                int value = (int) Math.max(0, Math.floor(Math.max(0.0, raw) * live.potency()));
                yield text.f("effect." + targetEffect, "amount", value);
            }
            case "direct_hp", "modify_max_hp" ->
                text.f("effect." + targetEffect, "amount", (int) Math.round(raw));
            case "permanent_max_hp", "remove_block", "draw_qi" ->
                text.f("effect." + targetEffect, "amount", Math.max(0, (int) Math.round(raw)));
            case "gain_qi" -> text.f("effect.gain_qi",
                "amount", Math.max(0, (int) Math.round(raw)),
                "element", elementName(params.get("element")));
            case "lose_qi" -> isRandomLoseQi(params)
                ? text.f("effect.lose_qi_random", "amount", Math.max(0, (int) Math.round(raw)))
                : text.f("effect.lose_qi",
                    "amount", Math.max(0, (int) Math.round(raw)),
                    "element", elementName(params.get("element")));
            case "apply_status", "remove_status" -> {
                String status = String.valueOf(params.get("statusId"));
                keywords.add(status);
                yield text.f("effect." + targetEffect,
                    "stacks", Math.max(0, (int) Math.round(raw)),
                    "status", text.keywordName(status));
            }
            case "apply_lingering", "remove_lingering" -> {
                String lingering = String.valueOf(params.get("lingeringId"));
                keywords.add(lingering);
                yield text.f("effect." + targetEffect,
                    "stacks", Math.max(0, (int) Math.round(raw)),
                    "effect", text.keywordName(lingering));
            }
            default -> genericLine("scaled_effect", params);
        };
    }

    private String describeScaledOriginal(String targetEffect, String source, String metric, Map<String, Object> params) {
        String effectLabel = switch (targetEffect) {
            case "gain_qi" -> text.f("scaled.effect.gain_qi", "element", elementName(params.get("element")));
            case "lose_qi" -> isRandomLoseQi(params)
                ? text.t("scaled.effect.lose_qi_random")
                : text.f("scaled.effect.lose_qi", "element", elementName(params.get("element")));
            case "apply_status", "remove_status" -> text.f("scaled.effect." + targetEffect,
                "status", text.keywordName(String.valueOf(params.get("statusId"))));
            case "apply_lingering", "remove_lingering" -> text.f("scaled.effect." + targetEffect,
                "effect", text.keywordName(String.valueOf(params.get("lingeringId"))));
            default -> {
                String key = "scaled.effect." + targetEffect;
                yield text.has(key) ? text.t(key) : text.keywordName(targetEffect);
            }
        };
        String sourceKey = "scaled.source." + source.toLowerCase(Locale.ROOT);
        String sourceLabel = text.has(sourceKey) ? text.t(sourceKey) : source;
        String metricLabel = describeMetric(metric, params);
        String percentText = formatNumber(scaledFactor(params) * 100.0);

        StringBuilder extra = new StringBuilder();
        if (params.containsKey("cap")) {
            extra.append(text.f("effect.scaled.cap", "cap", formatNumber(number(params.get("cap")))));
        }
        if (Boolean.TRUE.equals(params.get("consumeMetric"))) {
            extra.append(text.f("effect.scaled.consume", "metric", metricLabel));
        }
        if (params.get("repeatMetric") != null) {
            String repeatMetric = String.valueOf(params.get("repeatMetric")).trim().toUpperCase(Locale.ROOT);
            double repeatMult = params.containsKey("repeatMultiplier") ? number(params.get("repeatMultiplier")) : 1.0;
            extra.append(text.f("effect.scaled.repeat",
                "mult", formatNumber(repeatMult),
                "metric", describeMetric(repeatMetric, params)));
        }

        if (params.containsKey("base") && number(params.get("base")) != 0.0) {
            return text.f("effect.scaled.withBase",
                "effect", effectLabel,
                "base", formatNumber(number(params.get("base"))),
                "percent", percentText,
                "source", sourceLabel,
                "metric", metricLabel,
                "extra", extra.toString());
        }
        return text.f("effect.scaled.noBase",
            "effect", effectLabel,
            "percent", percentText,
            "source", sourceLabel,
            "metric", metricLabel,
            "extra", extra.toString());
    }

    private String describeMetric(String metric, Map<String, Object> params) {
        return switch (metric) {
            case "ONE" -> "1";
            case "ELEMENT_QI" -> {
                Object elem = params.get("metricElement") != null ? params.get("metricElement") : params.get("element");
                yield text.f("scaled.metric.element_qi", "element", elementName(elem));
            }
            case "STATUS_STACKS" -> {
                Object status = params.get("metricStatusId") != null ? params.get("metricStatusId") : params.get("statusId");
                yield text.f("scaled.metric.status_stacks", "status", text.keywordName(String.valueOf(status)));
            }
            case "LINGERING_STACKS" -> {
                Object lingering = params.get("metricLingeringId") != null
                    ? params.get("metricLingeringId")
                    : params.get("lingeringId");
                yield text.f("scaled.metric.lingering_stacks", "effect", text.keywordName(String.valueOf(lingering)));
            }
            default -> {
                String key = "scaled.metric." + metric.toLowerCase(Locale.ROOT);
                yield text.has(key) ? text.t(key) : metric;
            }
        };
    }

    private static double scaledFactor(Map<String, Object> params) {
        boolean hasPercent = params.containsKey("percent");
        boolean hasMultiplier = params.containsKey("multiplier");
        if (hasPercent && hasMultiplier) {
            return (number(params.get("percent")) / 100.0) * number(params.get("multiplier"));
        }
        if (hasPercent) {
            return number(params.get("percent")) / 100.0;
        }
        if (hasMultiplier) {
            return number(params.get("multiplier"));
        }
        return 1.0;
    }

    private static Integer resolveScaledRepeats(Map<String, Object> params, LiveContext live) {
        Object repeatObj = params.get("repeatMetric");
        if (repeatObj == null) {
            return 1;
        }
        String repeatMetric = String.valueOf(repeatObj).trim().toUpperCase(Locale.ROOT);
        Double val = measureSourceMetric(params, "SELF", repeatMetric, live);
        if (val == null) {
            return null;
        }
        double mult = params.containsKey("repeatMultiplier") ? number(params.get("repeatMultiplier")) : 1.0;
        return Math.max(0, (int) Math.floor(val * mult));
    }

    private static Double measureSourceMetric(
        Map<String, Object> params,
        String source,
        String metric,
        LiveContext live
    ) {
        if ("ONE".equals(metric)) {
            return 1.0;
        }
        if ("EVENT_AMOUNT".equals(metric)) {
            return null;
        }
        if ("MAX_ENEMY_HP_LOSS".equals(metric)) {
            return live.actor() == null ? null : (double) live.maxSingleEnemyHpLoss();
        }
        if ("SELF".equals(source)) {
            if ("SUBLIMITY".equals(metric) || "ADAMANCE".equals(metric) || "TRANSCENDANCE".equals(metric)) {
                SpiritCategory category = SpiritCategory.valueOf(metric);
                return (double) live.spiritStacks().getOrDefault(category, 0);
            }
            return live.actor() == null ? null : measureParticipantMetric(params, live.actor(), metric, live);
        }
        if ("TARGET".equals(source)) {
            return live.target() == null ? null : measureParticipantMetric(params, live.target(), metric, live);
        }
        if ("ALL_ENEMIES".equals(source) || "ALL_ALLIES".equals(source)) {
            if (live.participants().isEmpty() || live.actor() == null) {
                return null;
            }
            CombatSide actorSide = live.actor().side();
            double sum = 0.0;
            for (ParticipantSnapshot participant : live.participants()) {
                if (!participant.alive()) {
                    continue;
                }
                boolean matches = "ALL_ENEMIES".equals(source)
                    ? participant.side() != actorSide
                    : participant.side() == actorSide;
                if (matches) {
                    Double value = measureParticipantMetric(params, participant, metric, live);
                    if (value == null) {
                        return null;
                    }
                    sum += value;
                }
            }
            return sum;
        }
        return null;
    }

    private static Double measureParticipantMetric(
        Map<String, Object> params,
        ParticipantSnapshot participant,
        String metric,
        LiveContext live
    ) {
        return switch (metric) {
            case "ONE" -> 1.0;
            case "BLOCK" -> (double) participant.block();
            case "CURRENT_HP" -> (double) participant.currentHp();
            case "MAX_HP" -> (double) participant.maxHp();
            case "MISSING_HP" -> (double) Math.max(0, participant.maxHp() - participant.currentHp());
            case "CURRENT_HP_DIFF" -> live.actor() == null ? null
                : (double) Math.abs(live.actor().currentHp() - participant.currentHp());
            case "MAX_HP_DIFF" -> live.actor() == null ? null
                : (double) Math.abs(live.actor().maxHp() - participant.maxHp());
            case "SUBLIMITY", "ADAMANCE", "TRANSCENDANCE" -> participant.player()
                ? (double) live.spiritStacks().getOrDefault(SpiritCategory.valueOf(metric), 0)
                : 0.0;
            case "TOTAL_QI" -> (double) participant.qiPool().values().stream().mapToInt(Integer::intValue).sum();
            case "ELEMENT_QI" -> {
                Object raw = params.get("metricElement") != null ? params.get("metricElement") : params.get("element");
                if (raw == null) {
                    yield null;
                }
                try {
                    Element element = Element.valueOf(String.valueOf(raw).trim().toUpperCase(Locale.ROOT));
                    yield (double) participant.qiPool().getOrDefault(element, 0);
                } catch (IllegalArgumentException exception) {
                    yield null;
                }
            }
            case "STATUS_STACKS" -> {
                Object raw = params.get("metricStatusId") != null ? params.get("metricStatusId") : params.get("statusId");
                yield raw == null ? null : (double) AttackEstimator.statusStacks(participant, String.valueOf(raw));
            }
            case "POSITIVE_STATUS_TYPES" -> (double) participant.statuses().stream()
                .filter(s -> s.polarity() == StatusPolarity.POSITIVE && s.stacks() > 0).count();
            case "NEGATIVE_STATUS_TYPES" -> (double) participant.statuses().stream()
                .filter(s -> s.polarity() == StatusPolarity.NEGATIVE && s.stacks() > 0).count();
            case "POSITIVE_STATUS_STACKS" -> (double) participant.statuses().stream()
                .filter(s -> s.polarity() == StatusPolarity.POSITIVE && s.stacks() > 0)
                .mapToInt(s -> s.stacks()).sum();
            case "NEGATIVE_STATUS_STACKS" -> (double) participant.statuses().stream()
                .filter(s -> s.polarity() == StatusPolarity.NEGATIVE && s.stacks() > 0)
                .mapToInt(s -> s.stacks()).sum();
            case "LINGERING_STACKS" -> {
                Object raw = params.get("metricLingeringId") != null
                    ? params.get("metricLingeringId")
                    : params.get("lingeringId");
                yield raw == null ? null : (double) AttackEstimator.lingeringStacks(participant, String.valueOf(raw));
            }
            default -> null;
        };
    }

    private static boolean isRandomLoseQi(Map<String, Object> params) {
        String raw = stringParam(params, "element");
        return raw.isEmpty() || "random".equalsIgnoreCase(raw);
    }

    private static String stringParam(Map<String, Object> params, String key) {
        Object value = params.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String formatNumber(double value) {
        return value == Math.floor(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    private String describeHybridHeader(HybridLingeringDefinition hybrid) {
        String trigger = describeHybridEvent(hybrid.triggerEvent());
        String scaling = text.t("hybrid.scaling." + hybrid.scaling().name().toLowerCase(Locale.ROOT));
        String decay = describeHybridStackLoss(hybrid.stackLoss());
        return text.f("hybrid.header",
            "stacks", hybrid.stacks(),
            "trigger", trigger,
            "scaling", scaling,
            "decay", decay);
    }

    private String describeHybridChild(HybridChildEffect child, Set<String> keywords) {
        String childEffect = describeEffect(child.effectId(), child.params(), LiveContext.NONE, true, keywords);
        if (child.bonusConditions() != null && !child.bonusConditions().isEmpty()) {
            childEffect = text.f("effect.bonusWithCondition",
                "condition", describeConditionGroup(child.bonusConditions(), keywords),
                "effect", childEffect);
        }
        if (child.targeting() != HybridChildTargeting.SELF) {
            String target = text.t("hybrid.target." + child.targeting().name().toLowerCase(Locale.ROOT));
            return text.f("hybrid.childWithTarget", "effect", childEffect, "target", target);
        }
        return text.f("hybrid.child", "effect", childEffect);
    }

    private String describeHybridStackLoss(HybridStackLossRule rule) {
        return switch (rule.kind()) {
            case NONE -> text.t("hybrid.loss.none");
            case ON_TRIGGER -> rule.removeAll()
                ? text.t("hybrid.loss.on_trigger.all")
                : text.f("hybrid.loss.on_trigger.amount", "amount", rule.amount());
            case TURN_START -> rule.removeAll()
                ? text.t("hybrid.loss.turn_start.all")
                : text.f("hybrid.loss.turn_start.amount", "amount", rule.amount());
            case TURN_END -> rule.removeAll()
                ? text.t("hybrid.loss.turn_end.all")
                : text.f("hybrid.loss.turn_end.amount", "amount", rule.amount());
            case ON_EVENT -> {
                String event = describeHybridEvent(rule.event());
                yield rule.removeAll()
                    ? text.f("hybrid.loss.on_event.all", "event", event)
                    : text.f("hybrid.loss.on_event.amount", "amount", rule.amount(), "event", event);
            }
        };
    }

    private String describeHybridEvent(String event) {
        String key = "hybrid.event." + event.trim().toLowerCase(Locale.ROOT);
        return text.has(key) ? text.t(key) : event;
    }

    private String describeConditionGroup(BonusConditionGroup group, Set<String> keywords) {
        String joiner = group.combinator() == ConditionCombinator.AND
            ? text.t("condition.join.and")
            : text.t("condition.join.or");
        List<String> parts = new ArrayList<>();
        for (BonusCondition condition : group.conditions()) {
            parts.add(describeCondition(condition, keywords));
        }
        return String.join(joiner, parts);
    }

    private String describeCondition(BonusCondition condition, Set<String> keywords) {
        if (condition instanceof PreviousAbilityCondition previous) {
            return switch (previous.conditionType()) {
                case ID_EQUALS -> text.f("condition.id_equals", "value", abilityReference(previous.value()));
                case ID_NOT_EQUALS -> text.f("condition.id_not_equals", "value", abilityReference(previous.value()));
                case ID_CONTAINS -> text.f("condition.id_contains", "value", substringReference(previous.value()));
                case ID_NOT_CONTAINS -> text.f("condition.id_not_contains", "value", substringReference(previous.value()));
            };
        }
        if (condition instanceof AbilityElementCondition elementCondition) {
            return text.f("condition.ability_element_is", "element", text.element(elementCondition.element()));
        }
        if (condition instanceof HealedThisTurnCondition healed) {
            return text.f("condition.healed_this_turn_at_least", "amount", healed.amount());
        }
        if (condition instanceof TargetNegativeStatusTypesCondition negative) {
            return text.f("condition.target_has_negative_status", "minTypes", negative.minTypes());
        }
        if (condition instanceof ParticipantHasStatusCondition status) {
            if (isKeyword(status.statusId())) {
                keywords.add(status.statusId());
            }
            return text.f(status.checkTarget() ? "condition.target_has_status" : "condition.self_has_status",
                "stacks", status.minStacks(),
                "status", text.keywordName(status.statusId()));
        }
        if (condition instanceof SelfHasLingeringCondition lingering) {
            if (isKeyword(lingering.lingeringId())) {
                keywords.add(lingering.lingeringId());
            }
            return text.f("condition.self_has_lingering",
                "stacks", lingering.minStacks(),
                "effect", text.keywordName(lingering.lingeringId()));
        }
        if (condition instanceof SelfMoreBlockThanTargetCondition) {
            return text.t("condition.self_has_more_block_than_target");
        }
        if (condition instanceof ParticipantHpPercentCondition hp) {
            String key = hp.checkTarget()
                ? (hp.above() ? "condition.target_hp_percent_above" : "condition.target_hp_percent_below")
                : (hp.above() ? "condition.self_hp_percent_above" : "condition.self_hp_percent_below");
            return text.f(key, "percent", formatPercent(hp.percent()));
        }
        return condition.type();
    }

    private String abilityReference(String abilityId) {
        String key = Localization.abilityNameKey(abilityId);
        return text.has(key) ? text.t(key) : abilityId;
    }

    private String substringReference(String raw) {
        String elementKey = "element." + raw.toLowerCase(Locale.ROOT);
        return text.has(elementKey) ? text.t(elementKey) : raw;
    }

    private static String formatPercent(double percent) {
        return percent == Math.floor(percent) ? String.valueOf((int) percent) : String.valueOf(percent);
    }

    private boolean isKeyword(String id) {
        return !text.keywordDescription(id).isEmpty();
    }

    private String genericLine(String id, Map<String, Object> params) {
        StringBuilder builder = new StringBuilder(text.keywordName(id));
        if (!params.isEmpty()) {
            builder.append(" (");
            List<String> parts = new ArrayList<>();
            new TreeMap<>(params).forEach((key, value) -> parts.add(key + ": " + value));
            builder.append(String.join(", ", parts)).append(')');
        }
        return builder.toString();
    }

    private String elementName(Object raw) {
        try {
            return text.element(Element.valueOf(String.valueOf(raw).toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException exception) {
            return String.valueOf(raw);
        }
    }

    private static double number(Object raw) {
        if (raw instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(raw));
        } catch (NumberFormatException exception) {
            return 0.0;
        }
    }
}

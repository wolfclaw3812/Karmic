package karmic.desktop.screens;

import karmic.desktop.ui.UiText;
import karmic.engine.EngineContracts.NonAbilityReward;
import karmic.meta.CompletedRunRecord;
import karmic.run.RunEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Formats a completed run's event timeline (falls back to node IDs for records saved before timelines existed). */
final class RunEventText {
    private RunEventText() {}

    static List<String> lines(BaseScreen screen, CompletedRunRecord record) {
        UiText text = screen.text();
        List<RunEvent> events;
        try {
            events = RunEvent.fromMaps(record.extraDetails().get("runEvents"), "runEvents");
        } catch (RuntimeException exception) {
            events = List.of();
        }
        List<String> lines = new ArrayList<>();
        if (events.isEmpty()) {
            for (String nodeId : record.nodesEntered()) {
                lines.add(text.f("history.event.nodeId", "node", nodeId));
            }
            return lines;
        }
        for (RunEvent event : events) {
            String prefix = text.floorName(event.floor()) + " · ";
            lines.add(prefix + switch (event.type()) {
                case NODE_ENTERED -> text.f("history.event.node", "category", event.nodeCategory() == null
                    ? event.nodeId()
                    : text.t("node." + event.nodeCategory().toLowerCase(Locale.ROOT)));
                case ABILITY_GAINED -> event.replacedAbilityId() == null
                    ? text.f("history.event.gained", "name", rewardName(screen, event.rewardId()))
                    : text.f("history.event.gainedReplacing", "name", rewardName(screen, event.rewardId()),
                        "old", rewardName(screen, event.replacedAbilityId()));
                case REWARD_CLAIMED -> text.f("history.event.claimed", "name", rewardName(screen, event.rewardId()));
                case REWARDS_DECLINED -> {
                    List<String> names = new ArrayList<>();
                    event.rewardIds().forEach(id -> names.add(rewardName(screen, id)));
                    yield text.f("history.event.declined", "names", String.join(", ", names));
                }
                case BREAKTHROUGH -> text.f("history.event.breakthrough", "realm", event.realm() == null ? 0 : event.realm());
            });
        }
        return lines;
    }

    static String rewardName(BaseScreen screen, String id) {
        if (id == null) {
            return "?";
        }
        if (screen.ctx.bootstrap().abilitiesById().containsKey(id)) {
            return screen.text().abilityName(id);
        }
        return screen.ctx.bootstrap().rewards().validEntries().stream()
            .filter(reward -> reward.id().equals(id))
            .map(NonAbilityReward::name)
            .findFirst()
            .orElse(id);
    }

    static int intDetail(CompletedRunRecord record, String key) {
        Object raw = record.extraDetails().get(key);
        return raw instanceof Number number ? number.intValue() : 0;
    }
}

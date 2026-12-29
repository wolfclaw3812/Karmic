package karmic.desktop.screens;

import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.ui.PlaceholderBox;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;
import karmic.engine.EngineContracts.Ability;
import karmic.meta.CompletedRunRecord;

import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

/**
 * Run history list (outcome, floor reached, date, end HP; favourites marked). Opening an entry overlays a detail
 * view with the event timeline, final deck, talents, and a favourite toggle (top right). Filters reserved bottom-left.
 */
public final class HistoryScreen extends BaseScreen {
    public HistoryScreen(KarmicDesktopApp app) {
        super(app);
    }

    @Override
    protected void onEscape() {
        app.showTitle();
    }

    @Override
    protected void build() {
        Table top = new Table(kit.skin());
        top.setBounds(0, UiKit.HEIGHT - 90, UiKit.WIDTH, 90);
        top.pad(0, 30, 0, 30);
        top.add(kit.button(t("ui.back"), app::showTitle)).width(180).height(60);
        top.add(kit.label(t("history.title"), "large")).expandX();
        stage.addActor(top);

        List<CompletedRunRecord> runs = new ArrayList<>(ctx.history().allCompletedRuns());
        runs.sort(Comparator.comparingLong(CompletedRunRecord::completedAtEpochMillis).reversed());
        Table list = new Table(kit.skin());
        list.top().left().defaults().pad(4);
        list.add(kit.label(t("history.col.favorite"), "small-muted")).width(80);
        list.add(kit.label(t("history.col.outcome"), "small-muted")).width(260).left();
        list.add(kit.label(t("history.col.floor"), "small-muted")).width(240).left();
        list.add(kit.label(t("history.col.date"), "small-muted")).width(480).left();
        list.add(kit.label(t("history.col.hp"), "small-muted")).width(240).left().row();
        if (runs.isEmpty()) {
            list.add(kit.label(t("history.empty"), "body-muted")).colspan(5).left().padTop(20);
        }
        DateFormat format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, text().locale());
        for (CompletedRunRecord record : runs) {
            Table row = new Table(kit.skin());
            row.setBackground(ui().box(UiSkin.BOX, null, 0));
            row.add(kit.label(record.favorited() ? "★" : "", "body-dark")).width(80);
            row.add(kit.label(t("outcome." + record.outcome().name().toLowerCase()), "body-dark")).width(260).left();
            row.add(kit.label(text().floorName(Math.max(1, RunEventText.intDetail(record, "finalFloor"))), "body-dark"))
                .width(240).left();
            row.add(kit.label(format.format(new Date(record.completedAtEpochMillis()))
                .replace('\u202F', ' ').replace('\u00A0', ' '), "body-dark")).width(480).left();
            row.add(kit.label(record.finalHp() + " / " + record.maxHp(), "body-dark")).width(240).left();
            UiKit.onClick(row, () -> openDetail(record));
            list.add(row).colspan(5).height(64).left().row();
        }
        ScrollPane scroll = new ScrollPane(list, kit.skin());
        scroll.setFadeScrollBars(false);
        scroll.setBounds(60, 140, 1800, 820);
        stage.addActor(scroll);

        PlaceholderBox filters = kit.box(t("history.filters")).fill(UiSkin.PANEL_LIGHT);
        filters.label().setStyle(kit.skin().get("small-muted", com.badlogic.gdx.scenes.scene2d.ui.Label.LabelStyle.class));
        filters.setBounds(30, 30, 420, 80);
        stage.addActor(filters);
    }

    void openDetail(CompletedRunRecord record) {
        Table panel = kit.panel();
        UiKit.Modal[] modal = new UiKit.Modal[1];
        Table header = new Table();
        header.add(kit.label(t("outcome." + record.outcome().name().toLowerCase()), "large")).left().expandX();
        TextButton favorite = kit.button(record.favorited() ? t("history.unfavorite") : t("history.favorite"), () -> {
            try {
                ctx.setFavorite(record.runId(), !record.favorited());
            } catch (IOException exception) {
                reportError("Save failed", exception);
                return;
            }
            rebuild();
            ctx.history().findById(record.runId()).ifPresent(this::openDetail);
        });
        header.add(favorite).width(260).height(60);
        panel.add(header).width(1600).row();
        panel.add(kit.label(text().f("history.detailSummary",
            "floor", text().floorName(Math.max(1, RunEventText.intDetail(record, "finalFloor"))),
            "hp", record.finalHp() + " / " + record.maxHp(),
            "seed", Long.toString(record.seed())), "small-muted")).left().padTop(6).row();

        Table body = new Table();
        Table timeline = new Table();
        timeline.top().left().defaults().left().width(760);
        timeline.add(kit.label(t("history.timeline"), "body")).padBottom(8).row();
        for (String line : RunEventText.lines(this, record)) {
            timeline.add(kit.wrapped(line, "small")).padTop(2).row();
        }
        ScrollPane timelineScroll = new ScrollPane(timeline, kit.skin());
        timelineScroll.setFadeScrollBars(false);
        body.add(timelineScroll).width(800).height(640).top().padRight(30);

        Table deck = new Table();
        deck.top().left();
        deck.add(kit.label(t("history.finalDeck"), "body")).left().colspan(4).padBottom(8).row();
        int index = 0;
        for (String abilityId : record.abilities()) {
            Ability ability = ctx.bootstrap().abilitiesById().get(abilityId);
            PlaceholderBox tile = ability != null
                ? AbilityViews.tile(this, ability, null, false)
                : kit.box(abilityId);
            deck.add(tile).size(170, 110).pad(5);
            if (++index % 4 == 0) {
                deck.row();
            }
        }
        deck.row();
        deck.add(kit.label(t("info.talents"), "body")).left().colspan(4).padTop(20).padBottom(8).row();
        for (String talentId : record.talents()) {
            PlaceholderBox box = kit.box(text().talentName(talentId)).fill(RunHud.rarityColor(RunHud.findTalent(this, talentId)));
            kit.tip(box, () -> RunHud.talentTip(this, talentId));
            deck.add(box).size(170, 64).pad(5);
        }
        body.add(deck).top().width(760);
        panel.add(body).padTop(16).row();
        panel.add(kit.button(t("ui.close"), () -> modal[0].close())).right().width(200).height(60).padTop(12);
        modal[0] = kit.modal(panel, true, true, null);
    }
}

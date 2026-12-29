package karmic.desktop.screens;

import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.ui.PlaceholderBox;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;
import karmic.engine.EngineContracts.Ability;
import karmic.meta.CompletedRunRecord;

/**
 * Run end summary: outcome (large), floors reached, Karma (= Destiny) earned, talents left above the bottom bar,
 * abilities in the bottom bar, and Return to Title centred above the bottom bar.
 */
public final class RunSummaryScreen extends BaseScreen {
    private final CompletedRunRecord record;

    public RunSummaryScreen(KarmicDesktopApp app, CompletedRunRecord record) {
        super(app);
        this.record = record;
    }

    @Override
    protected void onEscape() {
        app.showTitle();
    }

    @Override
    protected void build() {
        Table center = new Table(kit.skin());
        center.setBounds(0, 560, UiKit.WIDTH, 420);
        center.add(UiKit.centered(kit.label(t("outcome." + record.outcome().name().toLowerCase()), "title"))).row();
        center.add(kit.label(text().f("summary.floor", "floor",
            text().floorName(Math.max(1, RunEventText.intDetail(record, "finalFloor")))), "large")).padTop(30).row();
        int karma = RunEventText.intDetail(record, "karmaEarnedInRun");
        center.add(kit.label(text().f("summary.karma", "karma", karma, "destiny", karma), "large")).padTop(12).row();
        stage.addActor(center);

        Table talents = new Table(kit.skin());
        talents.setBounds(40, 260, 700, 200);
        talents.left().bottom();
        talents.add(kit.label(t("info.talents"), "body")).left().colspan(3).padBottom(8).row();
        for (String talentId : record.talents()) {
            PlaceholderBox box = kit.box(text().talentName(talentId)).fill(RunHud.rarityColor(RunHud.findTalent(this, talentId)));
            kit.tip(box, () -> RunHud.talentTip(this, talentId));
            talents.add(box).size(210, 70).padRight(10);
        }
        stage.addActor(talents);

        TextButton back = kit.button(t("summary.returnToTitle"), app::showTitle);
        back.setBounds(UiKit.WIDTH / 2f - 180, 270, 360, 80);
        stage.addActor(back);

        Table bar = new Table(kit.skin());
        bar.setBackground(ui().box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 2));
        bar.setBounds(0, 0, UiKit.WIDTH, 240);
        bar.left().pad(20);
        for (String abilityId : record.abilities()) {
            Ability ability = ctx.bootstrap().abilitiesById().get(abilityId);
            PlaceholderBox tile = ability != null ? AbilityViews.tile(this, ability, null, true) : kit.box(abilityId);
            bar.add(tile).size(160, 150).padRight(12);
        }
        stage.addActor(bar);
    }
}

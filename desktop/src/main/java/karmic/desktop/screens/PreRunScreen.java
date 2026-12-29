package karmic.desktop.screens;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.game.QiPaymentPlanner;
import karmic.desktop.ui.PlaceholderBox;
import karmic.desktop.ui.Tip;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Talent;
import karmic.meta.PreRunSetupSession;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * Pre-run setup on one screen: talents + reroll (left), Spirit Root pentagon radar + per-root locks + reroll
 * (right), Karma top-right, seed display/entry, and Begin Run (bottom centre, confirmed).
 */
public final class PreRunScreen extends BaseScreen {
    private static final float RADAR_CX = 1400f;
    private static final float RADAR_CY = 560f;
    private static final float RADAR_R = 260f;
    private static final int MAX_LOCKED_TALENTS = 2;
    private static final int MAX_LOCKED_ROOTS = 4;

    private PreRunSetupSession setup;
    private long seed;

    public PreRunScreen(KarmicDesktopApp app) {
        super(app);
    }

    @Override
    protected void onEscape() {
        app.showTitle();
    }

    @Override
    protected void build() {
        if (setup == null) {
            seed = new SecureRandom().nextLong() & Long.MAX_VALUE;
            setup = ctx.newPreRunSetup(seed);
        }
        Table top = new Table(kit.skin());
        top.setBounds(0, UiKit.HEIGHT - 90, UiKit.WIDTH, 90);
        top.pad(0, 30, 0, 30);
        top.add(kit.button(t("ui.back"), app::showTitle)).width(180).height(60);
        top.add(kit.label(t("prerun.title"), "large")).expandX();
        top.add(kit.label(text().f("prerun.karma", "amount", ctx.meta().karmaPoints()), "large"));
        stage.addActor(top);

        addTalents();
        addRoots();
        addSeedRow();

        TextButton begin = kit.button(t("prerun.begin"), () -> kit.confirm(t("prerun.beginConfirm"), this::begin));
        begin.setBounds(UiKit.WIDTH / 2f - 180, 24, 360, 84);
        stage.addActor(begin);
    }

    private void addTalents() {
        Table column = new Table(kit.skin());
        column.setBounds(60, 260, 760, 640);
        column.top().left();
        column.add(kit.label(t("prerun.talents"), "large")).left().colspan(2).padBottom(20).row();
        List<Talent> talents = setup.currentTalents();
        for (int i = 0; i < talents.size(); i++) {
            Talent talent = talents.get(i);
            int slot = i;
            boolean locked = setup.lockedTalentSlots().contains(slot);
            PlaceholderBox box = kit.box(text().talentName(talent.id()), "large-dark").fill(RunHud.rarityColor(talent));
            kit.tip(box, () -> RunHud.talentTip(this, talent.id()));
            column.add(box).size(560, 120).padBottom(16);
            boolean lockDisabled = !locked && setup.lockedTalentSlots().size() >= MAX_LOCKED_TALENTS;
            TextButton lock = kit.button(locked ? t("prerun.unlock") : t("prerun.lock"), "tab", () -> {
                if (locked) {
                    setup.unlockTalentSlot(slot);
                } else {
                    setup.lockTalentSlot(slot);
                }
                rebuild();
            });
            lock.setProgrammaticChangeEvents(false);
            lock.setChecked(locked);
            lock.setDisabled(lockDisabled);
            column.add(lock).size(140, 70).padLeft(16).padBottom(16).row();
        }
        TextButton reroll = kit.button(text().f("prerun.rerollTalents", "cost", setup.currentTalentRerollCost()), () -> {
            setup.rerollTalents();
            persistKarma();
        });
        reroll.setDisabled(!setup.canRerollTalents());
        column.add(reroll).size(560, 76).left().padTop(8);
        stage.addActor(column);
    }

    private void addRoots() {
        int max = ctx.bootstrap().variables().requireInt("max_spirit_root");
        List<float[]> segments = new ArrayList<>();
        List<Color> colors = new ArrayList<>();
        float[][] outer = new float[5][];
        float[][] values = new float[5][];
        for (int i = 0; i < 5; i++) {
            Element element = QiPaymentPlanner.DISPLAY_ORDER.get(i);
            float angle = 90f - i * 72f;
            float cos = MathUtils.cosDeg(angle);
            float sin = MathUtils.sinDeg(angle);
            outer[i] = new float[] {RADAR_CX + cos * RADAR_R, RADAR_CY + sin * RADAR_R};
            float ratio = max <= 0 ? 0 : Math.min(1f, setup.currentSpiritRoots().getOrDefault(element, 0) / (float) max);
            values[i] = new float[] {RADAR_CX + cos * RADAR_R * ratio, RADAR_CY + sin * RADAR_R * ratio};
        }
        for (int i = 0; i < 5; i++) {
            int next = (i + 1) % 5;
            segments.add(new float[] {outer[i][0], outer[i][1], outer[next][0], outer[next][1]});
            colors.add(UiSkin.DISABLED);
            segments.add(new float[] {RADAR_CX, RADAR_CY, outer[i][0], outer[i][1]});
            colors.add(UiSkin.PANEL_LIGHT);
            segments.add(new float[] {values[i][0], values[i][1], values[next][0], values[next][1]});
            colors.add(UiSkin.ACCENT);
        }
        stage.addActor(new MapView.EdgeLayer(ui().whiteRegion(), segments, colors, UiKit.WIDTH, UiKit.HEIGHT));

        Actor hoverArea = new Actor();
        hoverArea.setBounds(RADAR_CX - RADAR_R, RADAR_CY - RADAR_R, RADAR_R * 2, RADAR_R * 2);
        hoverArea.setTouchable(com.badlogic.gdx.scenes.scene2d.Touchable.enabled);
        kit.tip(hoverArea, this::rootsTip);
        stage.addActor(hoverArea);

        for (int i = 0; i < 5; i++) {
            Element element = QiPaymentPlanner.DISPLAY_ORDER.get(i);
            float angle = 90f - i * 72f;
            float lx = RADAR_CX + MathUtils.cosDeg(angle) * (RADAR_R + 80);
            float ly = RADAR_CY + MathUtils.sinDeg(angle) * (RADAR_R + 70);
            boolean locked = setup.lockedRoots().contains(element);
            boolean lockDisabled = !locked && setup.lockedRoots().size() >= MAX_LOCKED_ROOTS;
            TextButton lock = kit.button(text().element(element) + " " + (locked ? "■" : "□"), "tab", () -> {
                if (locked) {
                    setup.unlockRoot(element);
                } else {
                    setup.lockRoot(element);
                }
                rebuild();
            });
            lock.setProgrammaticChangeEvents(false);
            lock.setChecked(locked);
            lock.setDisabled(lockDisabled);
            lock.setBounds(lx - 70, ly - 26, 140, 52);
            stage.addActor(lock);
        }
        stage.addActor(positioned(kit.label(t("prerun.roots"), "large"), RADAR_CX - 140, RADAR_CY + RADAR_R + 120));

        TextButton reroll = kit.button(text().f("prerun.rerollRoots", "cost", setup.currentRootRerollCost()), () -> {
            setup.rerollRoots();
            persistKarma();
        });
        reroll.setDisabled(!setup.canRerollRoots());
        reroll.setBounds(RADAR_CX - 280, RADAR_CY - RADAR_R - 150, 560, 76);
        stage.addActor(reroll);
    }

    private Tip rootsTip() {
        List<String> lines = new ArrayList<>();
        for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
            lines.add(text().element(element) + ": " + setup.currentSpiritRoots().getOrDefault(element, 0));
        }
        return new Tip(t("prerun.roots"), lines, List.of());
    }

    private void addSeedRow() {
        Table row = new Table(kit.skin());
        row.setBounds(60, 130, 900, 70);
        row.left();
        row.add(kit.label(text().f("prerun.seed", "seed", Long.toString(seed)))).padRight(20);
        TextField field = new TextField("", kit.skin());
        field.setMessageText(t("prerun.customSeed"));
        row.add(field).width(300).height(56).padRight(12);
        row.add(kit.button(t("prerun.useSeed"), () -> {
            try {
                long custom = Long.parseLong(field.getText().trim());
                seed = custom;
                setup = ctx.newPreRunSetup(custom);
                rebuild();
            } catch (NumberFormatException exception) {
                kit.message(t("prerun.invalidSeed"));
            }
        })).width(200).height(56);
        stage.addActor(row);
    }

    private static Actor positioned(Actor actor, float x, float y) {
        actor.setPosition(x, y);
        return actor;
    }

    private void persistKarma() {
        try {
            ctx.saveProfile();
        } catch (IOException exception) {
            reportError("Save failed", exception);
        }
        rebuild();
    }

    private void begin() {
        try {
            ctx.startRun(setup);
            app.showRun();
        } catch (IOException | RuntimeException exception) {
            reportError("Could not start run", exception);
        }
    }
}

package karmic.desktop.screens;

import com.badlogic.gdx.scenes.scene2d.ui.Table;
import karmic.desktop.game.QiPaymentPlanner;
import karmic.desktop.ui.Tip;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Talent;
import karmic.run.RunSession;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Persistent run HUD top bar: Realm, HP, Info | gap | Floor number + name, Map, Settings (= Pause).
 */
final class RunHud {
    static final float TOP_BAR_HEIGHT = 64f;

    private RunHud() {}

    static void addTopBar(BaseScreen screen, RunSession run, Runnable onMap) {
        screen.stage.addActor(topBar(screen, run, run.currentHp(), run.maxHp(), onMap));
    }

    static Table topBar(BaseScreen screen, RunSession run, int hp, int maxHp, Runnable onMap) {
        UiKit kit = screen.kit;
        Table bar = new Table(kit.skin());
        bar.setBackground(kit.ui().fill(UiSkin.PANEL));
        bar.setBounds(0, UiKit.HEIGHT - TOP_BAR_HEIGHT, UiKit.WIDTH, TOP_BAR_HEIGHT);
        bar.pad(0, 20, 0, 20);
        bar.add(kit.label(screen.text().f("hud.realm", "realm", run.realm().level()))).padRight(36);
        bar.add(kit.label(screen.text().f("hud.hp", "hp", hp, "max", maxHp))).padRight(36);
        bar.add(kit.button(screen.t("hud.info"), "small", () -> openInfo(screen, run))).height(48).width(120);
        bar.add().expandX();
        int columns = run.currentFloorMap().columns().size() + 1;
        bar.add(kit.label(screen.text().floorName(run.currentFloor()) + "  ·  "
            + screen.text().f("hud.node", "node", run.currentColumn(), "total", columns))).padRight(28);
        bar.add(kit.button(screen.t("hud.map"), "small", onMap)).height(48).width(120).padRight(12);
        if (screen.ctx.settings().developerMode) {
            bar.add(kit.button(screen.t("dev.button"), "small", screen::openDevTools)).height(48).width(100).padRight(12);
        }
        bar.add(kit.button(screen.t("hud.settings"), "small", () -> PauseMenu.open(screen))).height(48).width(140);
        return bar;
    }

    static void openInfo(BaseScreen screen, RunSession run) {
        UiKit kit = screen.kit;
        Table panel = kit.panel();
        panel.defaults().left().padTop(6);
        panel.add(kit.label(screen.t("info.title"), "large")).colspan(2).row();
        panel.add(kit.label(screen.t("info.spiritRoots"))).width(300);
        List<String> roots = new ArrayList<>();
        for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
            roots.add(screen.text().element(element) + " " + run.spiritRoots().getOrDefault(element, 0));
        }
        panel.add(kit.label(String.join("   ", roots))).row();
        panel.add(kit.label(screen.t("info.talents"))).width(300).top();
        Table talents = new Table();
        for (String talentId : run.activeTalentIds()) {
            Talent talent = findTalent(screen, talentId);
            var box = kit.box(screen.text().talentName(talentId)).fill(rarityColor(talent));
            kit.tip(box, () -> talentTip(screen, talentId));
            talents.add(box).size(220, 64).padRight(8);
        }
        panel.add(talents).left().row();
        panel.add(kit.label(screen.t("info.karmaEarned"))).width(300);
        panel.add(kit.label(screen.text().f("info.karmaDestiny", "karma", run.karmaEarnedInRun(),
            "destiny", run.karmaEarnedInRun()))).row();
        panel.add(kit.label(screen.t("info.seed"))).width(300);
        panel.add(kit.label(Long.toString(run.seed()))).row();
        panel.add(kit.label(screen.t("info.speed"))).width(300);
        panel.add(kit.label(formatNumber(run.speed()))).row();
        UiKit.Modal[] modal = new UiKit.Modal[1];
        panel.add(kit.button(screen.t("ui.close"), () -> modal[0].close())).colspan(2).right().width(200).height(60)
            .padTop(20);
        modal[0] = kit.modal(panel, true, true, null);
    }

    static Talent findTalent(BaseScreen screen, String talentId) {
        return screen.ctx.bootstrap().talents().validEntries().stream()
            .filter(talent -> talent.id().equals(talentId))
            .findFirst()
            .orElse(null);
    }

    static Tip talentTip(BaseScreen screen, String talentId) {
        Talent talent = findTalent(screen, talentId);
        List<String> lines = new ArrayList<>();
        if (talent != null) {
            lines.add(screen.t("rarity." + talent.rarity().jsonKey()));
            if (talent.descriptionOverride() != null) {
                lines.add(talent.descriptionOverride());
            } else {
                talent.effects().forEach(effect -> lines.add(effect.effectId() + " " + effect.params()));
            }
        }
        return new Tip(screen.text().talentName(talentId), lines, List.of());
    }

    static com.badlogic.gdx.graphics.Color rarityColor(Talent talent) {
        if (talent == null) {
            return UiSkin.BOX;
        }
        return switch (talent.rarity()) {
            case COMMON -> com.badlogic.gdx.graphics.Color.valueOf("d0d0d0");
            case UNCOMMON -> com.badlogic.gdx.graphics.Color.valueOf("9be0a8");
            case RARE -> com.badlogic.gdx.graphics.Color.valueOf("9cc4f0");
            case LEGENDARY -> com.badlogic.gdx.graphics.Color.valueOf("f0d070");
        };
    }

    static String formatNumber(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.1f", value);
    }
}

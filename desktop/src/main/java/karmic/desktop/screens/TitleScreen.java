package karmic.desktop.screens;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.ui.UiKit;

import java.io.IOException;

/** Centered title and menu: New, Continue (greyed when none), Upgrades, History, Settings, Quit. */
public final class TitleScreen extends BaseScreen {
    public TitleScreen(KarmicDesktopApp app) {
        super(app);
    }

    @Override
    protected void build() {
        root.center();
        root.add(UiKit.centered(kit.label(t("title.gameName"), "title"))).padBottom(80).row();
        Table menu = new Table();
        menu.defaults().width(440).height(72).pad(8);
        menu.add(kit.button(t("title.new"), this::newRun)).row();
        TextButton continueButton = kit.button(t("title.continue"), this::continueRun);
        continueButton.setDisabled(!ctx.hasContinuableRun());
        menu.add(continueButton).row();
        menu.add(kit.button(t("title.upgrades"), app::showUpgrades)).row();
        menu.add(kit.button(t("title.history"), app::showHistory)).row();
        menu.add(kit.button(t("title.settings"), this::openSettings)).row();
        if (ctx.settings().developerMode) {
            menu.add(kit.button(t("sandbox.button"), app::showCombatSandbox)).row();
            menu.add(kit.button(t("dev.button"), this::openDevTools)).row();
        }
        menu.add(kit.button(t("title.quit"), () -> Gdx.app.exit())).row();
        root.add(menu);
    }

    private void newRun() {
        if (!ctx.hasContinuableRun()) {
            app.showPreRun();
            return;
        }
        kit.confirm(t("title.abandonForNew"), () -> {
            try {
                ctx.abandonRun();
                app.showPreRun();
            } catch (IOException exception) {
                reportError("Abandon failed", exception);
            }
        });
    }

    private void continueRun() {
        try {
            if (ctx.continueRun().isPresent()) {
                app.showRun();
            } else {
                rebuild();
                kit.message(t("title.staleRun"));
            }
        } catch (IOException exception) {
            reportError("Continue failed", exception);
        }
    }
}

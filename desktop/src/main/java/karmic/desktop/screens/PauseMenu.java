package karmic.desktop.screens;

import com.badlogic.gdx.scenes.scene2d.ui.Table;
import karmic.desktop.ui.UiKit;
import karmic.meta.CompletedRunRecord;

import java.io.IOException;
import java.util.Optional;

/** In-run pause menu: Resume, Settings, Save &amp; Quit, Abandon Run (confirmed; Karma awarded as a defeat). */
final class PauseMenu {
    private PauseMenu() {}

    static void open(BaseScreen screen) {
        UiKit kit = screen.kit;
        Table panel = kit.panel();
        panel.defaults().width(420).height(68).pad(8);
        panel.add(kit.label(screen.t("pause.title"), "large")).height(60).row();
        UiKit.Modal[] modal = new UiKit.Modal[1];
        panel.add(kit.button(screen.t("pause.resume"), () -> modal[0].close())).row();
        panel.add(kit.button(screen.t("pause.settings"), screen::openSettings)).row();
        panel.add(kit.button(screen.t("pause.saveQuit"), () -> {
            screen.save();
            screen.app.showTitle();
        })).row();
        panel.add(kit.button(screen.t("pause.abandon"), () -> kit.confirm(screen.t("pause.abandonConfirm"), () -> {
            try {
                Optional<CompletedRunRecord> record = screen.ctx.abandonRun();
                if (record.isPresent()) {
                    screen.app.showSummary(record.get());
                } else {
                    screen.app.showTitle();
                }
            } catch (IOException exception) {
                screen.reportError("Abandon failed", exception);
            }
        }))).row();
        modal[0] = kit.modal(panel, true, true, null);
    }
}

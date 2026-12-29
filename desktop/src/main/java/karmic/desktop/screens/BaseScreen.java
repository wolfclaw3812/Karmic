package karmic.desktop.screens;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.utils.viewport.FitViewport;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.game.GameContext;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;
import karmic.desktop.ui.UiText;

import java.io.IOException;

/**
 * Shared screen scaffold: fixed 1920×1080 virtual resolution, Scene2D stage, modal-aware keyboard routing
 * (Esc closes the top modal first; screen hotkeys are ignored while any modal is open).
 */
public abstract class BaseScreen extends ScreenAdapter {
    protected final KarmicDesktopApp app;
    protected final GameContext ctx;
    protected final Stage stage;
    protected UiKit kit;
    protected Table root;

    protected BaseScreen(KarmicDesktopApp app) {
        this.app = app;
        this.ctx = app.context();
        this.stage = new Stage(new FitViewport(UiKit.WIDTH, UiKit.HEIGHT));
    }

    protected UiText text() {
        return ctx.text();
    }

    protected String t(String key) {
        return ctx.text().t(key);
    }

    protected abstract void build();

    /** Rebuilds the whole screen (e.g., after a language change). */
    public void rebuild() {
        stage.clear();
        kit = new UiKit(app.skin(), ctx.text(), stage);
        root = new Table(app.skin().skin());
        root.setSize(UiKit.WIDTH, UiKit.HEIGHT);
        stage.addActor(root);
        build();
        kit.installLayers();
    }

    @Override
    public void show() {
        rebuild();
        InputMultiplexer input = new InputMultiplexer(stage, new InputAdapter() {
            @Override
            public boolean keyDown(int keycode) {
                if (keycode == Input.Keys.ESCAPE) {
                    if (kit.handleEscape()) {
                        return true;
                    }
                    onEscape();
                    return true;
                }
                if (kit.hasModal()) {
                    return false;
                }
                if (keycode == Input.Keys.F1 && ctx.settings().developerMode) {
                    openDevTools();
                    return true;
                }
                return onKey(keycode);
            }
        });
        Gdx.input.setInputProcessor(input);
    }

    /** Esc with no modal open. */
    protected void onEscape() {}

    /** Screen hotkeys (only called when no modal is open). */
    protected boolean onKey(int keycode) {
        return false;
    }

    protected void openSettings() {
        SettingsOverlay.open(this);
    }

    protected void openDevTools() {
        DevModeOverlay.open(this);
    }

    protected void reportError(String context, Exception exception) {
        Gdx.app.error("Karmic", context, exception);
        kit.message(t("ui.error") + "\n" + exception.getMessage());
    }

    protected void save() {
        try {
            ctx.checkpoint();
        } catch (IOException exception) {
            reportError("Save failed", exception);
        }
    }

    protected UiSkin ui() {
        return app.skin();
    }

    @Override
    public void render(float delta) {
        stage.act(Math.min(delta, 1 / 30f));
        stage.getViewport().apply();
        stage.draw();
    }

    @Override
    public void resize(int width, int height) {
        stage.getViewport().update(width, height, true);
    }

    @Override
    public void dispose() {
        stage.dispose();
    }
}

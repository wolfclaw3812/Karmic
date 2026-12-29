package karmic.desktop.screens;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.SelectBox;
import com.badlogic.gdx.scenes.scene2d.ui.Slider;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.utils.Array;
import karmic.desktop.settings.GameSettings;
import karmic.desktop.ui.UiKit;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Tabbed settings overlay (Video / Audio / Gameplay / Language); changes take effect only on Apply. */
final class SettingsOverlay {
    private final BaseScreen screen;
    private final UiKit kit;
    private final GameSettings working;
    private final Table body = new Table();
    private UiKit.Modal modal;

    private SettingsOverlay(BaseScreen screen) {
        this.screen = screen;
        this.kit = screen.kit;
        this.working = screen.ctx.settings().copy();
    }

    static void open(BaseScreen screen) {
        new SettingsOverlay(screen).show();
    }

    private String t(String key) {
        return screen.t(key);
    }

    private void show() {
        Table panel = kit.panel();
        panel.add(kit.label(t("settings.title"), "large")).left().padBottom(16).row();

        Table tabs = new Table();
        List<String> tabKeys = List.of("video", "audio", "gameplay", "language");
        TextButton[] buttons = new TextButton[tabKeys.size()];
        for (int i = 0; i < tabKeys.size(); i++) {
            String key = tabKeys.get(i);
            int index = i;
            buttons[i] = kit.button(t("settings.tab." + key), "tab", () -> {
                for (int j = 0; j < buttons.length; j++) {
                    buttons[j].setChecked(j == index);
                }
                showTab(key);
            });
            buttons[i].setProgrammaticChangeEvents(false);
            tabs.add(buttons[i]).width(220).height(56).padRight(8);
        }
        buttons[0].setChecked(true);
        panel.add(tabs).left().row();

        body.top().left().defaults().left().pad(8);
        panel.add(body).width(960).height(440).top().left().padTop(12).row();

        Table actions = new Table();
        actions.add(kit.button(t("settings.apply"), this::apply)).width(220).height(64).padRight(16);
        actions.add(kit.button(t("ui.close"), () -> modal.close())).width(220).height(64);
        panel.add(actions).right().padTop(12);

        showTab("video");
        modal = kit.modal(panel, true, true, null);
    }

    private void showTab(String key) {
        body.clearChildren();
        switch (key) {
            case "video" -> {
                body.add(kit.label(t("settings.windowMode"))).width(320);
                body.add(select(
                    List.of(GameSettings.WindowMode.values()),
                    mode -> t("settings.windowMode." + mode.name().toLowerCase()),
                    working.windowMode,
                    mode -> working.windowMode = mode
                )).width(400).row();
                body.add(kit.label(t("settings.resolution"))).width(320);
                int[] current = GameSettings.RESOLUTIONS.stream()
                    .filter(r -> r[0] == working.windowWidth && r[1] == working.windowHeight)
                    .findFirst()
                    .orElse(GameSettings.RESOLUTIONS.get(1));
                body.add(select(GameSettings.RESOLUTIONS, r -> r[0] + " × " + r[1], current, r -> {
                    working.windowWidth = r[0];
                    working.windowHeight = r[1];
                })).width(400).row();
                body.add(kit.wrapped(t("settings.uiScaleLater"), "small-muted")).colspan(2).width(800).row();
            }
            case "audio" -> {
                volumeRow("settings.volume.master", working.masterVolume, v -> working.masterVolume = v);
                volumeRow("settings.volume.music", working.musicVolume, v -> working.musicVolume = v);
                volumeRow("settings.volume.sfx", working.sfxVolume, v -> working.sfxVolume = v);
            }
            case "gameplay" -> {
                body.add(kit.label(t("settings.animationSpeed"))).width(320);
                body.add(select(
                    List.of(GameSettings.AnimationSpeed.values()),
                    speed -> t("speed." + speed.name().toLowerCase()),
                    working.animationSpeed,
                    speed -> working.animationSpeed = speed
                )).width(400).row();
                body.add(kit.label(t("settings.textSpeed"))).width(320);
                body.add(select(
                    List.of(GameSettings.TextSpeed.values()),
                    speed -> t("settings.textSpeed." + speed.name().toLowerCase()),
                    working.textSpeed,
                    speed -> working.textSpeed = speed
                )).width(400).row();
                body.add(kit.label(t("settings.skipDialogue"))).width(320);
                TextButton toggle = new TextButton(
                    working.skipAllDialogue ? t("ui.on") : t("ui.off"), kit.skin(), "tab"
                );
                toggle.setChecked(working.skipAllDialogue);
                toggle.addListener(new ChangeListener() {
                    @Override
                    public void changed(ChangeEvent event, Actor actor) {
                        working.skipAllDialogue = toggle.isChecked();
                        toggle.setText(working.skipAllDialogue ? t("ui.on") : t("ui.off"));
                    }
                });
                body.add(toggle).width(160).height(56).row();
                body.add(kit.label(t("settings.developerMode"))).width(320);
                TextButton devToggle = new TextButton(
                    working.developerMode ? t("ui.on") : t("ui.off"), kit.skin(), "tab"
                );
                devToggle.setChecked(working.developerMode);
                devToggle.addListener(new ChangeListener() {
                    @Override
                    public void changed(ChangeEvent event, Actor actor) {
                        working.developerMode = devToggle.isChecked();
                        devToggle.setText(working.developerMode ? t("ui.on") : t("ui.off"));
                    }
                });
                body.add(devToggle).width(160).height(56).row();
                body.add(kit.wrapped(t("settings.tooltipsInstant"), "small-muted")).colspan(2).width(800).row();
            }
            case "language" -> {
                body.add(kit.label(t("settings.language"))).width(320);
                body.add(select(
                    List.of(GameSettings.SYSTEM_LANGUAGE, "en", "zh"),
                    code -> t("language." + code),
                    working.language,
                    code -> working.language = code
                )).width(400).row();
            }
            default -> throw new IllegalArgumentException(key);
        }
    }

    private void volumeRow(String key, float value, Consumer<Float> setter) {
        body.add(kit.label(t(key))).width(320);
        Slider slider = new Slider(0f, 1f, 0.05f, false, kit.skin());
        slider.setValue(value);
        Label percent = kit.label(Math.round(value * 100) + "%");
        slider.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                setter.accept(slider.getValue());
                percent.setText(Math.round(slider.getValue() * 100) + "%");
            }
        });
        body.add(slider).width(400);
        body.add(percent).width(100).row();
    }

    private <T> SelectBox<Option<T>> select(List<T> values, Function<T, String> names, T current, Consumer<T> setter) {
        SelectBox<Option<T>> box = new SelectBox<>(kit.skin());
        Array<Option<T>> options = new Array<>();
        Option<T> selected = null;
        for (T value : values) {
            Option<T> option = new Option<>(value, names.apply(value));
            options.add(option);
            if (value.equals(current)) {
                selected = option;
            }
        }
        box.setItems(options);
        if (selected != null) {
            box.setSelected(selected);
        }
        box.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                setter.accept(box.getSelected().value());
            }
        });
        return box;
    }

    private void apply() {
        try {
            boolean devChanged = screen.ctx.settings().developerMode != working.developerMode;
            boolean languageChanged = screen.ctx.applySettings(working);
            screen.app.applyWindowSettings(screen.ctx.settings());
            if (languageChanged || devChanged) {
                screen.rebuild();
            } else {
                modal.close();
            }
        } catch (IOException exception) {
            screen.reportError("Settings save failed", exception);
        }
    }

    private record Option<T>(T value, String name) {
        @Override
        public String toString() {
            return name;
        }
    }
}

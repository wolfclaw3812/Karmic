package karmic.desktop.ui;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Supplier;

/**
 * Per-screen widget factory: labels, buttons, placeholder boxes, instant hover tooltips (with a keyword
 * definition panel to the right), modal overlays that dim and block input beneath them, and transient
 * floating numbers / banners.
 */
public final class UiKit {
    public static final float WIDTH = 1920f;
    public static final float HEIGHT = 1080f;

    private final UiSkin ui;
    private final UiText text;
    private final Stage stage;
    private final Group overlayLayer = new Group();
    private final Group tooltipLayer = new Group();
    private final Deque<Modal> modals = new ArrayDeque<>();

    public UiKit(UiSkin ui, UiText text, Stage stage) {
        this.ui = ui;
        this.text = text;
        this.stage = stage;
        overlayLayer.setTouchable(Touchable.childrenOnly);
        tooltipLayer.setTouchable(Touchable.disabled);
    }

    /** Adds the overlay and tooltip layers; call after building the screen's root content. */
    public void installLayers() {
        overlayLayer.setSize(WIDTH, HEIGHT);
        tooltipLayer.setSize(WIDTH, HEIGHT);
        stage.addActor(overlayLayer);
        stage.addActor(tooltipLayer);
    }

    public UiSkin ui() {
        return ui;
    }

    public Skin skin() {
        return ui.skin();
    }

    public UiText text() {
        return text;
    }

    public Stage stage() {
        return stage;
    }

    public Label label(String value, String style) {
        return new Label(value, ui.skin(), style);
    }

    public Label label(String value) {
        return label(value, "body");
    }

    public Label wrapped(String value, String style) {
        Label label = label(value, style);
        label.setWrap(true);
        return label;
    }

    public TextButton button(String value, Runnable action) {
        return button(value, "default", action);
    }

    public TextButton button(String value, String style, Runnable action) {
        TextButton button = new TextButton(value, ui.skin(), style);
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (!button.isDisabled()) {
                    action.run();
                }
            }
        });
        return button;
    }

    public PlaceholderBox box(String name) {
        return new PlaceholderBox(ui, name);
    }

    public PlaceholderBox box(String name, String labelStyle) {
        return new PlaceholderBox(ui, name, labelStyle);
    }

    public static void onClick(Actor actor, Runnable action) {
        actor.setTouchable(Touchable.enabled);
        actor.addListener(new ClickListener(Input.Buttons.LEFT) {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                action.run();
            }
        });
    }

    public static void onRightClick(Actor actor, Runnable action) {
        actor.setTouchable(Touchable.enabled);
        actor.addListener(new ClickListener(Input.Buttons.RIGHT) {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                action.run();
            }
        });
    }

    public static void onHover(Actor actor, Runnable enter, Runnable exit) {
        actor.addListener(new InputListener() {
            @Override
            public void enter(InputEvent event, float x, float y, int pointer, Actor fromActor) {
                if (pointer == -1 && (fromActor == null || !fromActor.isDescendantOf(actor))) {
                    enter.run();
                }
            }

            @Override
            public void exit(InputEvent event, float x, float y, int pointer, Actor toActor) {
                if (pointer == -1 && (toActor == null || !toActor.isDescendantOf(actor))) {
                    exit.run();
                }
            }
        });
    }

    /** Instant hover tooltip; the supplier is evaluated on every hover so numbers stay live. */
    public void tip(Actor actor, Supplier<Tip> content) {
        onHover(actor, () -> showTip(actor, content.get()), this::hideTip);
    }

    public void showTip(Actor anchor, Tip tip) {
        hideTip();
        if (tip == null) {
            return;
        }
        Table panel = new Table(ui.skin());
        panel.setBackground(ui.box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 2));
        panel.pad(12).defaults().left().width(400);
        if (tip.title() != null && !tip.title().isBlank()) {
            panel.add(label(tip.title(), "body")).row();
        }
        for (String line : tip.lines()) {
            panel.add(wrapped(line, "small")).padTop(4).row();
        }
        panel.pack();

        Table keywords = null;
        if (!tip.keywords().isEmpty()) {
            keywords = new Table(ui.skin());
            keywords.setBackground(ui.box(UiSkin.PANEL_LIGHT, UiSkin.TEXT_MUTED, 2));
            keywords.pad(12).defaults().left().width(360);
            for (String keyword : tip.keywords()) {
                keywords.add(label(text.keywordName(keyword), "small")).padTop(4).row();
                String description = text.keywordDescription(keyword);
                if (!description.isEmpty()) {
                    keywords.add(wrapped(description, "small-muted")).row();
                }
            }
            keywords.pack();
        }

        Vector2 origin = anchor.localToStageCoordinates(new Vector2(0, 0));
        float total = panel.getWidth() + (keywords == null ? 0 : keywords.getWidth() + 8);
        float x = origin.x + anchor.getWidth() + 10;
        if (x + total > WIDTH) {
            x = Math.max(0, origin.x - 10 - total);
        }
        float top = Math.min(HEIGHT - 4, origin.y + anchor.getHeight());
        float y = Math.max(4, top - panel.getHeight());
        panel.setPosition(x, y);
        tooltipLayer.addActor(panel);
        if (keywords != null) {
            keywords.setPosition(x + panel.getWidth() + 8, Math.max(4, top - keywords.getHeight()));
            tooltipLayer.addActor(keywords);
        }
        tooltipLayer.toFront();
    }

    public void hideTip() {
        tooltipLayer.clearChildren();
    }

    public Modal modal(Actor content, boolean closeOnOutside, boolean closeOnEsc, Runnable onClose) {
        hideTip();
        Modal modal = new Modal(content, closeOnOutside, closeOnEsc, onClose);
        modals.push(modal);
        overlayLayer.addActor(modal.layer);
        overlayLayer.toFront();
        tooltipLayer.toFront();
        return modal;
    }

    public boolean hasModal() {
        return !modals.isEmpty();
    }

    /** Closes the top modal if it allows Esc; returns true when Esc was consumed by a modal. */
    public boolean handleEscape() {
        Modal top = modals.peek();
        if (top == null) {
            return false;
        }
        if (top.closeOnEsc) {
            top.close();
        }
        return true;
    }

    public void closeAllModals() {
        while (!modals.isEmpty()) {
            modals.peek().close();
        }
    }

    public Modal confirm(String message, Runnable onYes) {
        Table content = panel();
        content.add(wrapped(message, "body")).width(640).colspan(2).padBottom(24).row();
        Modal[] holder = new Modal[1];
        content.add(button(text.t("ui.confirm"), () -> {
            holder[0].close();
            onYes.run();
        })).width(220).height(64).padRight(20);
        content.add(button(text.t("ui.cancel"), () -> holder[0].close())).width(220).height(64);
        holder[0] = modal(content, true, true, null);
        return holder[0];
    }

    public Modal message(String message) {
        Table content = panel();
        content.add(wrapped(message, "body")).width(640).padBottom(24).row();
        Modal[] holder = new Modal[1];
        content.add(button(text.t("ui.ok"), () -> holder[0].close())).width(220).height(64);
        holder[0] = modal(content, true, true, null);
        return holder[0];
    }

    public Table panel() {
        Table table = new Table(ui.skin());
        table.setBackground(ui.box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 2));
        table.pad(28);
        return table;
    }

    public void floatText(String value, Color color, float x, float y, float delay, float durationScale) {
        Label label = label(value, "large");
        label.setColor(color);
        label.pack();
        label.setPosition(x - label.getWidth() / 2f, y);
        label.setTouchable(Touchable.disabled);
        label.getColor().a = 0f;
        float duration = Math.max(0.2f, 1.1f * durationScale);
        label.addAction(Actions.sequence(
            Actions.delay(delay),
            Actions.alpha(1f),
            Actions.parallel(Actions.moveBy(0, 70, duration), Actions.sequence(
                Actions.delay(duration * 0.6f), Actions.fadeOut(duration * 0.4f))),
            Actions.removeActor()
        ));
        stage.addActor(label);
        tooltipLayer.toFront();
    }

    public void banner(String value, float delay, float durationScale) {
        Table banner = new Table(ui.skin());
        banner.setBackground(ui.fill(new Color(0, 0, 0, 0.7f)));
        banner.add(label(value, "large")).pad(14, 60, 14, 60);
        banner.pack();
        banner.setPosition((WIDTH - banner.getWidth()) / 2f, HEIGHT * 0.62f);
        banner.setTouchable(Touchable.disabled);
        banner.getColor().a = 0f;
        float hold = Math.max(0.15f, 0.8f * durationScale);
        banner.addAction(Actions.sequence(
            Actions.delay(delay),
            Actions.fadeIn(0.1f),
            Actions.delay(hold),
            Actions.fadeOut(0.15f),
            Actions.removeActor()
        ));
        stage.addActor(banner);
        tooltipLayer.toFront();
    }

    /** A dimming, input-blocking overlay layer holding centred content. */
    public final class Modal {
        private final Table layer;
        private final Actor content;
        private final boolean closeOnEsc;
        private final Runnable onClose;
        private boolean closed;

        private Modal(Actor content, boolean closeOnOutside, boolean closeOnEsc, Runnable onClose) {
            this.content = content;
            this.closeOnEsc = closeOnEsc;
            this.onClose = onClose;
            layer = new Table(ui.skin());
            layer.setFillParent(false);
            layer.setSize(WIDTH, HEIGHT);
            layer.setBackground(ui.fill(UiSkin.DIM));
            layer.setTouchable(Touchable.enabled);
            layer.add(content).center();
            layer.addListener(new ClickListener(-1) {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    if (closeOnOutside && event.getTarget() == layer) {
                        close();
                    }
                }
            });
        }

        public Table layer() {
            return layer;
        }

        public Actor content() {
            return content;
        }

        /** Temporarily hides the modal (e.g., to peek at the map) without resolving it. */
        public void setHidden(boolean hidden) {
            layer.setVisible(!hidden);
        }

        public boolean isClosed() {
            return closed;
        }

        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            layer.remove();
            modals.remove(this);
            hideTip();
            if (onClose != null) {
                onClose.run();
            }
        }
    }

    public static Label centered(Label label) {
        label.setAlignment(Align.center);
        return label;
    }
}

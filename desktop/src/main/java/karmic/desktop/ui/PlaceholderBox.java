package karmic.desktop.ui;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.utils.Align;

/**
 * Reusable placeholder graphic: a white box showing the graphic's name, with optional outline
 * (reachability, targeting, bonus states) and a grey disabled tint. Swap for TextureAtlas art later.
 */
public class PlaceholderBox extends Table {
    private final UiSkin ui;
    private final Label label;
    private final String fontName;
    private Color outline;
    private float outlineThickness = 4f;
    private Color fillOverride;
    private boolean disabled;

    public PlaceholderBox(UiSkin ui, String name) {
        this(ui, name, "small-dark");
    }

    /** {@code labelStyle} names a font ("small", "body", "large"); a "-dark" suffix is accepted and ignored. */
    public PlaceholderBox(UiSkin ui, String name, String labelStyle) {
        super(ui.skin());
        this.ui = ui;
        this.fontName = labelStyle.replace("-dark", "").replace("-muted", "");
        this.label = new Label(name, ui.skin(), fontName + "-dark");
        label.setWrap(true);
        label.setAlignment(Align.center);
        add(label).grow().pad(4);
        refresh();
    }

    public Label label() {
        return label;
    }

    public PlaceholderBox text(String name) {
        label.setText(name);
        return this;
    }

    public PlaceholderBox outline(Color color) {
        this.outline = color;
        refresh();
        return this;
    }

    public PlaceholderBox outline(Color color, float thickness) {
        this.outlineThickness = thickness;
        return outline(color);
    }

    public PlaceholderBox fill(Color color) {
        this.fillOverride = color;
        refresh();
        return this;
    }

    public PlaceholderBox disabled(boolean value) {
        this.disabled = value;
        refresh();
        return this;
    }

    public boolean isDisabled() {
        return disabled;
    }

    private void refresh() {
        Color fill = disabled ? UiSkin.DISABLED : (fillOverride != null ? fillOverride : UiSkin.BOX);
        UiSkin.BoxDrawable background = ui.box(fill, outline, outlineThickness);
        background.setLeftWidth(4);
        background.setRightWidth(4);
        background.setTopHeight(4);
        background.setBottomHeight(4);
        setBackground(background);
        label.setStyle(ui.skin().get(fontName + (isDark(fill) ? "" : "-dark"), Label.LabelStyle.class));
    }

    /** Light text on dark fills, dark text on light fills. */
    static boolean isDark(Color color) {
        return 0.299f * color.r + 0.587f * color.g + 0.114f * color.b < 0.45f;
    }

    /** Style name for extra labels placed in this box so they stay readable against its fill. */
    public String textStyle(String font) {
        Color fill = disabled ? UiSkin.DISABLED : (fillOverride != null ? fillOverride : UiSkin.BOX);
        return font + (isDark(fill) ? "" : "-dark");
    }
}

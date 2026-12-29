package karmic.desktop.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.List.ListStyle;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane.ScrollPaneStyle;
import com.badlogic.gdx.scenes.scene2d.ui.SelectBox.SelectBoxStyle;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Slider.SliderStyle;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton.TextButtonStyle;
import com.badlogic.gdx.scenes.scene2d.ui.TextField.TextFieldStyle;
import com.badlogic.gdx.scenes.scene2d.utils.BaseDrawable;
import com.badlogic.gdx.scenes.scene2d.utils.Drawable;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Disposable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Programmatic dark-theme white-box skin: no texture atlases, one 1×1 white pixel, and FreeType fonts
 * generated incrementally so CJK glyphs render on demand.
 */
public final class UiSkin implements Disposable {
    public static final Color BACKGROUND = Color.valueOf("121216");
    public static final Color PANEL = Color.valueOf("1e1e26");
    public static final Color PANEL_LIGHT = Color.valueOf("2c2c38");
    public static final Color TEXT = Color.valueOf("e8e8ec");
    public static final Color TEXT_MUTED = Color.valueOf("9a9aa6");
    public static final Color BOX = Color.valueOf("f2f2f2");
    public static final Color BOX_TEXT = Color.valueOf("111111");
    public static final Color DISABLED = Color.valueOf("8a8a92");
    public static final Color DIM = new Color(0f, 0f, 0f, 0.65f);
    public static final Color OUTLINE_GREEN = Color.valueOf("3ddc6a");
    public static final Color OUTLINE_RED = Color.valueOf("e0473f");
    public static final Color OUTLINE_BLUE = Color.valueOf("3f8ee0");
    public static final Color OUTLINE_WHITE = Color.WHITE;
    public static final Color ACCENT = Color.valueOf("f0c040");
    public static final Color HP = Color.valueOf("c83c3c");
    public static final Color BLOCK = Color.valueOf("5aa0e6");
    public static final Color HEAL = Color.valueOf("4cc46a");

    private static final List<String> FONT_CANDIDATES = List.of(
        "assets/fonts/ui.ttf",
        "assets/fonts/ui.otf",
        "C:/Windows/Fonts/msyh.ttc",
        "C:/Windows/Fonts/simhei.ttf",
        "C:/Windows/Fonts/Deng.ttf",
        // Variable font: FreeType renders its default (thin) instance, so it is only a late fallback.
        "C:/Windows/Fonts/NotoSansSC-VF.ttf",
        "/System/Library/Fonts/PingFang.ttc",
        "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
        "/usr/share/fonts/noto-cjk/NotoSansCJK-Regular.ttc"
    );

    private final Skin skin = new Skin();
    private final Texture white;
    private final TextureRegion whiteRegion;
    private final List<FreeTypeFontGenerator> generators = new ArrayList<>();
    private final String fontSource;

    public UiSkin(Path projectRoot) {
        Pixmap pixmap = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pixmap.setColor(Color.WHITE);
        pixmap.fill();
        white = new Texture(pixmap);
        pixmap.dispose();
        whiteRegion = new TextureRegion(white);

        Path fontFile = findFont(projectRoot);
        fontSource = fontFile == null ? "libGDX default (no CJK)" : fontFile.toString();
        skin.add("small", createFont(fontFile, 20), BitmapFont.class);
        skin.add("body", createFont(fontFile, 24), BitmapFont.class);
        skin.add("large", createFont(fontFile, 34), BitmapFont.class);
        skin.add("title", createFont(fontFile, 72), BitmapFont.class);
        buildStyles();
    }

    public Skin skin() {
        return skin;
    }

    public String fontSource() {
        return fontSource;
    }

    public BitmapFont font(String name) {
        return skin.getFont(name);
    }

    public Drawable fill(Color color) {
        return new TextureRegionDrawable(whiteRegion).tint(color);
    }

    /** Filled rectangle with an optional border; {@code border == null} draws no outline. */
    public BoxDrawable box(Color fill, Color border, float thickness) {
        return new BoxDrawable(whiteRegion, fill, border, thickness);
    }

    public TextureRegion whiteRegion() {
        return whiteRegion;
    }

    private static Path findFont(Path projectRoot) {
        for (String candidate : FONT_CANDIDATES) {
            Path path = candidate.startsWith("assets/") ? projectRoot.resolve(candidate) : Path.of(candidate);
            if (Files.isRegularFile(path)) {
                return path;
            }
        }
        return null;
    }

    private BitmapFont createFont(Path file, int size) {
        if (file == null) {
            BitmapFont fallback = new BitmapFont();
            fallback.getData().setScale(size / 15f);
            return fallback;
        }
        FreeTypeFontGenerator generator = new FreeTypeFontGenerator(new FileHandle(file.toFile()));
        generators.add(generator);
        FreeTypeFontGenerator.FreeTypeFontParameter parameter = new FreeTypeFontGenerator.FreeTypeFontParameter();
        parameter.size = size;
        parameter.incremental = true;
        parameter.minFilter = Texture.TextureFilter.Linear;
        parameter.magFilter = Texture.TextureFilter.Linear;
        BitmapFont font = generator.generateFont(parameter);
        font.setUseIntegerPositions(true);
        return font;
    }

    private void buildStyles() {
        for (String fontName : List.of("small", "body", "large", "title")) {
            skin.add(fontName, new Label.LabelStyle(font(fontName), TEXT));
            skin.add(fontName + "-dark", new Label.LabelStyle(font(fontName), BOX_TEXT));
            skin.add(fontName + "-muted", new Label.LabelStyle(font(fontName), TEXT_MUTED));
        }
        skin.add("default", new Label.LabelStyle(font("body"), TEXT));

        TextButtonStyle button = new TextButtonStyle();
        button.font = font("body");
        button.fontColor = BOX_TEXT;
        button.disabledFontColor = Color.valueOf("3a3a40");
        button.up = box(BOX, null, 0);
        button.over = box(Color.valueOf("ffffff"), ACCENT, 3);
        button.down = box(Color.valueOf("c8c8c8"), ACCENT, 3);
        button.checked = box(Color.valueOf("ffe9a8"), ACCENT, 3);
        button.disabled = box(PANEL_LIGHT, null, 0);
        button.disabledFontColor = TEXT_MUTED;
        skin.add("default", button);

        TextButtonStyle tab = new TextButtonStyle(button);
        tab.up = box(PANEL_LIGHT, null, 0);
        tab.fontColor = TEXT;
        tab.checked = box(BOX, ACCENT, 3);
        tab.checkedFontColor = BOX_TEXT;
        skin.add("tab", tab);

        TextButtonStyle small = new TextButtonStyle(button);
        small.font = font("small");
        skin.add("small", small);

        ScrollPaneStyle scroll = new ScrollPaneStyle();
        scroll.vScrollKnob = fill(TEXT_MUTED);
        scroll.hScrollKnob = fill(TEXT_MUTED);
        skin.add("default", scroll);

        ListStyle list = new ListStyle(font("body"), BOX_TEXT, BOX_TEXT, fill(ACCENT));
        list.background = fill(BOX);
        skin.add("default", list);

        SelectBoxStyle select = new SelectBoxStyle(font("body"), BOX_TEXT, box(BOX, null, 0), scroll, list);
        select.backgroundOver = box(BOX, ACCENT, 3);
        skin.add("default", select);

        SliderStyle slider = new SliderStyle(fill(PANEL_LIGHT), box(BOX, ACCENT, 2));
        slider.knob.setMinWidth(18);
        slider.knob.setMinHeight(30);
        slider.background.setMinHeight(10);
        skin.add("default-horizontal", slider);

        TextFieldStyle field = new TextFieldStyle();
        field.font = font("body");
        field.fontColor = BOX_TEXT;
        field.background = box(BOX, null, 0);
        field.focusedBackground = box(BOX, ACCENT, 3);
        field.cursor = fill(BOX_TEXT);
        field.cursor.setMinWidth(2);
        field.selection = fill(ACCENT);
        field.background.setLeftWidth(10);
        field.focusedBackground.setLeftWidth(10);
        skin.add("default", field);
    }

    @Override
    public void dispose() {
        skin.dispose();
        for (FreeTypeFontGenerator generator : generators) {
            generator.dispose();
        }
        white.dispose();
    }

    /** Solid fill with an inset border, tinted from the shared white pixel. */
    public static final class BoxDrawable extends BaseDrawable {
        private final TextureRegion region;
        private final Color fill;
        private final Color border;
        private final float thickness;

        BoxDrawable(TextureRegion region, Color fill, Color border, float thickness) {
            this.region = region;
            this.fill = fill == null ? null : new Color(fill);
            this.border = border == null ? null : new Color(border);
            this.thickness = thickness;
            float pad = Math.max(8f, thickness + 6f);
            setLeftWidth(pad);
            setRightWidth(pad);
            setTopHeight(pad * 0.6f);
            setBottomHeight(pad * 0.6f);
        }

        @Override
        public void draw(Batch batch, float x, float y, float width, float height) {
            Color previous = batch.getColor().cpy();
            float alpha = previous.a;
            if (fill != null) {
                batch.setColor(fill.r, fill.g, fill.b, fill.a * alpha);
                batch.draw(region, x, y, width, height);
            }
            if (border != null && thickness > 0) {
                batch.setColor(border.r, border.g, border.b, border.a * alpha);
                batch.draw(region, x, y, width, thickness);
                batch.draw(region, x, y + height - thickness, width, thickness);
                batch.draw(region, x, y, thickness, height);
                batch.draw(region, x + width - thickness, y, thickness, height);
            }
            batch.setColor(previous);
        }
    }

    static void log(String message) {
        if (Gdx.app != null) {
            Gdx.app.log("Karmic", message);
        }
    }
}

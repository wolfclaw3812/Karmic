package karmic.desktop.settings;

import java.util.List;

/**
 * Player-facing settings persisted to {@code settings.json} beside the save data.
 * Public mutable fields keep libGDX {@code Json} serialization simple.
 */
public final class GameSettings {
    public static final String SYSTEM_LANGUAGE = "system";
    public static final List<int[]> RESOLUTIONS = List.of(
        new int[] {1280, 720},
        new int[] {1600, 900},
        new int[] {1920, 1080},
        new int[] {2560, 1440}
    );
    public static final int DEFAULT_WIDTH = 1600;
    public static final int DEFAULT_HEIGHT = 900;
    public static final int MIN_WIDTH = 1280;
    public static final int MIN_HEIGHT = 720;

    public enum WindowMode { WINDOWED, BORDERLESS, FULLSCREEN }

    public enum AnimationSpeed {
        X1(1f), X2(0.5f), FAST(0.15f);

        private final float durationScale;

        AnimationSpeed(float durationScale) {
            this.durationScale = durationScale;
        }

        /** Multiplier applied to presentation durations (floating numbers, banners). */
        public float durationScale() {
            return durationScale;
        }

        public AnimationSpeed faster() {
            return this == X1 ? X2 : FAST;
        }

        public AnimationSpeed slower() {
            return this == FAST ? X2 : X1;
        }
    }

    public enum TextSpeed { SLOW, REGULAR, FAST, INSTANT }

    public WindowMode windowMode = WindowMode.WINDOWED;
    public int windowWidth = DEFAULT_WIDTH;
    public int windowHeight = DEFAULT_HEIGHT;
    public float masterVolume = 1f;
    public float musicVolume = 0.8f;
    public float sfxVolume = 0.8f;
    public AnimationSpeed animationSpeed = AnimationSpeed.X1;
    public TextSpeed textSpeed = TextSpeed.REGULAR;
    public boolean skipAllDialogue = false;
    public boolean developerMode = false;
    public String language = SYSTEM_LANGUAGE;

    public GameSettings copy() {
        GameSettings copy = new GameSettings();
        copy.windowMode = windowMode;
        copy.windowWidth = windowWidth;
        copy.windowHeight = windowHeight;
        copy.masterVolume = masterVolume;
        copy.musicVolume = musicVolume;
        copy.sfxVolume = sfxVolume;
        copy.animationSpeed = animationSpeed;
        copy.textSpeed = textSpeed;
        copy.skipAllDialogue = skipAllDialogue;
        copy.developerMode = developerMode;
        copy.language = language;
        return copy;
    }

    /** Repairs missing or out-of-range values (e.g., from a hand-edited or older settings file). */
    public GameSettings sanitized() {
        GameSettings fixed = copy();
        if (fixed.windowMode == null) {
            fixed.windowMode = WindowMode.WINDOWED;
        }
        if (fixed.windowWidth < MIN_WIDTH || fixed.windowHeight < MIN_HEIGHT) {
            fixed.windowWidth = DEFAULT_WIDTH;
            fixed.windowHeight = DEFAULT_HEIGHT;
        }
        fixed.masterVolume = clampVolume(fixed.masterVolume);
        fixed.musicVolume = clampVolume(fixed.musicVolume);
        fixed.sfxVolume = clampVolume(fixed.sfxVolume);
        if (fixed.animationSpeed == null) {
            fixed.animationSpeed = AnimationSpeed.X1;
        }
        if (fixed.textSpeed == null) {
            fixed.textSpeed = TextSpeed.REGULAR;
        }
        if (fixed.language == null || fixed.language.isBlank()) {
            fixed.language = SYSTEM_LANGUAGE;
        }
        return fixed;
    }

    private static float clampVolume(float value) {
        if (Float.isNaN(value)) {
            return 1f;
        }
        return Math.max(0f, Math.min(1f, value));
    }
}

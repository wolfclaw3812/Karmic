package karmic.desktop;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.ScreenUtils;
import karmic.combat.BuiltInCombatEffects;
import karmic.data.EngineDataBootstrap;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

public final class KarmicDesktopApp extends ApplicationAdapter {
    private final Path projectRoot;
    private final int autoExitAfterFrames;

    private EngineDataBootstrap bootstrap;
    private int renderedFrames;

    public KarmicDesktopApp(Path projectRoot) {
        this(projectRoot, 0);
    }

    public KarmicDesktopApp(Path projectRoot, int autoExitAfterFrames) {
        this.projectRoot = Objects.requireNonNull(projectRoot, "projectRoot");
        if (autoExitAfterFrames < 0) {
            throw new IllegalArgumentException("autoExitAfterFrames must be >= 0");
        }
        this.autoExitAfterFrames = autoExitAfterFrames;
    }

    @Override
    public void create() {
        try {
            bootstrap = EngineDataBootstrap.start(projectRoot, BuiltInCombatEffects.defaultDefinitions());
        } catch (IOException exception) {
            Gdx.app.error("Karmic", "Failed to bootstrap engine from " + projectRoot, exception);
            throw new IllegalStateException("Engine bootstrap failed", exception);
        }
        int totalFloors = bootstrap.variables().requireInt("total_floors");
        Gdx.app.log(
            "Karmic",
            "Engine bootstrap succeeded (total_floors=" + totalFloors
                + ", warning_log=" + bootstrap.warningLog().path() + ")"
        );
    }

    @Override
    public void render() {
        ScreenUtils.clear(0.08f, 0.08f, 0.1f, 1f);
        renderedFrames++;
        if (autoExitAfterFrames > 0 && renderedFrames >= autoExitAfterFrames) {
            Gdx.app.exit();
        }
    }

    @Override
    public void dispose() {
        if (Gdx.app != null) {
            Gdx.app.log("Karmic", "Desktop smoke-test window disposed");
        }
    }

    public EngineDataBootstrap bootstrap() {
        return bootstrap;
    }
}

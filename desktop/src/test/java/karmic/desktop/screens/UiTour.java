package karmic.desktop.screens;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import karmic.combat.CombatSession;
import karmic.combat.CombatSnapshot.CombatPhase;
import karmic.combat.EnemyEncounterModels.DialogueLine;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.game.AbilityDescriber.LiveContext;
import karmic.desktop.game.GameContext;
import karmic.desktop.settings.GameSettings;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.meta.CompletedRunRecord;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import karmic.run.RunPhase;
import karmic.run.RunSession;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Developer-only scripted walkthrough of every prototype screen that saves a PNG per step.
 * Runs against a throwaway copy of {@code data/} so real saves are untouched: {@code gradle :desktop:uiTour}.
 */
public final class UiTour extends ApplicationAdapter {
    private record Step(String name, int frames, ThrowingRunnable action) {}

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private final KarmicDesktopApp app;
    private final Path outDir;
    private final List<Step> steps = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private int index = -1;
    private int wait;

    private UiTour(KarmicDesktopApp app, Path outDir) {
        this.app = app;
        this.outDir = outDir;
    }

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args.length > 0 ? args[0] : "build/ui-tour").toAbsolutePath();
        Path root = out.resolve("root");
        deleteRecursively(root);
        copyRecursively(Path.of("data").toAbsolutePath(), root.resolve("data"));
        Files.createDirectories(out);
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("Karmic UI Tour");
        config.setWindowedMode(GameSettings.DEFAULT_WIDTH, GameSettings.DEFAULT_HEIGHT);
        config.setForegroundFPS(60);
        new Lwjgl3Application(new UiTour(new KarmicDesktopApp(root), out), config);
    }

    private GameContext ctx() {
        return app.context();
    }

    private BaseScreen screen() {
        return (BaseScreen) app.getScreen();
    }

    private RunSession run() {
        return ctx().requireRun();
    }

    @Override
    public void create() {
        app.create();
        step("01-title", 20, () -> {});
        step("02-prerun", 20, app::showPreRun);
        step("03-map", 30, () -> {
            ctx().settings().skipAllDialogue = true;
            ctx().startRun(ctx().newPreRunSetup(20261224L));
            app.showRun();
        });
        // Current talents grant no abilities, so give the tour a starter through a standalone reward.
        step("03b-starter-reward", 30, () -> {
            run().offerStandaloneRewards(karmic.run.RewardQuality.LOW);
            app.showRun();
        });
        step("03c-starter-slot-picker", 20, () -> {
            Reward reward = starterChoice();
            ((RunScreen) screen()).pickReward(reward, ctx().bootstrap().abilitiesById().get(reward.id()));
        });
        step("03d-map-with-starter", 30, () -> {
            screen().kit.closeAllModals();
            run().claimReward(starterChoice().id());
            Ability basicAttack = ctx().bootstrap().abilitiesById().get("basic_1_attack");
            if (basicAttack != null && !run().abilityLoadout().owns(basicAttack.id())
                && run().abilityLoadout().activeAbilities().size() < run().abilityLoadout().activeCapacity()) {
                run().abilityLoadout().acceptAbility(basicAttack, null);
            }
            ctx().checkpoint();
            app.showRun();
        });
        step("04-loadout", 20, () -> {
            RunScreen.loadoutOpen = true;
            screen().rebuild();
        });
        step("05-info", 20, () -> {
            RunScreen.loadoutOpen = false;
            screen().rebuild();
            RunHud.openInfo(screen(), run());
        });
        step("06-pause", 20, () -> {
            screen().kit.closeAllModals();
            PauseMenu.open(screen());
        });
        step("07-settings", 20, () -> SettingsOverlay.open(screen()));
        step("08-map-overlay", 20, () -> {
            screen().kit.closeAllModals();
            MapView.openOverlay(screen(), run());
        });
        step("09-event", 20, () -> {
            screen().kit.closeAllModals();
            NonCombatEncounterDefinition event = ctx().bootstrap().validNonCombatEncounterPools()
                .getOrDefault(1, List.of()).stream().findFirst().orElseThrow();
            ((RunScreen) screen()).showEncounterChoices(event);
        });
        step("10-dialogue", 20, () -> {
            screen().kit.closeAllModals();
            ctx().settings().skipAllDialogue = false;
            DialogueOverlay.play(screen(), List.of(new DialogueLine(1, null, "Stay off my field, cultivator!")), () -> {});
        });
        step("11-combat", 60, () -> {
            screen().kit.closeAllModals();
            ctx().settings().skipAllDialogue = true;
            String node = run().availableNextNodeIds().stream()
                .filter(id -> run().currentFloorMap().findNode(id).orElseThrow().category() == NodeCategory.COMBAT)
                .filter(run()::isCombatNodeAvailable)
                .findFirst()
                .orElse(run().availableNextNodeIds().get(0));
            run().enterNode(node);
            ctx().checkpoint();
            app.showRun();
        });
        step("12-combat-selected", 20, () -> combat().onKey(Input.Keys.NUM_2));
        step("13-combat-tooltip", 15, () -> {
            CombatScreen combat = combat();
            Ability first = combat.combat.player().activeAbilities().get(0);
            Actor anchor = new Actor();
            anchor.setBounds(20, 180, 160, 136);
            combat.kit.showTip(anchor, AbilityViews.tip(combat, first, LiveContext.NONE));
        });
        step("14-combat-after-action", 40, () -> {
            combat().kit.hideTip();
            combat().onKey(Input.Keys.ENTER);
        });
        step("15-after-combat", 360, () -> finishCombat(combat()));
        step("16-slot-picker", 20, () -> {
            RunScreen runScreen = (RunScreen) screen();
            run().pendingRewardOffering().orElseThrow().choices().stream()
                .filter(choice -> ctx().bootstrap().abilitiesById().containsKey(choice.id()))
                .findFirst()
                .ifPresent(reward -> runScreen.pickReward(reward, ctx().bootstrap().abilitiesById().get(reward.id())));
        });
        step("17-after-claim", 30, () -> {
            screen().kit.closeAllModals();
            Reward reward = run().pendingRewardOffering().orElseThrow().choices().get(0);
            Ability ability = ctx().bootstrap().abilitiesById().get(reward.id());
            Integer slot = null;
            if (ability != null) {
                int size = ability.type() == AbilityType.ACTIVE
                    ? run().abilityLoadout().activeAbilities().size() : run().abilityLoadout().passiveAbilities().size();
                int capacity = ability.type() == AbilityType.ACTIVE
                    ? run().abilityLoadout().activeCapacity() : run().abilityLoadout().passiveCapacity();
                slot = size >= capacity ? Integer.valueOf(0) : null;
                if (capacity == 0) {
                    run().declineRewards();
                    ctx().checkpoint();
                    app.showRun();
                    return;
                }
            }
            run().claimReward(reward.id(), slot);
            ctx().checkpoint();
            app.showRun();
        });
        step("18-breakthrough-button", 20, () -> {
            int needed = ctx().bootstrap().runConfig().thresholdForRealm(run().realm().level() + 1) - run().cultivationPoints();
            run().addCultivationPoints(Math.max(0, needed));
            screen().rebuild();
        });
        step("19-breakthrough-reward", 30, () -> {
            run().breakthrough();
            ctx().checkpoint();
            app.showRun();
        });
        step("20-summary", 30, () -> {
            CompletedRunRecord record = ctx().abandonRun().orElseThrow();
            app.showSummary(record);
        });
        step("21-history", 20, app::showHistory);
        step("22-history-detail", 20, () -> ((HistoryScreen) screen()).openDetail(
            ctx().history().allCompletedRuns().stream()
                .max(Comparator.comparingLong(CompletedRunRecord::completedAtEpochMillis)).orElseThrow()));
        step("23-upgrades", 20, () -> {
            ctx().meta().earnKarma(400);
            ctx().saveProfile();
            app.showUpgrades();
        });
        step("24-title-zh", 30, () -> {
            GameSettings zh = ctx().settings().copy();
            zh.language = "zh";
            ctx().applySettings(zh);
            app.showTitle();
        });
        step("25-prerun-zh", 30, app::showPreRun);
        step("26-upgrades-zh", 30, app::showUpgrades);
    }

    private CombatScreen combat() {
        return (CombatScreen) screen();
    }

    /** Prefers an Active ability that Attacks and costs only flexible Qi, so the scripted fight is winnable. */
    private Reward starterChoice() {
        List<Reward> choices = run().pendingRewardOffering().orElseThrow().choices();
        return choices.stream()
            .filter(choice -> isActive(choice) && attacksWithFlexibleCost(ctx().bootstrap().abilitiesById().get(choice.id())))
            .findFirst()
            .orElseGet(() -> choices.stream().filter(this::isActive).findFirst().orElseThrow());
    }

    private boolean isActive(Reward reward) {
        Ability ability = ctx().bootstrap().abilitiesById().get(reward.id());
        return ability != null && ability.type() == AbilityType.ACTIVE;
    }

    private static boolean attacksWithFlexibleCost(Ability ability) {
        return ability.effects().stream().anyMatch(effect -> "attack".equals(effect.effectId()))
            && ability.cost().stream().noneMatch(term -> term instanceof karmic.engine.EngineContracts.QiCostTerm.ElementCost);
    }

    /** Plays the fight to the end through the engine, then lets the screen run its end-of-combat flow. */
    private static void finishCombat(CombatScreen screen) {
        CombatSession combat = screen.combat;
        for (int guard = 0; guard < 2_000 && combat.phase() != CombatPhase.ENDED; guard++) {
            if (combat.phase() == CombatPhase.ENEMY_TURN) {
                combat.runEnemyTurnsUntilPlayerTurnOrEnd();
                continue;
            }
            boolean acted = false;
            for (Ability ability : combat.player().activeAbilities()) {
                List<List<Integer>> options = combat.playerTargetOptions(ability.id());
                if (!options.isEmpty() && combat.isPlayerAbilityWithinUseLimits(ability.id())
                    && combat.player().qiPool().canAfford(ability.cost())) {
                    boolean targeted = ability.targetingRules().contains(TargetingRule.TARGET_ENEMY)
                        || ability.targetingRules().contains(TargetingRule.TARGET_ALLY);
                    Integer target = targeted ? options.stream().filter(o -> o.size() == 1).map(o -> o.get(0))
                        .findFirst().orElse(null) : null;
                    combat.activatePlayerAbility(ability.id(), target);
                    acted = true;
                    break;
                }
            }
            if (!acted && combat.phase() == CombatPhase.AWAITING_PLAYER_ACTION) {
                combat.endPlayerTurn();
            }
        }
        screen.advanceEnemies();
    }

    private void step(String name, int frames, ThrowingRunnable action) {
        steps.add(new Step(name, frames, action));
    }

    @Override
    public void render() {
        app.render();
        if (wait > 0) {
            wait--;
            if (wait == 0) {
                capture(steps.get(index).name());
            }
            return;
        }
        index++;
        if (index >= steps.size()) {
            Gdx.app.log("UiTour", failures.isEmpty() ? "All steps succeeded" : "Failures:\n" + String.join("\n", failures));
            Gdx.app.exit();
            return;
        }
        Step step = steps.get(index);
        try {
            step.action().run();
        } catch (Exception | Error exception) {
            failures.add(step.name() + ": " + exception);
            Gdx.app.error("UiTour", "Step failed: " + step.name(), exception);
        }
        wait = step.frames();
    }

    private void capture(String name) {
        int width = Gdx.graphics.getBackBufferWidth();
        int height = Gdx.graphics.getBackBufferHeight();
        Pixmap pixmap = Pixmap.createFromFrameBuffer(0, 0, width, height);
        byte[] pixels = ScreenUtils.getFrameBufferPixels(0, 0, width, height, false);
        pixmap.getPixels().clear();
        pixmap.getPixels().put(pixels);
        pixmap.getPixels().position(0);
        PixmapIO.writePNG(Gdx.files.absolute(outDir.resolve(name + ".png").toString()), pixmap,
            java.util.zip.Deflater.DEFAULT_COMPRESSION, true);
        pixmap.dispose();
        Gdx.app.log("UiTour", "Captured " + name + " (" + screen().getClass().getSimpleName() + ")");
    }

    @Override
    public void resize(int width, int height) {
        app.resize(width, height);
    }

    @Override
    public void dispose() {
        app.dispose();
    }

    private static void copyRecursively(Path source, Path target) throws IOException {
        try (Stream<Path> paths = Files.walk(source)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                Path destination = target.resolve(source.relativize(path).toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(destination);
                } else {
                    Files.copy(path, destination);
                }
            }
        }
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    static boolean awaitingReward(RunSession run) {
        return run.phase() == RunPhase.AWAITING_REWARD_CLAIM;
    }
}

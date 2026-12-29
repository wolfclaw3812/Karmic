package karmic.desktop.screens;

import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import karmic.desktop.game.QiPaymentPlanner;
import karmic.desktop.ui.UiKit;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.meta.MetaProgressionState;
import karmic.run.RunPhase;
import karmic.run.RunSession;

import java.io.IOException;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * Developer Tools overlay (accessible via the Dev button or F1 when Developer Mode is enabled in Settings).
 * Allows granting/setting Karma and Destiny Points, and editing active-run player stats (synced to combat if open).
 */
final class DevModeOverlay {
    private final BaseScreen screen;
    private final UiKit kit;
    private UiKit.Modal modal;
    private Label statusLabel;

    private DevModeOverlay(BaseScreen screen) {
        this.screen = screen;
        this.kit = screen.kit;
    }

    static void open(BaseScreen screen) {
        new DevModeOverlay(screen).show();
    }

    private String t(String key) {
        return screen.t(key);
    }

    private void show() {
        Table panel = kit.panel();
        panel.top().left().defaults().left().pad(4);
        panel.add(kit.label(t("dev.title"), "large")).colspan(2).padBottom(8).row();

        MetaProgressionState meta = screen.ctx.meta();
        TextField karmaField = numberField(Integer.toString(meta.karmaPoints()));
        TextField destinyField = numberField(Integer.toString(meta.destinyPoints()));

        Table metaSection = new Table();
        metaSection.left().defaults().left().pad(4);
        metaSection.add(kit.label(t("dev.metaSection"), "body")).colspan(6).padBottom(4).row();

        metaSection.add(kit.label(t("dev.karma"))).width(190);
        metaSection.add(karmaField).width(140).height(44);
        metaSection.add(kit.button("-100", "small", () -> adjustKarma(karmaField, -100))).width(86).height(44);
        metaSection.add(kit.button("+100", "small", () -> adjustKarma(karmaField, 100))).width(86).height(44);
        metaSection.add(kit.button("+1000", "small", () -> adjustKarma(karmaField, 1000))).width(96).height(44);
        metaSection.add(kit.button(t("dev.set"), "small", () -> setKarma(karmaField))).width(96).height(44).row();

        metaSection.add(kit.label(t("dev.destiny"))).width(190);
        metaSection.add(destinyField).width(140).height(44);
        metaSection.add(kit.button("-100", "small", () -> adjustDestiny(destinyField, -100))).width(86).height(44);
        metaSection.add(kit.button("+100", "small", () -> adjustDestiny(destinyField, 100))).width(86).height(44);
        metaSection.add(kit.button("+1000", "small", () -> adjustDestiny(destinyField, 1000))).width(96).height(44);
        metaSection.add(kit.button(t("dev.set"), "small", () -> setDestiny(destinyField))).width(96).height(44).row();

        panel.add(metaSection).colspan(2).padBottom(12).row();

        RunSession activeRun = screen.ctx.run()
            .filter(run -> run.phase() != RunPhase.COMPLETED)
            .orElse(null);

        if (activeRun != null) {
            addRunStatsSection(panel, activeRun);
        } else {
            panel.add(kit.label(t("dev.noActiveRun"), "small-muted")).colspan(2).padBottom(10).row();
        }

        statusLabel = kit.label("", "small-muted");
        panel.add(statusLabel).colspan(2).padTop(4).row();

        Table actions = new Table();
        actions.add(kit.button(t("ui.close"), () -> {
            modal.close();
            screen.rebuild();
        })).width(200).height(56);
        panel.add(actions).colspan(2).right().padTop(8);

        modal = kit.modal(panel, true, true, screen::rebuild);
    }

    private void addRunStatsSection(Table panel, RunSession run) {
        int currentHp = screen instanceof CombatScreen combatScreen
            ? combatScreen.combat.player().currentHp()
            : run.currentHp();
        int maxHp = screen instanceof CombatScreen combatScreen
            ? combatScreen.combat.player().maxHp()
            : run.maxHp();
        double speed = screen instanceof CombatScreen combatScreen
            ? combatScreen.combat.player().speed()
            : run.speed();

        TextField maxHpField = numberField(Integer.toString(maxHp));
        TextField hpField = numberField(Integer.toString(currentHp));
        TextField speedField = numberField(formatNumber(speed));
        TextField cultivationField = numberField(Integer.toString(run.cultivationPoints()));

        Map<SpiritCategory, TextField> spiritFields = new EnumMap<>(SpiritCategory.class);
        for (SpiritCategory category : SpiritCategory.values()) {
            spiritFields.put(category, numberField(Integer.toString(run.spiritStacks(category))));
        }

        Map<Element, TextField> rootFields = new EnumMap<>(Element.class);
        for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
            rootFields.put(element, numberField(Integer.toString(run.spiritRoots().getOrDefault(element, 0))));
        }

        Table runSection = new Table();
        runSection.left().defaults().left().pad(4);
        runSection.add(kit.label(t("dev.runSection"), "body")).colspan(6).padBottom(4).row();

        runSection.add(kit.label(t("dev.maxHp"))).width(190);
        runSection.add(maxHpField).width(140).height(44);
        runSection.add(kit.button("+50", "small", () -> bumpInt(maxHpField, 50, 1))).width(86).height(44);
        runSection.add(kit.button("+500", "small", () -> bumpInt(maxHpField, 500, 1))).width(96).height(44);
        runSection.add().colspan(2).row();

        runSection.add(kit.label(t("dev.hp"))).width(190);
        runSection.add(hpField).width(140).height(44);
        runSection.add(kit.button(t("dev.full"), "small", () -> hpField.setText(maxHpField.getText()))).width(96).height(44);
        runSection.add().colspan(3).row();

        runSection.add(kit.label(t("dev.speed"))).width(190);
        runSection.add(speedField).width(140).height(44);
        runSection.add(kit.button("+10", "small", () -> bumpDouble(speedField, 10.0))).width(86).height(44);
        runSection.add().colspan(3).row();

        runSection.add(kit.label(t("dev.cultivation"))).width(190);
        runSection.add(cultivationField).width(140).height(44);
        runSection.add(kit.button("+100", "small", () -> bumpInt(cultivationField, 100, 0))).width(86).height(44);
        runSection.add(kit.button("+1000", "small", () -> bumpInt(cultivationField, 1000, 0))).width(96).height(44);
        runSection.add().colspan(2).row();

        Table spiritRow = new Table();
        spiritRow.left().defaults().left().padRight(8);
        spiritRow.add(kit.label(t("dev.attack"))).padRight(4);
        spiritRow.add(spiritFields.get(SpiritCategory.SUBLIMITY)).width(84).height(44);
        spiritRow.add(kit.label(t("dev.defend"))).padRight(4);
        spiritRow.add(spiritFields.get(SpiritCategory.ADAMANCE)).width(84).height(44);
        spiritRow.add(kit.label(t("dev.transcendance"))).padRight(4);
        spiritRow.add(spiritFields.get(SpiritCategory.TRANSCENDANCE)).width(84).height(44);
        runSection.add(kit.label(t("dev.spirit"))).width(190);
        runSection.add(spiritRow).colspan(5).row();

        Table rootsRow = new Table();
        rootsRow.left().defaults().left().padRight(8);
        for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
            rootsRow.add(kit.label(screen.text().element(element))).padRight(4);
            rootsRow.add(rootFields.get(element)).width(74).height(44);
        }
        runSection.add(kit.label(t("dev.spiritRoots"))).width(190);
        runSection.add(rootsRow).colspan(5).row();

        runSection.add(kit.button(t("dev.applyStats"), () -> applyRunStats(
            run, maxHpField, hpField, speedField, cultivationField, spiritFields, rootFields
        ))).colspan(6).width(240).height(52).padTop(8).row();

        panel.add(runSection).colspan(2).padBottom(6).row();
    }

    private void adjustKarma(TextField field, int delta) {
        screen.ctx.meta().devAddKarmaPoints(delta);
        field.setText(Integer.toString(screen.ctx.meta().karmaPoints()));
        persist(t("dev.saved"));
    }

    private void setKarma(TextField field) {
        try {
            int value = Integer.parseInt(field.getText().trim());
            screen.ctx.meta().devSetKarmaPoints(value);
            field.setText(Integer.toString(screen.ctx.meta().karmaPoints()));
            persist(t("dev.saved"));
        } catch (RuntimeException exception) {
            setStatus(t("dev.invalidInput"));
        }
    }

    private void adjustDestiny(TextField field, int delta) {
        screen.ctx.meta().devAddDestinyPoints(delta);
        field.setText(Integer.toString(screen.ctx.meta().destinyPoints()));
        persist(t("dev.saved"));
    }

    private void setDestiny(TextField field) {
        try {
            int value = Integer.parseInt(field.getText().trim());
            screen.ctx.meta().devSetDestinyPoints(value);
            field.setText(Integer.toString(screen.ctx.meta().destinyPoints()));
            persist(t("dev.saved"));
        } catch (RuntimeException exception) {
            setStatus(t("dev.invalidInput"));
        }
    }

    private void applyRunStats(
        RunSession run,
        TextField maxHpField,
        TextField hpField,
        TextField speedField,
        TextField cultivationField,
        Map<SpiritCategory, TextField> spiritFields,
        Map<Element, TextField> rootFields
    ) {
        try {
            int newMaxHp = Integer.parseInt(maxHpField.getText().trim());
            int newHp = Integer.parseInt(hpField.getText().trim());
            double newSpeed = Double.parseDouble(speedField.getText().trim());
            int newCultivation = Integer.parseInt(cultivationField.getText().trim());
            Map<SpiritCategory, Integer> newSpirits = new EnumMap<>(SpiritCategory.class);
            for (SpiritCategory category : SpiritCategory.values()) {
                newSpirits.put(category, Integer.parseInt(spiritFields.get(category).getText().trim()));
            }
            Map<Element, Integer> newRoots = new EnumMap<>(Element.class);
            for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
                newRoots.put(element, Integer.parseInt(rootFields.get(element).getText().trim()));
            }

            run.devSetMaxHp(newMaxHp);
            run.devSetCurrentHp(newHp);
            run.devSetSpeed(newSpeed);
            run.devSetCultivationPoints(newCultivation);
            for (Map.Entry<SpiritCategory, Integer> entry : newSpirits.entrySet()) {
                run.devSetSpiritStacks(entry.getKey(), entry.getValue());
            }
            for (Map.Entry<Element, Integer> entry : newRoots.entrySet()) {
                run.devSetSpiritRoot(entry.getKey(), entry.getValue());
            }

            if (screen instanceof CombatScreen combatScreen) {
                combatScreen.combat.devSyncPlayerStats(
                    run.maxHp(),
                    run.currentHp(),
                    run.speed(),
                    run.spiritRoots(),
                    run.spiritStacks()
                );
            }

            maxHpField.setText(Integer.toString(run.maxHp()));
            hpField.setText(Integer.toString(run.currentHp()));
            speedField.setText(formatNumber(run.speed()));
            cultivationField.setText(Integer.toString(run.cultivationPoints()));
            for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
                rootFields.get(element).setText(Integer.toString(run.spiritRoots().getOrDefault(element, 0)));
            }
            persist(t("dev.saved"));
        } catch (RuntimeException exception) {
            setStatus(t("dev.invalidInput"));
        }
    }

    private void persist(String successMessage) {
        try {
            screen.ctx.checkpoint();
            setStatus(successMessage);
        } catch (IOException exception) {
            screen.reportError("Dev save failed", exception);
        }
    }

    private void setStatus(String message) {
        if (statusLabel != null) {
            statusLabel.setText(message);
        }
    }

    private TextField numberField(String initial) {
        return new TextField(initial, kit.skin());
    }

    private static void bumpInt(TextField field, int delta, int min) {
        try {
            int current = Integer.parseInt(field.getText().trim());
            long updated = Math.max(min, Math.min(Integer.MAX_VALUE, (long) current + delta));
            field.setText(Long.toString(updated));
        } catch (NumberFormatException ignored) {
            field.setText(Integer.toString(Math.max(min, delta)));
        }
    }

    private static void bumpDouble(TextField field, double delta) {
        try {
            double current = Double.parseDouble(field.getText().trim());
            double updated = Math.max(0.0, current + delta);
            field.setText(formatNumber(updated));
        } catch (NumberFormatException ignored) {
            field.setText(formatNumber(Math.max(0.0, delta)));
        }
    }

    private static String formatNumber(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.1f", value);
    }
}

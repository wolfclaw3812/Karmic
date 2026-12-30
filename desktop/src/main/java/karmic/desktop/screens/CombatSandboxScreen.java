package karmic.desktop.screens;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.utils.Align;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.game.AbilityDescriber.LiveContext;
import karmic.desktop.game.CombatSandboxConfig;
import karmic.desktop.game.CombatSandboxConfig.EncounterChoice;
import karmic.desktop.game.QiPaymentPlanner;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Realm;
import karmic.run.RealmProgression;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Developer Combat Sandbox setup screen: configure Realm, Health, Speed, Spirit Roots,
 * Active and Passive abilities, and a single enemy encounter to fight immediately.
 */
public final class CombatSandboxScreen extends BaseScreen {
    private static final int FILTER_ALL = 0;
    private static final int FILTER_BOSS = -1;

    private final CombatSandboxConfig config;
    private final List<Ability> allActives;
    private final List<Ability> allPassives;
    private final List<EncounterChoice> allEncounters;
    private final Map<Integer, EnemyTemplate> enemyTemplates;

    private final List<TextButton> realmButtons = new ArrayList<>();
    private final Map<Element, TextField> rootFields = new EnumMap<>(Element.class);
    private final List<TextButton> encounterFilterButtons = new ArrayList<>();

    private TextField healthField;
    private TextField speedField;
    private TextField activeSearchField;
    private TextField passiveSearchField;
    private TextField encounterSearchField;

    private Label realmSummaryLabel;
    private Label activeHeaderLabel;
    private Label passiveHeaderLabel;
    private Label statusLabel;

    private Table equippedActivesTable;
    private Table activeListTable;
    private Table equippedPassivesTable;
    private Table passiveListTable;
    private Table encounterListTable;
    private Table encounterPreviewTable;

    private int encounterFilter = FILTER_ALL;

    public CombatSandboxScreen(KarmicDesktopApp app, CombatSandboxConfig config) {
        super(app);
        this.config = config;
        this.enemyTemplates = ctx.bootstrap().enemyTemplatesById();
        this.allEncounters = CombatSandboxConfig.allEncounters(ctx.bootstrap());

        List<Ability> actives = new ArrayList<>();
        List<Ability> passives = new ArrayList<>();
        for (Ability ability : ctx.bootstrap().abilities().validEntries()) {
            if (ability.type() == AbilityType.ACTIVE) {
                actives.add(ability);
            } else if (ability.type() == AbilityType.PASSIVE) {
                passives.add(ability);
            }
        }
        Comparator<Ability> byName = Comparator.comparing(
            a -> text().abilityName(a.id()).toLowerCase(Locale.ROOT)
        );
        actives.sort(byName);
        passives.sort(byName);
        this.allActives = List.copyOf(actives);
        this.allPassives = List.copyOf(passives);
    }

    @Override
    protected void build() {
        realmButtons.clear();
        rootFields.clear();
        encounterFilterButtons.clear();

        root.top().left();
        root.add(buildTopBar()).width(UiKit.WIDTH).height(68).row();
        root.add(buildPlayerSetupBar()).width(UiKit.WIDTH - 32).pad(10, 16, 8, 16).row();

        Table columns = new Table();
        columns.top().left();
        columns.add(buildActiveColumn()).width(610).height(848).padRight(16).top();
        columns.add(buildPassiveColumn()).width(610).height(848).padRight(16).top();
        columns.add(buildEncounterColumn()).width(628).height(848).top();
        root.add(columns).pad(0, 16, 12, 16).expand().top();

        refreshAllDynamicSections();
    }

    private Table buildTopBar() {
        Table bar = new Table(kit.skin());
        bar.setBackground(ui().fill(UiSkin.PANEL));
        bar.pad(0, 20, 0, 20);
        bar.add(kit.label(t("sandbox.title"), "large")).left();
        bar.add().expandX();
        bar.add(kit.button(t("sandbox.backToTitle"), "small", app::showTitle)).width(130).height(48).padRight(12);
        bar.add(kit.button(t("title.settings"), "small", this::openSettings)).width(140).height(48).padRight(16);
        bar.add(kit.button(t("sandbox.startFight"), this::startFight)).width(240).height(52);
        return bar;
    }

    private Table buildPlayerSetupBar() {
        Table panel = new Table(kit.skin());
        panel.setBackground(ui().box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 1));
        panel.pad(10, 14, 10, 14).left();

        Table row1 = new Table();
        row1.left();
        row1.add(kit.label(t("sandbox.realm"), "body")).padRight(10);
        for (int level = RealmProgression.MIN_REALM; level <= RealmProgression.MAX_REALM; level++) {
            final int chosen = level;
            TextButton btn = kit.button(Integer.toString(level), "tab", () -> selectRealm(chosen));
            btn.setProgrammaticChangeEvents(false);
            realmButtons.add(btn);
            row1.add(btn).width(48).height(42).padRight(4);
        }
        realmSummaryLabel = kit.label("", "small-muted");
        row1.add(realmSummaryLabel).padLeft(10).padRight(28);

        row1.add(kit.label(t("sandbox.health"), "body")).padRight(8);
        healthField = new TextField(Integer.toString(config.health()), kit.skin());
        row1.add(healthField).width(104).height(42).padRight(4);
        row1.add(kit.button("-10", "small", () -> bumpHealth(-10))).width(54).height(42).padRight(3);
        row1.add(kit.button("+10", "small", () -> bumpHealth(10))).width(54).height(42).padRight(3);
        row1.add(kit.button("+50", "small", () -> bumpHealth(50))).width(54).height(42).padRight(3);
        row1.add(kit.button("+100", "small", () -> bumpHealth(100))).width(64).height(42).padRight(24);

        row1.add(kit.label(t("sandbox.speed"), "body")).padRight(8);
        speedField = new TextField(RunHud.formatNumber(config.speed()), kit.skin());
        row1.add(speedField).width(92).height(42).padRight(4);
        row1.add(kit.button("-5", "small", () -> bumpSpeed(-5))).width(50).height(42).padRight(3);
        row1.add(kit.button("+5", "small", () -> bumpSpeed(5))).width(50).height(42).padRight(3);
        row1.add(kit.button("+10", "small", () -> bumpSpeed(10))).width(54).height(42);
        panel.add(row1).left().expandX().row();

        Table row2 = new Table();
        row2.left().padTop(8);
        row2.add(kit.label(t("sandbox.spiritRoots"), "small")).padRight(10);
        for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
            row2.add(kit.label(text().element(element), "small-muted")).padRight(4);
            TextField field = new TextField(Integer.toString(config.spiritRoot(element)), kit.skin());
            rootFields.put(element, field);
            row2.add(field).width(70).height(38).padRight(10);
        }
        row2.add(kit.button(t("sandbox.reset"), "small", this::resetRoots)).width(84).height(38).padRight(20);
        statusLabel = kit.label("", "small");
        statusLabel.setColor(UiSkin.ACCENT);
        row2.add(statusLabel).left().expandX();
        panel.add(row2).left().expandX();

        return panel;
    }

    private Table buildActiveColumn() {
        Table col = new Table(kit.skin());
        col.setBackground(ui().box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 1));
        col.pad(10).top().left();

        Table header = new Table();
        header.left();
        activeHeaderLabel = kit.label("", "body");
        header.add(activeHeaderLabel).left().expandX();
        header.add(kit.button(t("sandbox.clear"), "small", () -> {
            config.clearActives();
            refreshRealmSummary();
            refreshEquippedActives();
            refreshActiveList();
        })).width(92).height(38);
        col.add(header).growX().padBottom(6).row();

        equippedActivesTable = new Table();
        equippedActivesTable.top().left();
        ScrollPane equippedScroll = new ScrollPane(equippedActivesTable, kit.skin());
        equippedScroll.setFadeScrollBars(false);
        col.add(equippedScroll).growX().height(112).padBottom(8).row();

        activeSearchField = searchField(() -> refreshActiveList());
        col.add(activeSearchField).growX().height(42).padBottom(8).row();

        activeListTable = new Table();
        activeListTable.top().left();
        ScrollPane listScroll = new ScrollPane(activeListTable, kit.skin());
        listScroll.setFadeScrollBars(false);
        listScroll.setScrollingDisabled(true, false);
        col.add(listScroll).grow().row();

        return col;
    }

    private Table buildPassiveColumn() {
        Table col = new Table(kit.skin());
        col.setBackground(ui().box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 1));
        col.pad(10).top().left();

        Table header = new Table();
        header.left();
        passiveHeaderLabel = kit.label("", "body");
        header.add(passiveHeaderLabel).left().expandX();
        header.add(kit.button(t("sandbox.clear"), "small", () -> {
            config.clearPassives();
            refreshRealmSummary();
            refreshEquippedPassives();
            refreshPassiveList();
        })).width(92).height(38);
        col.add(header).growX().padBottom(6).row();

        equippedPassivesTable = new Table();
        equippedPassivesTable.top().left();
        ScrollPane equippedScroll = new ScrollPane(equippedPassivesTable, kit.skin());
        equippedScroll.setFadeScrollBars(false);
        col.add(equippedScroll).growX().height(112).padBottom(8).row();

        passiveSearchField = searchField(() -> refreshPassiveList());
        col.add(passiveSearchField).growX().height(42).padBottom(8).row();

        passiveListTable = new Table();
        passiveListTable.top().left();
        ScrollPane listScroll = new ScrollPane(passiveListTable, kit.skin());
        listScroll.setFadeScrollBars(false);
        listScroll.setScrollingDisabled(true, false);
        col.add(listScroll).grow().row();

        return col;
    }

    private Table buildEncounterColumn() {
        Table col = new Table(kit.skin());
        col.setBackground(ui().box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 1));
        col.pad(10).top().left();

        col.add(kit.label(t("sandbox.encounter"), "body")).left().padBottom(6).row();

        Table filterRow = new Table();
        filterRow.left();
        addEncounterFilterButton(filterRow, t("sandbox.filterAll"), FILTER_ALL, 64);
        int totalFloors = ctx.bootstrap().variables().requireInt("total_floors");
        for (int floor = 1; floor <= totalFloors; floor++) {
            addEncounterFilterButton(filterRow, text().f("sandbox.floorShort", "floor", floor), floor, 54);
        }
        addEncounterFilterButton(filterRow, t("sandbox.filterBoss"), FILTER_BOSS, 76);
        col.add(filterRow).left().padBottom(8).row();

        encounterSearchField = searchField(() -> refreshEncounterList());
        col.add(encounterSearchField).growX().height(42).padBottom(8).row();

        encounterListTable = new Table();
        encounterListTable.top().left();
        ScrollPane listScroll = new ScrollPane(encounterListTable, kit.skin());
        listScroll.setFadeScrollBars(false);
        listScroll.setScrollingDisabled(true, false);
        col.add(listScroll).grow().padBottom(8).row();

        encounterPreviewTable = new Table(kit.skin());
        encounterPreviewTable.setBackground(ui().fill(UiSkin.PANEL_LIGHT));
        encounterPreviewTable.pad(10).top().left();
        col.add(encounterPreviewTable).growX().height(176).row();

        return col;
    }

    private void addEncounterFilterButton(Table row, String label, int filterValue, float width) {
        TextButton button = kit.button(label, "tab", () -> {
            encounterFilter = filterValue;
            updateEncounterFilterButtons();
            refreshEncounterList();
        });
        button.setProgrammaticChangeEvents(false);
        button.setUserObject(filterValue);
        encounterFilterButtons.add(button);
        row.add(button).width(width).height(38).padRight(4);
    }

    private TextField searchField(Runnable onChange) {
        TextField field = new TextField("", kit.skin());
        field.setMessageText(t("sandbox.search"));
        field.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                onChange.run();
            }
        });
        return field;
    }

    // ---------------------------------------------------------------- refresh helpers

    private void refreshAllDynamicSections() {
        updateRealmButtons();
        updateEncounterFilterButtons();
        refreshRealmSummary();
        refreshEquippedActives();
        refreshActiveList();
        refreshEquippedPassives();
        refreshPassiveList();
        refreshEncounterList();
        refreshEncounterPreview();
    }

    private void updateRealmButtons() {
        for (int i = 0; i < realmButtons.size(); i++) {
            realmButtons.get(i).setChecked(RealmProgression.MIN_REALM + i == config.realmLevel());
        }
    }

    private void updateEncounterFilterButtons() {
        for (TextButton button : encounterFilterButtons) {
            button.setChecked(Integer.valueOf(encounterFilter).equals(button.getUserObject()));
        }
    }

    private void refreshRealmSummary() {
        Realm realm = config.realm();
        int qi = ctx.bootstrap().combatConfig().baseQiDrawnForRealm(realm.level());
        realmSummaryLabel.setText(text().f(
            "sandbox.realmSummary",
            "active", config.activeAbilities().size(),
            "activeCap", realm.activeSlots(),
            "passive", config.passiveAbilities().size(),
            "passiveCap", realm.passiveSlots(),
            "qi", qi
        ));
        activeHeaderLabel.setText(text().f(
            "sandbox.actives",
            "count", config.activeAbilities().size(),
            "cap", realm.activeSlots()
        ));
        passiveHeaderLabel.setText(text().f(
            "sandbox.passives",
            "count", config.passiveAbilities().size(),
            "cap", realm.passiveSlots()
        ));
    }

    private void refreshEquippedActives() {
        equippedActivesTable.clearChildren();
        List<Ability> equipped = config.activeAbilities();
        if (equipped.isEmpty()) {
            equippedActivesTable.add(kit.label(t("sandbox.noneEquipped"), "small-muted")).left().pad(6);
            return;
        }
        int col = 0;
        for (Ability ability : equipped) {
            TextButton chip = kit.button("× " + text().abilityName(ability.id()), "small", () -> {
                config.removeActive(ability.id());
                refreshRealmSummary();
                refreshEquippedActives();
                refreshActiveList();
            });
            chip.getLabel().setAlignment(Align.left);
            chip.padLeft(8).padRight(8);
            kit.tip(chip, () -> AbilityViews.tip(this, ability, LiveContext.NONE));
            UiKit.onRightClick(chip, () -> AbilityViews.inspect(this, ability));
            equippedActivesTable.add(chip).width(282).height(44).pad(3).left();
            if (++col % 2 == 0) {
                equippedActivesTable.row();
            }
        }
    }

    private void refreshActiveList() {
        activeListTable.clearChildren();
        String query = activeSearchField == null ? "" : activeSearchField.getText().trim().toLowerCase(Locale.ROOT);
        int cap = config.realm().activeSlots();
        boolean full = config.activeAbilities().size() >= cap;

        for (Ability ability : allActives) {
            String name = text().abilityName(ability.id());
            if (!matchesQuery(query, name, ability.id())) {
                continue;
            }
            boolean equipped = config.hasActive(ability.id());
            String cost = ctx.describer().costText(ability.cost());
            String label = (equipped ? "[✓] " : "") + name + "  (" + cost + ")";
            TextButton rowBtn = kit.button(label, "tab", () -> {
                if (config.hasActive(ability.id())) {
                    config.removeActive(ability.id());
                } else {
                    config.addActive(ability);
                }
                refreshRealmSummary();
                refreshEquippedActives();
                refreshActiveList();
            });
            rowBtn.setProgrammaticChangeEvents(false);
            rowBtn.setChecked(equipped);
            rowBtn.setDisabled(!equipped && full);
            rowBtn.getLabel().setAlignment(Align.left);
            rowBtn.padLeft(10).padRight(10);
            kit.tip(rowBtn, () -> AbilityViews.tip(this, ability, LiveContext.NONE));
            UiKit.onRightClick(rowBtn, () -> AbilityViews.inspect(this, ability));
            activeListTable.add(rowBtn).width(576).height(42).padBottom(4).left().row();
        }
    }

    private void refreshEquippedPassives() {
        equippedPassivesTable.clearChildren();
        if (config.realm().passiveSlots() == 0) {
            equippedPassivesTable.add(kit.label(t("sandbox.noPassiveSlots"), "small-muted")).left().pad(6);
            return;
        }
        List<Ability> equipped = config.passiveAbilities();
        if (equipped.isEmpty()) {
            equippedPassivesTable.add(kit.label(t("sandbox.noneEquipped"), "small-muted")).left().pad(6);
            return;
        }
        int col = 0;
        for (Ability ability : equipped) {
            TextButton chip = kit.button("× " + text().abilityName(ability.id()), "small", () -> {
                config.removePassive(ability.id());
                refreshRealmSummary();
                refreshEquippedPassives();
                refreshPassiveList();
            });
            chip.getLabel().setAlignment(Align.left);
            chip.padLeft(8).padRight(8);
            kit.tip(chip, () -> AbilityViews.tip(this, ability, LiveContext.NONE));
            UiKit.onRightClick(chip, () -> AbilityViews.inspect(this, ability));
            equippedPassivesTable.add(chip).width(282).height(44).pad(3).left();
            if (++col % 2 == 0) {
                equippedPassivesTable.row();
            }
        }
    }

    private void refreshPassiveList() {
        passiveListTable.clearChildren();
        String query = passiveSearchField == null ? "" : passiveSearchField.getText().trim().toLowerCase(Locale.ROOT);
        int cap = config.realm().passiveSlots();
        boolean full = config.passiveAbilities().size() >= cap;

        for (Ability ability : allPassives) {
            String name = text().abilityName(ability.id());
            if (!matchesQuery(query, name, ability.id())) {
                continue;
            }
            boolean equipped = config.hasPassive(ability.id());
            String label = (equipped ? "[✓] " : "") + name;
            TextButton rowBtn = kit.button(label, "tab", () -> {
                if (config.hasPassive(ability.id())) {
                    config.removePassive(ability.id());
                } else {
                    config.addPassive(ability);
                }
                refreshRealmSummary();
                refreshEquippedPassives();
                refreshPassiveList();
            });
            rowBtn.setProgrammaticChangeEvents(false);
            rowBtn.setChecked(equipped);
            rowBtn.setDisabled(!equipped && full);
            rowBtn.getLabel().setAlignment(Align.left);
            rowBtn.padLeft(10).padRight(10);
            kit.tip(rowBtn, () -> AbilityViews.tip(this, ability, LiveContext.NONE));
            UiKit.onRightClick(rowBtn, () -> AbilityViews.inspect(this, ability));
            passiveListTable.add(rowBtn).width(576).height(42).padBottom(4).left().row();
        }
    }

    private void refreshEncounterList() {
        encounterListTable.clearChildren();
        String query = encounterSearchField == null ? "" : encounterSearchField.getText().trim().toLowerCase(Locale.ROOT);
        EncounterChoice current = config.selectedEncounter();

        for (EncounterChoice choice : allEncounters) {
            if (encounterFilter == FILTER_BOSS && !choice.boss()) {
                continue;
            }
            if (encounterFilter > 0 && (choice.boss() || choice.floor() != encounterFilter)) {
                continue;
            }
            String label = formatEncounterLabel(choice);
            if (!matchesQuery(query, label, choice.encounter().name())) {
                continue;
            }
            boolean selected = current != null && current.key().equals(choice.key());
            TextButton rowBtn = kit.button(label, "tab", () -> {
                config.setSelectedEncounter(choice);
                statusLabel.setText("");
                refreshEncounterList();
                refreshEncounterPreview();
            });
            rowBtn.setProgrammaticChangeEvents(false);
            rowBtn.setChecked(selected);
            rowBtn.getLabel().setAlignment(Align.left);
            rowBtn.padLeft(10).padRight(10);
            encounterListTable.add(rowBtn).width(594).height(42).padBottom(4).left().row();
        }
    }

    private void refreshEncounterPreview() {
        encounterPreviewTable.clearChildren();
        EncounterChoice choice = config.selectedEncounter();
        if (choice == null) {
            encounterPreviewTable.add(kit.label(t("sandbox.noEncounter"), "small-muted")).left();
            return;
        }
        encounterPreviewTable.add(kit.label(formatEncounterLabel(choice), "body")).left().padBottom(4).row();
        encounterPreviewTable.add(kit.label(t("sandbox.spawns"), "small-muted")).left().padBottom(4).row();

        Table spawns = new Table();
        spawns.top().left();
        List<EnemySpawn> sorted = new ArrayList<>(choice.encounter().spawns());
        sorted.sort(Comparator.comparingInt(EnemySpawn::slot));
        for (EnemySpawn spawn : sorted) {
            EnemyTemplate template = enemyTemplates.get(spawn.enemyId());
            String name = template != null ? text().enemyName(template.enemyId()) : "#" + spawn.enemyId();
            int hp = template != null ? template.maxHp() : 0;
            String spd = template != null ? RunHud.formatNumber(template.speed()) : "?";
            String line = text().f(
                "sandbox.spawnLine",
                "slot", spawn.slot(),
                "name", name,
                "hp", hp,
                "speed", spd
            );
            spawns.add(kit.label(line, "small")).left().padBottom(2).row();
        }
        ScrollPane scroll = new ScrollPane(spawns, kit.skin());
        scroll.setFadeScrollBars(false);
        encounterPreviewTable.add(scroll).grow().left();
    }

    // ---------------------------------------------------------------- actions

    private void selectRealm(int level) {
        config.setRealmLevel(level);
        updateRealmButtons();
        refreshRealmSummary();
        refreshEquippedActives();
        refreshActiveList();
        refreshEquippedPassives();
        refreshPassiveList();
    }

    private void bumpHealth(int delta) {
        try {
            int current = Integer.parseInt(healthField.getText().trim());
            int updated = (int) Math.max(1L, Math.min(Integer.MAX_VALUE, (long) current + delta));
            healthField.setText(Integer.toString(updated));
            config.setHealth(updated);
            statusLabel.setText("");
        } catch (NumberFormatException ignored) {
            int fallback = Math.max(1, config.health() + delta);
            healthField.setText(Integer.toString(fallback));
            config.setHealth(fallback);
        }
    }

    private void bumpSpeed(double delta) {
        try {
            double current = Double.parseDouble(speedField.getText().trim());
            double updated = Math.max(0.0, current + delta);
            speedField.setText(RunHud.formatNumber(updated));
            config.setSpeed(updated);
            statusLabel.setText("");
        } catch (NumberFormatException ignored) {
            double fallback = Math.max(0.0, config.speed() + delta);
            speedField.setText(RunHud.formatNumber(fallback));
            config.setSpeed(fallback);
        }
    }

    private void resetRoots() {
        config.resetSpiritRoots();
        for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
            TextField field = rootFields.get(element);
            if (field != null) {
                field.setText(Integer.toString(config.spiritRoot(element)));
            }
        }
        statusLabel.setText("");
    }

    private void startFight() {
        int parsedHealth;
        try {
            parsedHealth = Integer.parseInt(healthField.getText().trim());
            if (parsedHealth < 1) {
                statusLabel.setText(t("sandbox.invalidHealth"));
                return;
            }
        } catch (NumberFormatException exception) {
            statusLabel.setText(t("sandbox.invalidHealth"));
            return;
        }

        double parsedSpeed;
        try {
            parsedSpeed = Double.parseDouble(speedField.getText().trim());
            if (!Double.isFinite(parsedSpeed) || parsedSpeed < 0) {
                statusLabel.setText(t("sandbox.invalidSpeed"));
                return;
            }
        } catch (NumberFormatException exception) {
            statusLabel.setText(t("sandbox.invalidSpeed"));
            return;
        }

        EnumMap<Element, Integer> parsedRoots = new EnumMap<>(Element.class);
        for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
            try {
                int value = Integer.parseInt(rootFields.get(element).getText().trim());
                parsedRoots.put(element, RealmProgression.clampSpiritRoot(value));
            } catch (NumberFormatException exception) {
                statusLabel.setText(t("sandbox.invalidRoots"));
                return;
            }
        }

        if (config.selectedEncounter() == null) {
            statusLabel.setText(t("sandbox.noEncounter"));
            return;
        }

        config.setHealth(parsedHealth);
        config.setSpeed(parsedSpeed);
        for (Map.Entry<Element, Integer> entry : parsedRoots.entrySet()) {
            config.setSpiritRoot(entry.getKey(), entry.getValue());
        }
        statusLabel.setText("");
        app.showSandboxCombat(config);
    }

    private String formatEncounterLabel(EncounterChoice choice) {
        String key = choice.boss() ? "sandbox.bossEntry" : "sandbox.encounterEntry";
        return text().f(
            key,
            "floor", choice.floor(),
            "id", choice.encounter().id(),
            "name", choice.encounter().name()
        );
    }

    private static boolean matchesQuery(String query, String primary, String secondary) {
        if (query.isEmpty()) {
            return true;
        }
        return primary.toLowerCase(Locale.ROOT).contains(query)
            || secondary.toLowerCase(Locale.ROOT).contains(query);
    }

    @Override
    protected void onEscape() {
        app.showTitle();
    }
}

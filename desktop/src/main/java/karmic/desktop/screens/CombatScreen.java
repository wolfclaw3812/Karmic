package karmic.desktop.screens;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import karmic.combat.CombatPresentationEvent;
import karmic.combat.CombatSession;
import karmic.combat.CombatSnapshot;
import karmic.combat.CombatSnapshot.CombatOutcome;
import karmic.combat.CombatSnapshot.CombatPhase;
import karmic.combat.CombatSnapshot.LingeringEffectSnapshot;
import karmic.combat.CombatSnapshot.ParticipantSnapshot;
import karmic.combat.CombatSnapshot.StatusSnapshot;
import karmic.combat.EnemyEncounterModels.CombatSide;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.game.AbilityDescriber.LiveContext;
import karmic.desktop.game.AttackEstimator;
import karmic.desktop.game.CombatSandboxConfig;
import karmic.desktop.game.QiPaymentPlanner;
import karmic.desktop.game.TurnOrderPreview;
import karmic.desktop.settings.GameSettings;
import karmic.desktop.ui.PlaceholderBox;
import karmic.desktop.ui.Tip;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.meta.CompletedRunRecord;
import karmic.run.CombatResolution;
import karmic.run.RunPhase;
import karmic.run.RunSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Combat Arena: turn-order strip (far left), player left of centre, enemy grid (right), bottom bar with
 * Active 2×4 | Qi row + selected-Qi tray | Passive 2×2, End Turn above the right end, combat-only speed bar.
 * Results apply instantly; floating Block/HP numbers and turn banners play briefly, scaled by the speed setting.
 */
public final class CombatScreen extends BaseScreen {
    private static final float BOTTOM_BAR_HEIGHT = 340f;
    private static final float SPRITE_PLAYER_W = 260f;
    private static final float SPRITE_PLAYER_H = 300f;
    private static final float SPRITE_ENEMY_W = 170f;
    private static final float SPRITE_ENEMY_H = 140f;
    private static final int ENEMY_COLUMNS = 5;

    final CombatSession combat;
    private final RunSession run;
    private final CombatSandboxConfig sandboxConfig;
    private final Group arena = new Group();
    private final Map<Integer, Vector2> spriteCenters = new HashMap<>();
    private final Map<Integer, PlaceholderBox> sprites = new HashMap<>();
    private final Map<Integer, PlaceholderBox> timelineEntries = new HashMap<>();

    private Ability selected;
    private QiPaymentPlanner planner;
    private Integer selectedTarget;
    private boolean ending;

    public CombatScreen(KarmicDesktopApp app, CombatSession combat) {
        super(app);
        this.combat = combat;
        this.run = app.context().requireRun();
        this.sandboxConfig = null;
    }

    public CombatScreen(KarmicDesktopApp app, CombatSession combat, CombatSandboxConfig sandboxConfig) {
        super(app);
        this.combat = combat;
        this.run = null;
        this.sandboxConfig = sandboxConfig;
    }

    private boolean isSandbox() {
        return sandboxConfig != null;
    }

    private int activeCapacity() {
        return isSandbox() ? sandboxConfig.realm().activeSlots() : run.abilityLoadout().activeCapacity();
    }

    private int passiveCapacity() {
        return isSandbox() ? sandboxConfig.realm().passiveSlots() : run.abilityLoadout().passiveCapacity();
    }

    @Override
    protected void build() {
        arena.clear();
        arena.setSize(UiKit.WIDTH, UiKit.HEIGHT);
        stage.addActor(arena);
        refresh();
        if (combat.phase() == CombatPhase.NOT_STARTED) {
            Gdx.app.postRunnable(() -> DialogueOverlay.play(this, combat.snapshot().preDialogue(), this::startCombat));
        }
    }

    private float speedScale() {
        return ctx.settings().animationSpeed.durationScale();
    }

    private void startCombat() {
        combat.startCombat();
        advanceEnemies();
    }

    /** Runs AI turns instantly, then presents the drained events and checks for combat end. */
    void advanceEnemies() {
        if (combat.phase() == CombatPhase.ENEMY_TURN) {
            combat.runEnemyTurnsUntilPlayerTurnOrEnd();
        }
        clearSelection();
        refresh();
        float delay = present(combat.drainPresentationEvents());
        if (combat.phase() == CombatPhase.ENDED && !ending) {
            ending = true;
            stage.addAction(Actions.sequence(Actions.delay(delay + 0.4f * speedScale()), Actions.run(this::endCombat)));
        }
    }

    // ---------------------------------------------------------------- layout

    private void refresh() {
        kit.hideTip();
        arena.clear();
        spriteCenters.clear();
        sprites.clear();
        timelineEntries.clear();
        CombatSnapshot snapshot = combat.snapshot();
        ParticipantSnapshot player = find(snapshot, 0);
        if (isSandbox()) {
            arena.addActor(sandboxTopBar(player));
        } else {
            arena.addActor(RunHud.topBar(this, run, player.currentHp(), player.maxHp(), () -> MapView.openOverlay(this, run)));
        }
        addSpeedBar();
        addTimeline(snapshot);
        addCombatant(player, 300, 560, SPRITE_PLAYER_W, SPRITE_PLAYER_H, 320);
        List<ParticipantSnapshot> enemies = new ArrayList<>();
        for (ParticipantSnapshot participant : snapshot.participants()) {
            if (!participant.player() && participant.alive()) {
                enemies.add(participant);
            }
        }
        enemies.sort((a, b) -> a.slot() - b.slot());
        for (int i = 0; i < enemies.size(); i++) {
            ParticipantSnapshot enemy = enemies.get(i);
            int index = Math.max(0, enemy.slot() - 1) % 10;
            int column = index % ENEMY_COLUMNS;
            int row = index / ENEMY_COLUMNS;
            float x = 860 + column * 210;
            float y = 760 - row * 300;
            addCombatant(enemy, x, y, SPRITE_ENEMY_W, SPRITE_ENEMY_H, 200);
        }
        addBottomBar(player);
    }

    private void addSpeedBar() {
        Table bar = new Table(kit.skin());
        bar.setBackground(ui().fill(UiSkin.PANEL_LIGHT));
        bar.setBounds(UiKit.WIDTH - 460, UiKit.HEIGHT - RunHud.TOP_BAR_HEIGHT - 54, 460, 50);
        bar.add(kit.label(t("combat.speed"), "small")).padRight(10);
        for (GameSettings.AnimationSpeed speed : GameSettings.AnimationSpeed.values()) {
            TextButton button = kit.button(t("speed." + speed.name().toLowerCase()), "tab", () -> setSpeed(speed));
            button.setProgrammaticChangeEvents(false);
            button.setChecked(ctx.settings().animationSpeed == speed);
            bar.add(button).width(110).height(42).padRight(6);
        }
        arena.addActor(bar);
    }

    private void setSpeed(GameSettings.AnimationSpeed speed) {
        GameSettings updated = ctx.settings().copy();
        updated.animationSpeed = speed;
        try {
            ctx.applySettings(updated);
        } catch (IOException exception) {
            reportError("Settings save failed", exception);
        }
        refresh();
    }

    private void addTimeline(CombatSnapshot snapshot) {
        Table strip = new Table(kit.skin());
        strip.setBackground(ui().fill(UiSkin.PANEL));
        strip.setBounds(0, BOTTOM_BAR_HEIGHT + 10, 180, UiKit.HEIGHT - RunHud.TOP_BAR_HEIGHT - BOTTOM_BAR_HEIGHT - 20);
        strip.top().pad(8);
        strip.add(kit.label(t("combat.turnOrder"), "small")).padBottom(6).row();
        List<Integer> order = TurnOrderPreview.predict(snapshot, 10);
        for (int i = 0; i < order.size(); i++) {
            ParticipantSnapshot participant = find(snapshot, order.get(i));
            if (participant == null) {
                continue;
            }
            PlaceholderBox entry = kit.box(displayName(participant) + "\n" + t("sprite.label"));
            if (i == 0) {
                entry.outline(UiSkin.ACCENT, 4);
            }
            int entityId = participant.entityId();
            UiKit.onHover(entry, () -> highlight(entityId, true), () -> highlight(entityId, false));
            if (!timelineEntries.containsKey(entityId)) {
                timelineEntries.put(entityId, entry);
            }
            strip.add(entry).size(160, 58).padBottom(4).row();
        }
        arena.addActor(strip);
    }

    private void highlight(int entityId, boolean on) {
        PlaceholderBox sprite = sprites.get(entityId);
        if (sprite != null && !isValidTarget(entityId)) {
            sprite.outline(on ? UiSkin.ACCENT : null, 5);
        }
        PlaceholderBox entry = timelineEntries.get(entityId);
        if (entry != null) {
            entry.fill(on ? MapView.CURRENT_FILL : UiSkin.BOX);
        }
    }

    private void addCombatant(ParticipantSnapshot participant, float x, float y, float width, float height, float infoWidth) {
        int entityId = participant.entityId();
        boolean target = isValidTarget(entityId);
        PlaceholderBox sprite = kit.box(t("sprite.label") + "\n" + displayName(participant), "body-dark");
        sprite.setBounds(x, y, width, height);
        if (target) {
            sprite.outline(entityId == (selectedTarget == null ? -1 : selectedTarget) ? UiSkin.ACCENT : UiSkin.OUTLINE_GREEN, 6);
            Label arrow = kit.label("▼", "large");
            arrow.setColor(entityId == (selectedTarget == null ? -1 : selectedTarget) ? UiSkin.ACCENT : UiSkin.OUTLINE_GREEN);
            arrow.pack();
            arrow.setPosition(x + width / 2 - arrow.getWidth() / 2, y + height + 4);
            arrow.setTouchable(Touchable.disabled);
            arena.addActor(arrow);
        }
        UiKit.onClick(sprite, () -> onCombatantClicked(entityId));
        if (!participant.player()) {
            UiKit.onRightClick(sprite, () -> AbilityViews.inspectEnemy(this, participant));
        }
        UiKit.onHover(sprite, () -> highlightTimeline(entityId, true), () -> highlightTimeline(entityId, false));
        kit.tip(sprite, () -> combatantTip(participant));
        arena.addActor(sprite);
        sprites.put(entityId, sprite);
        spriteCenters.put(entityId, new Vector2(x + width / 2, y + height / 2));

        Table info = new Table(kit.skin());
        info.top().left();
        info.add(kit.label(displayName(participant), "small")).left().colspan(2).row();
        info.add(hpBar(participant, infoWidth - 50)).width(infoWidth - 50).height(26).left();
        info.add(blockBox(participant)).width(44).height(26).padLeft(6).left().row();
        Table statuses = new Table();
        statuses.left();
        int count = 0;
        for (StatusSnapshot status : participant.statuses()) {
            statuses.add(statusIcon(status.statusId(), status.stacks())).size(46, 40).padRight(3);
            if (++count % 4 == 0) {
                statuses.row();
            }
        }
        for (LingeringEffectSnapshot effect : participant.lingeringEffects()) {
            statuses.add(statusIcon(effect.effectId(), effect.stacks())).size(46, 40).padRight(3);
            if (++count % 4 == 0) {
                statuses.row();
            }
        }
        info.add(statuses).left().colspan(2).padTop(4);
        info.setBounds(x, y - 130, infoWidth, 124);
        arena.addActor(info);
    }

    private void highlightTimeline(int entityId, boolean on) {
        PlaceholderBox entry = timelineEntries.get(entityId);
        if (entry != null) {
            entry.fill(on ? MapView.CURRENT_FILL : UiSkin.BOX);
        }
    }

    private Table hpBar(ParticipantSnapshot participant, float width) {
        Table bar = new Table(kit.skin());
        bar.setBackground(ui().fill(UiSkin.PANEL_LIGHT));
        float ratio = participant.maxHp() <= 0 ? 0 : Math.max(0f, participant.currentHp() / (float) participant.maxHp());
        Table fill = new Table();
        fill.setBackground(ui().fill(UiSkin.HP));
        com.badlogic.gdx.scenes.scene2d.ui.Stack stack = new com.badlogic.gdx.scenes.scene2d.ui.Stack();
        Table fillHolder = new Table();
        fillHolder.left();
        fillHolder.add(fill).width(width * ratio).height(26);
        stack.add(fillHolder);
        stack.add(UiKit.centered(kit.label(participant.currentHp() + " / " + participant.maxHp(), "small")));
        bar.add(stack).grow();
        return bar;
    }

    private Table blockBox(ParticipantSnapshot participant) {
        Table box = new Table(kit.skin());
        box.setBackground(ui().fill(UiSkin.BLOCK));
        box.add(UiKit.centered(kit.label(Integer.toString(participant.block()), "small-dark"))).grow();
        return box;
    }

    private PlaceholderBox statusIcon(String id, int stacks) {
        PlaceholderBox icon = kit.box(abbreviate(text().keywordName(id)));
        icon.clearChildren();
        icon.add(kit.label(abbreviate(text().keywordName(id)), icon.textStyle("small"))).expand().top().left();
        icon.row();
        icon.add(kit.label(Integer.toString(stacks), icon.textStyle("small"))).right().bottom();
        kit.tip(icon, () -> new Tip(text().keywordName(id) + " ×" + stacks, List.of(), List.of(id)));
        return icon;
    }

    private static String abbreviate(String name) {
        return name.length() <= 3 ? name : name.substring(0, 3);
    }

    private Tip combatantTip(ParticipantSnapshot participant) {
        if (selected != null && isValidTarget(participant.entityId())) {
            return Tip.of(t("combat.preview"), previewText(participant));
        }
        return null;
    }

    private String previewText(ParticipantSnapshot target) {
        ParticipantSnapshot actor = find(combat.snapshot(), 0);
        int total = 0;
        boolean anyAttack = false;
        for (EffectInvocation effect : selected.effects()) {
            if ("attack".equals(effect.effectId())) {
                anyAttack = true;
                Object amount = effect.params().get("amount");
                double base = amount instanceof Number number ? number.doubleValue() : 0;
                total += AttackEstimator.estimate(base, combat.player().abilityPotencyMultiplier(selected.id()),
                    actor, target, ctx.bootstrap().combatConfig());
            }
        }
        return anyAttack ? text().f("combat.willDeal", "amount", total) : t("combat.noDamage");
    }

    // ---------------------------------------------------------------- bottom bar

    private void addBottomBar(ParticipantSnapshot player) {
        Table background = new Table(kit.skin());
        background.setBackground(ui().box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 2));
        background.setBounds(0, 0, UiKit.WIDTH, BOTTOM_BAR_HEIGHT);
        arena.addActor(background);

        boolean playerTurn = combat.phase() == CombatPhase.AWAITING_PLAYER_ACTION;
        List<Ability> actives = combat.player().activeAbilities();
        for (int i = 0; i < 8; i++) {
            float x = 20 + (i % 4) * 172;
            float y = i < 4 ? 180 : 24;
            if (i < actives.size()) {
                arena.addActor(activeTile(actives.get(i), i, x, y, playerTurn));
            } else {
                PlaceholderBox empty = kit.box(i < activeCapacity() ? t("loadout.empty") : t("loadout.locked"))
                    .fill(UiSkin.PANEL_LIGHT);
                empty.setBounds(x, y, 160, 136);
                arena.addActor(empty);
            }
        }

        addQiZone(player);

        List<Ability> passives = combat.player().passiveAbilities();
        for (int i = 0; i < 4; i++) {
            float x = 1500 + (i % 2) * 172;
            float y = i < 2 ? 180 : 24;
            PlaceholderBox tile;
            if (i < passives.size()) {
                Ability passive = passives.get(i);
                tile = AbilityViews.tile(this, passive, () -> liveContext(passive), true);
            } else {
                tile = kit.box(i < passiveCapacity() ? t("loadout.empty") : t("loadout.locked"))
                    .fill(UiSkin.PANEL_LIGHT);
            }
            tile.setBounds(x, y, 160, 136);
            arena.addActor(tile);
        }

        TextButton endTurn = kit.button(t("combat.endTurn"), this::endTurn);
        endTurn.setDisabled(!playerTurn);
        endTurn.setBounds(UiKit.WIDTH - 300, BOTTOM_BAR_HEIGHT + 14, 280, 80);
        arena.addActor(endTurn);
    }

    private PlaceholderBox activeTile(Ability ability, int index, float x, float y, boolean playerTurn) {
        PlaceholderBox tile = AbilityViews.tile(this, ability, () -> liveContext(ability), true);
        tile.text((index + 1) + ". " + tile.label().getText());
        boolean withinLimits = combat.isPlayerAbilityWithinUseLimits(ability.id());
        boolean affordable = combat.player().qiPool().canAfford(ability.cost());
        boolean hasTargets = !combat.playerTargetOptions(ability.id()).isEmpty();
        boolean usable = playerTurn && withinLimits && affordable && hasTargets;
        tile.disabled(!withinLimits || !affordable);
        if (selected != null && selected.id().equals(ability.id())) {
            tile.outline(UiSkin.ACCENT, 6);
        } else if (playerTurn && combat.playerBonusConditionsSatisfied(ability.id(), selectedTarget)) {
            tile.outline(UiSkin.OUTLINE_WHITE, 6);
        }
        if (usable) {
            UiKit.onClick(tile, () -> select(ability));
        }
        tile.setBounds(x, y, 160, 136);
        return tile;
    }

    private LiveContext liveContext(Ability ability) {
        CombatSnapshot snapshot = combat.snapshot();
        ParticipantSnapshot target = selectedTarget == null ? null : find(snapshot, selectedTarget);
        double potency = ability == null ? 1.0 : combat.player().abilityPotencyMultiplier(ability.id());
        Map<karmic.engine.EngineContracts.SpiritCategory, Integer> spirits = Map.of(
            karmic.engine.EngineContracts.SpiritCategory.SUBLIMITY,
            combat.player().spiritStacks(karmic.engine.EngineContracts.SpiritCategory.SUBLIMITY),
            karmic.engine.EngineContracts.SpiritCategory.ADAMANCE,
            combat.player().spiritStacks(karmic.engine.EngineContracts.SpiritCategory.ADAMANCE),
            karmic.engine.EngineContracts.SpiritCategory.TRANSCENDANCE,
            combat.player().spiritStacks(karmic.engine.EngineContracts.SpiritCategory.TRANSCENDANCE)
        );
        return new LiveContext(find(snapshot, 0), target, ctx.bootstrap().combatConfig(), potency,
            snapshot.participants(), spirits, combat.maxSingleEnemyHpLoss());
    }

    private void addQiZone(ParticipantSnapshot player) {
        Table zone = new Table(kit.skin());
        zone.setBounds(720, 10, 760, BOTTOM_BAR_HEIGHT - 20);
        zone.top();
        zone.add(kit.label(t("combat.qiPool"), "small")).left().colspan(5).row();
        for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
            int amount = planner == null ? player.qiPool().getOrDefault(element, 0) : planner.remaining(element);
            PlaceholderBox orb = qiBox(element, amount, false);
            if (planner != null && planner.canAdd(element)) {
                UiKit.onClick(orb, () -> {
                    if (planner.add(element)) {
                        refresh();
                    }
                });
            }
            zone.add(orb).size(130, 96).pad(4);
        }
        zone.row();
        zone.add(kit.label(selected == null ? t("combat.selectAbility")
            : text().f("combat.selectedQi", "cost", ctx.describer().costText(selected.cost())), "small"))
            .left().colspan(5).padTop(4).row();
        for (Element element : QiPaymentPlanner.DISPLAY_ORDER) {
            int amount = planner == null ? 0 : planner.selectedAmount(element);
            PlaceholderBox orb = qiBox(element, amount, true);
            if (planner != null && amount > 0) {
                UiKit.onClick(orb, () -> {
                    planner.remove(element);
                    refresh();
                });
            }
            zone.add(orb).size(130, 70).pad(4);
        }
        zone.row();
        Table actions = new Table();
        TextButton confirm = kit.button(t("ui.confirm"), this::confirm);
        confirm.setDisabled(!canConfirm());
        actions.add(confirm).width(220).height(56).padRight(12);
        TextButton cancel = kit.button(t("ui.cancel"), () -> {
            clearSelection();
            refresh();
        });
        cancel.setDisabled(selected == null);
        actions.add(cancel).width(220).height(56);
        zone.add(actions).colspan(5).padTop(4);
        arena.addActor(zone);
    }

    private PlaceholderBox qiBox(Element element, int amount, boolean tray) {
        PlaceholderBox box = kit.box(text().element(element));
        if (tray) {
            box.fill(UiSkin.PANEL_LIGHT);
        }
        box.clearChildren();
        box.add(kit.label(text().element(element), box.textStyle("small"))).expand().top().left().row();
        box.add(kit.label(Integer.toString(amount), box.textStyle("body"))).right().bottom();
        return box;
    }

    // ---------------------------------------------------------------- interaction

    private void select(Ability ability) {
        if (selected != null && selected.id().equals(ability.id())) {
            clearSelection();
            refresh();
            return;
        }
        selected = ability;
        planner = new QiPaymentPlanner(ability.cost(), combat.player().qiPool().snapshot(),
            ctx.bootstrap().combatConfig().maxQiPerElement());
        List<Integer> targets = singleTargets();
        selectedTarget = targets.isEmpty() ? null : targets.get(0);
        refresh();
    }

    private boolean needsTarget() {
        return selected != null && (selected.targetingRules().contains(TargetingRule.TARGET_ENEMY)
            || selected.targetingRules().contains(TargetingRule.TARGET_ALLY));
    }

    private List<Integer> singleTargets() {
        List<Integer> targets = new ArrayList<>();
        if (!needsTarget()) {
            return targets;
        }
        for (List<Integer> option : combat.playerTargetOptions(selected.id())) {
            if (option.size() == 1) {
                targets.add(option.get(0));
            }
        }
        return targets;
    }

    private boolean isValidTarget(int entityId) {
        return singleTargets().contains(entityId);
    }

    private void onCombatantClicked(int entityId) {
        if (isValidTarget(entityId)) {
            selectedTarget = entityId;
            refresh();
        }
    }

    private boolean canConfirm() {
        return selected != null
            && combat.phase() == CombatPhase.AWAITING_PLAYER_ACTION
            && planner.isValid()
            && (!needsTarget() || selectedTarget != null);
    }

    private void confirm() {
        if (!canConfirm()) {
            return;
        }
        try {
            combat.activatePlayerAbility(selected.id(), needsTarget() ? selectedTarget : null, planner.selected());
        } catch (RuntimeException exception) {
            reportError("Ability failed", exception);
            return;
        }
        advanceEnemies();
    }

    private void endTurn() {
        if (combat.phase() != CombatPhase.AWAITING_PLAYER_ACTION) {
            return;
        }
        combat.endPlayerTurn();
        advanceEnemies();
    }

    private void clearSelection() {
        selected = null;
        planner = null;
        selectedTarget = null;
    }

    @Override
    protected void onEscape() {
        if (selected != null) {
            clearSelection();
            refresh();
        } else if (isSandbox()) {
            openSandboxPause();
        } else {
            PauseMenu.open(this);
        }
    }

    @Override
    protected boolean onKey(int keycode) {
        if (keycode >= Input.Keys.NUM_1 && keycode <= Input.Keys.NUM_8) {
            int index = keycode - Input.Keys.NUM_1;
            List<Ability> actives = combat.player().activeAbilities();
            if (index < actives.size() && combat.phase() == CombatPhase.AWAITING_PLAYER_ACTION
                && combat.isPlayerAbilityWithinUseLimits(actives.get(index).id())
                && combat.player().qiPool().canAfford(actives.get(index).cost())) {
                select(actives.get(index));
            }
            return true;
        }
        if (keycode == Input.Keys.LEFT || keycode == Input.Keys.RIGHT) {
            List<Integer> targets = singleTargets();
            if (!targets.isEmpty()) {
                int current = selectedTarget == null ? -1 : targets.indexOf(selectedTarget);
                int step = keycode == Input.Keys.RIGHT ? 1 : -1;
                selectedTarget = targets.get(Math.floorMod(current + step, targets.size()));
                refresh();
            }
            return true;
        }
        if (keycode == Input.Keys.ENTER || keycode == Input.Keys.NUMPAD_ENTER) {
            if (needsTarget() && selectedTarget == null && !singleTargets().isEmpty()) {
                selectedTarget = singleTargets().get(0);
            }
            confirm();
            return true;
        }
        if (keycode == Input.Keys.LEFT_BRACKET) {
            setSpeed(ctx.settings().animationSpeed.slower());
            return true;
        }
        if (keycode == Input.Keys.RIGHT_BRACKET) {
            setSpeed(ctx.settings().animationSpeed.faster());
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- presentation

    /**
     * Floating numbers and turn banners for an event batch; returns the total presentation time. Long batches
     * (many enemy turns resolved at once) only present their tail so the player never waits on a backlog.
     */
    private float present(List<CombatPresentationEvent> events) {
        float scale = speedScale();
        float delay = 0f;
        float step = 0.18f * scale;
        float maxDelay = 3.5f * scale;
        int firstPresented = Math.max(0, events.size() - 40);
        int bannersLeft = 0;
        for (int i = firstPresented; i < events.size(); i++) {
            if (events.get(i) instanceof CombatPresentationEvent.TurnStarted) {
                bannersLeft++;
            }
        }
        int bannersToSkip = Math.max(0, bannersLeft - 2);
        CombatSnapshot snapshot = combat.snapshot();
        for (int i = firstPresented; i < events.size() && delay <= maxDelay; i++) {
            CombatPresentationEvent event = events.get(i);
            switch (event) {
                case CombatPresentationEvent.TurnStarted turn -> {
                    if (bannersToSkip > 0) {
                        bannersToSkip--;
                        continue;
                    }
                    ParticipantSnapshot actor = find(snapshot, turn.actorEntityId());
                    String banner = turn.actorEntityId() == 0
                        ? t("combat.yourTurn")
                        : text().f("combat.enemyTurn", "name", actor == null ? "?" : displayName(actor));
                    kit.banner(banner, delay, scale);
                    delay += 0.9f * scale;
                }
                case CombatPresentationEvent.DamageApplied damage -> {
                    Vector2 at = centerOf(damage.targetEntityId());
                    if (damage.blockedDamage() > 0) {
                        kit.floatText("-" + damage.blockedDamage() + " " + t("combat.blockShort"), UiSkin.BLOCK,
                            at.x - 50, at.y, delay, scale);
                    }
                    if (damage.hpDamage() > 0) {
                        kit.floatText("-" + damage.hpDamage(), UiSkin.HP, at.x + 40, at.y + 10, delay, scale);
                    }
                    delay += step;
                }
                case CombatPresentationEvent.Healed healed -> {
                    Vector2 at = centerOf(healed.targetEntityId());
                    kit.floatText("+" + healed.amount(), UiSkin.HEAL, at.x, at.y, delay, scale);
                    delay += step;
                }
                case CombatPresentationEvent.BlockGained block -> {
                    Vector2 at = centerOf(block.targetEntityId());
                    kit.floatText("+" + block.amount() + " " + t("combat.blockShort"), UiSkin.BLOCK, at.x, at.y + 40,
                        delay, scale);
                    delay += step;
                }
                case CombatPresentationEvent.StatusApplied status -> {
                    Vector2 at = centerOf(status.targetEntityId());
                    kit.floatText("+" + status.addedStacks() + " " + text().keywordName(status.statusId()),
                        Color.WHITE, at.x, at.y - 40, delay, scale);
                    delay += step;
                }
                default -> {}
            }
        }
        return delay;
    }

    private Vector2 centerOf(int entityId) {
        Vector2 known = spriteCenters.get(entityId);
        return known != null ? known : new Vector2(UiKit.WIDTH * 0.7f, UiKit.HEIGHT * 0.6f);
    }

    private void endCombat() {
        boolean victory = combat.outcome() == CombatOutcome.VICTORY;
        kit.banner(victory ? t("combat.victory") : t("combat.defeat"), 0f, Math.max(1f, speedScale()));
        stage.addAction(Actions.sequence(Actions.delay(1.1f * Math.max(1f, speedScale())), Actions.run(() -> {
            if (isSandbox()) {
                showSandboxResult(victory);
                return;
            }
            CombatResolution resolution = combat.toCombatResolution();
            run.resolveCombat(resolution);
            if (run.phase() == RunPhase.COMPLETED) {
                try {
                    CompletedRunRecord record = ctx.completeRun();
                    app.showSummary(record);
                } catch (IOException exception) {
                    reportError("Saving completed run failed", exception);
                }
                return;
            }
            save();
            DialogueOverlay.play(this, combat.snapshot().postDialogue(), app::showRun);
        })));
    }

    private Table sandboxTopBar(ParticipantSnapshot player) {
        Table bar = new Table(kit.skin());
        bar.setBackground(ui().fill(UiSkin.PANEL));
        bar.setBounds(0, UiKit.HEIGHT - RunHud.TOP_BAR_HEIGHT, UiKit.WIDTH, RunHud.TOP_BAR_HEIGHT);
        bar.pad(0, 20, 0, 20);
        bar.add(kit.label(t("sandbox.title"), "body")).padRight(28);
        bar.add(kit.label(text().f("hud.realm", "realm", sandboxConfig.realmLevel()))).padRight(28);
        bar.add(kit.label(text().f("hud.hp", "hp", player.currentHp(), "max", player.maxHp()))).padRight(28);
        bar.add(kit.label(t("sandbox.speed") + ": " + RunHud.formatNumber(player.speed()))).padRight(28);
        if (sandboxConfig.selectedEncounter() != null) {
            bar.add(kit.label(sandboxConfig.selectedEncounter().encounter().name(), "small-muted"));
        }
        bar.add().expandX();
        bar.add(kit.button(t("sandbox.rematch"), "small", () -> app.showSandboxCombat(sandboxConfig)))
            .height(48).width(140).padRight(12);
        bar.add(kit.button(t("sandbox.setup"), "small", app::showCombatSandbox))
            .height(48).width(130).padRight(12);
        bar.add(kit.button(t("hud.settings"), "small", this::openSandboxPause))
            .height(48).width(140);
        return bar;
    }

    private void openSandboxPause() {
        Table panel = kit.panel();
        panel.defaults().width(420).height(64).pad(8);
        panel.add(kit.label(t("sandbox.pauseTitle"), "large")).height(56).row();
        UiKit.Modal[] modal = new UiKit.Modal[1];
        panel.add(kit.button(t("pause.resume"), () -> modal[0].close())).row();
        panel.add(kit.button(t("sandbox.rematch"), () -> app.showSandboxCombat(sandboxConfig))).row();
        panel.add(kit.button(t("sandbox.backToSetup"), app::showCombatSandbox)).row();
        panel.add(kit.button(t("pause.settings"), this::openSettings)).row();
        panel.add(kit.button(t("summary.returnToTitle"), app::showTitle)).row();
        modal[0] = kit.modal(panel, true, true, null);
    }

    private void showSandboxResult(boolean victory) {
        Table panel = kit.panel();
        panel.defaults().pad(8);
        panel.add(kit.label(victory ? t("sandbox.resultVictory") : t("sandbox.resultDefeat"), "large"))
            .colspan(2).padBottom(16).row();
        panel.add(kit.button(t("sandbox.rematch"), () -> app.showSandboxCombat(sandboxConfig)))
            .width(240).height(64);
        panel.add(kit.button(t("sandbox.backToSetup"), app::showCombatSandbox))
            .width(260).height(64);
        kit.modal(panel, false, false, null);
    }

    // ---------------------------------------------------------------- helpers

    private String displayName(ParticipantSnapshot participant) {
        if (participant.player()) {
            return t("combat.you");
        }
        return participant.enemyTemplateId() != null
            ? text().enemyName(participant.enemyTemplateId())
            : participant.name();
    }

    private static ParticipantSnapshot find(CombatSnapshot snapshot, int entityId) {
        for (ParticipantSnapshot participant : snapshot.participants()) {
            if (participant.entityId() == entityId) {
                return participant;
            }
        }
        return null;
    }

    static boolean isEnemy(ParticipantSnapshot participant) {
        return participant.side() == CombatSide.ENEMY_SIDE;
    }
}

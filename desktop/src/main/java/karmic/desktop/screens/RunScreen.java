package karmic.desktop.screens;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.DragAndDrop;
import karmic.combat.CombatSession;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.ui.PlaceholderBox;
import karmic.desktop.ui.Tip;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.NonAbilityReward;
import karmic.engine.EngineContracts.Reward;
import karmic.map.FloorMapGenerator.Node;
import karmic.meta.CompletedRunRecord;
import karmic.run.EncounterResolution;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import karmic.run.RewardQuality;
import karmic.run.RewardSelector;
import karmic.run.RunPhase;
import karmic.run.RunSession;
import karmic.run.RealmProgression;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Out-of-combat run screen: floor map, HUD, cultivation/Breakthrough (bottom-left), extendable loadout panel
 * (bottom, drag to reorder), and node flows (reward modal with slot overwrite, events, recovery, combat hand-off).
 */
public final class RunScreen extends BaseScreen {
    static boolean loadoutOpen;

    private RunSession run;
    private UiKit.Modal rewardModal;
    private TextButton showRewardButton;

    public RunScreen(KarmicDesktopApp app) {
        super(app);
    }

    @Override
    protected void build() {
        run = ctx.requireRun();
        if (run.phase() == RunPhase.COMPLETED) {
            Gdx.app.postRunnable(this::finishRun);
            return;
        }
        RunHud.addTopBar(this, run, () -> {});

        Actor map = MapView.build(this, run, UiKit.WIDTH, UiKit.HEIGHT - RunHud.TOP_BAR_HEIGHT - 130, this::enterNode);
        map.setPosition(0, 130);
        stage.addActor(map);

        addCultivation();
        addLoadoutPanel();
        Gdx.app.postRunnable(this::resumePhase);
    }

    @Override
    protected void onEscape() {
        PauseMenu.open(this);
    }

    private void addCultivation() {
        Table box = new Table(kit.skin());
        box.setBackground(ui().box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 2));
        box.setBounds(20, 20, 560, 96);
        int level = run.realm().level();
        if (level >= RealmProgression.MAX_REALM) {
            box.add(kit.label(t("hud.maxRealm"))).left().expandX();
        } else {
            int next = ctx.bootstrap().runConfig().thresholdForRealm(level + 1);
            box.add(kit.label(text().f("hud.cultivation", "current", run.cultivationPoints(), "next", next,
                "realm", level + 1))).left().expandX().row();
            float progress = Math.min(1f, run.cultivationPoints() / (float) Math.max(1, next));
            Table bar = new Table();
            bar.setBackground(ui().fill(UiSkin.PANEL_LIGHT));
            Table fill = new Table();
            fill.setBackground(ui().fill(UiSkin.ACCENT));
            bar.add(fill).width(500 * progress).height(14).left().expandX();
            box.add(bar).width(500).height(14).left().padTop(6);
        }
        stage.addActor(box);
        if (run.canBreakthrough()) {
            TextButton breakthrough = kit.button(t("hud.breakthrough"), this::breakthrough);
            breakthrough.setBounds(20, 124, 260, 72);
            stage.addActor(breakthrough);
        }
    }

    private void addLoadoutPanel() {
        float panelX = 620;
        float panelWidth = 1280;
        TextButton toggle = kit.button(loadoutOpen ? t("loadout.hide") : t("loadout.show"), "small", () -> {
            loadoutOpen = !loadoutOpen;
            rebuild();
        });
        toggle.setBounds(panelX + panelWidth / 2f - 130, loadoutOpen ? 330 : 20, 260, 56);
        if (!loadoutOpen) {
            stage.addActor(toggle);
            return;
        }
        Table panel = loadoutTable(null, null);
        panel.setBounds(panelX, 0, panelWidth, 320);
        stage.addActor(panel);
        stage.addActor(toggle);
    }

    /**
     * Loadout slots: Active row then Passive row. In reward mode ({@code offered != null}), matching-type slots
     * are outlined white and clicking one claims the reward there; otherwise tiles drag to reorder.
     */
    private Table loadoutTable(Ability offered, Runnable afterClaim) {
        Table panel = new Table(kit.skin());
        panel.setBackground(ui().box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 2));
        panel.pad(14).defaults().pad(5);
        DragAndDrop dragAndDrop = new DragAndDrop();
        for (AbilityType type : AbilityType.values()) {
            List<Ability> equipped = type == AbilityType.ACTIVE
                ? run.abilityLoadout().activeAbilities()
                : run.abilityLoadout().passiveAbilities();
            int capacity = type == AbilityType.ACTIVE
                ? run.abilityLoadout().activeCapacity()
                : run.abilityLoadout().passiveCapacity();
            Table row = new Table();
            row.add(kit.label(t("loadout." + type.name().toLowerCase()), "small")).width(120).left();
            List<PlaceholderBox> filled = new ArrayList<>();
            for (int slot = 0; slot < Math.max(capacity, 1); slot++) {
                PlaceholderBox box;
                if (slot < equipped.size()) {
                    Ability equippedAbility = equipped.get(slot);
                    box = AbilityViews.tile(this, equippedAbility, () -> runLiveContext(equippedAbility), true);
                    filled.add(box);
                } else {
                    box = kit.box(slot < capacity ? t("loadout.empty") : t("loadout.locked")).fill(UiSkin.PANEL_LIGHT);
                    box.label().setStyle(kit.skin().get("small-muted", com.badlogic.gdx.scenes.scene2d.ui.Label.LabelStyle.class));
                }
                if (offered != null) {
                    boolean matching = offered.type() == type && slot < capacity;
                    if (matching) {
                        box.outline(UiSkin.OUTLINE_WHITE, 5);
                        int index = slot;
                        boolean overwrite = slot < equipped.size();
                        UiKit.onClick(box, () -> chooseSlot(offered, overwrite ? index : null, afterClaim));
                    } else {
                        box.disabled(true);
                    }
                }
                row.add(box).size(130, 100).pad(4);
            }
            if (offered == null && filled.size() > 1) {
                enableReorder(dragAndDrop, type, filled);
            }
            panel.add(row).left().row();
        }
        if (offered == null) {
            panel.add(kit.label(t("loadout.dragHint"), "small-muted")).left();
        }
        return panel;
    }

    private void enableReorder(DragAndDrop dragAndDrop, AbilityType type, List<PlaceholderBox> tiles) {
        for (int i = 0; i < tiles.size(); i++) {
            PlaceholderBox tile = tiles.get(i);
            int from = i;
            dragAndDrop.addSource(new DragAndDrop.Source(tile) {
                @Override
                public DragAndDrop.Payload dragStart(com.badlogic.gdx.scenes.scene2d.InputEvent event, float x, float y,
                                                     int pointer) {
                    kit.hideTip();
                    DragAndDrop.Payload payload = new DragAndDrop.Payload();
                    payload.setObject(from);
                    PlaceholderBox ghost = kit.box(tile.label().getText().toString());
                    ghost.setSize(130, 100);
                    payload.setDragActor(ghost);
                    return payload;
                }
            });
            dragAndDrop.addTarget(new DragAndDrop.Target(tile) {
                @Override
                public boolean drag(DragAndDrop.Source source, DragAndDrop.Payload payload, float x, float y,
                                    int pointer) {
                    return true;
                }

                @Override
                public void drop(DragAndDrop.Source source, DragAndDrop.Payload payload, float x, float y,
                                 int pointer) {
                    int source1 = (Integer) payload.getObject();
                    if (source1 != from) {
                        run.reorderAbility(type, source1, from);
                        save();
                        Gdx.app.postRunnable(RunScreen.this::rebuild);
                    }
                }
            });
        }
    }

    private void enterNode(String nodeId) {
        if (kit.hasModal() || !run.canManage()) {
            return;
        }
        if (!run.isCombatNodeAvailable(nodeId)) {
            kit.message(t("map.unavailableBody"));
            return;
        }
        int hpBefore = run.currentHp();
        Node node = run.currentFloorMap().findNode(nodeId).orElseThrow();
        try {
            run.enterNode(nodeId);
        } catch (RuntimeException exception) {
            reportError("Cannot enter node", exception);
            return;
        }
        save();
        rebuild();
        if (node.category() == NodeCategory.RECOVERY && run.phase() != RunPhase.COMPLETED) {
            kit.message(text().f("recovery.healed", "amount", run.currentHp() - hpBefore));
        }
    }

    /** Resumes whatever the run is waiting on (reward claim, event, combat) after (re)building the screen. */
    private void resumePhase() {
        if (kit.hasModal()) {
            return;
        }
        switch (run.phase()) {
            case AWAITING_REWARD_CLAIM -> openRewardModal();
            case RESOLVING_NODE -> resumeNode();
            case COMPLETED -> finishRun();
            case BETWEEN_NODES -> {}
        }
    }

    private void resumeNode() {
        Node node = run.currentFloorMap().findNode(run.currentNodeId()).orElseThrow();
        boolean triggered = run.pendingTriggeredEnemyEncounter().isPresent();
        if ((node.category() != null && node.category().isCombat()) || triggered) {
            try {
                CombatSession combat = ctx.bootstrap().createCombatSession(run);
                app.showCombat(combat);
            } catch (RuntimeException exception) {
                reportError("Cannot start combat", exception);
            }
        } else if (node.category() == NodeCategory.ENCOUNTER || run.revealedEncounter(run.currentNodeId()).isPresent()) {
            run.revealedEncounter(run.currentNodeId()).ifPresent(this::openEncounter);
        }
    }

    private void openEncounter(NonCombatEncounterDefinition encounter) {
        DialogueOverlay.play(this, encounter.preDialogue(), () -> showEncounterChoices(encounter));
    }

    /** Slay-the-Spire-style event: illustration left; prompt and vertically stacked choices on the right. */
    void showEncounterChoices(NonCombatEncounterDefinition encounter) {
        Table panel = kit.panel();
        panel.add(kit.label(encounter.name(), "large")).left().colspan(2).padBottom(16).row();
        panel.add(kit.box(t("event.illustration") + ": " + encounter.name(), "large-dark")).size(620, 620).padRight(32);
        Table right = new Table();
        right.top().defaults().width(700).left();
        right.add(kit.wrapped(encounter.decision().prompt(), "body")).padBottom(30).row();
        UiKit.Modal[] modal = new UiKit.Modal[1];
        for (EncounterOption option : encounter.decision().options()) {
            TextButton choice = kit.button(option.label(), () -> {
                modal[0].close();
                chooseOption(encounter, option);
            });
            choice.getLabel().setWrap(true);
            kit.tip(choice, () -> optionTip(option));
            right.add(choice).height(84).padTop(12).row();
        }
        panel.add(right).top();
        modal[0] = kit.modal(panel, false, false, null);
    }

    private Tip optionTip(EncounterOption option) {
        List<String> lines = new ArrayList<>();
        option.effects().forEach(effect -> lines.add(t("event.effect") + ": " + effect.id()));
        return lines.isEmpty() ? null : new Tip(t("event.consequences"), lines, List.of());
    }

    private void chooseOption(NonCombatEncounterDefinition encounter, EncounterOption option) {
        EncounterResolution resolution;
        try {
            resolution = run.resolveEncounterOption(option.id(), ctx.bootstrap().encounterOptionResolver());
        } catch (RuntimeException exception) {
            reportError("Event resolution failed", exception);
            return;
        }
        save();
        DialogueOverlay.play(this, option.outcomeDialogue(), () -> showOutcome(encounter, resolution));
    }

    private void showOutcome(NonCombatEncounterDefinition encounter, EncounterResolution resolution) {
        List<String> lines = new ArrayList<>();
        if (resolution.instantDefeat() || resolution.lethalDefeat()) {
            lines.add(t("event.outcome.defeat"));
        }
        if (resolution.hpDelta() != 0) {
            lines.add(text().f("event.outcome.hp", "delta", signed(resolution.hpDelta())));
        }
        for (Map.Entry<Element, Integer> entry : resolution.spiritRootDeltas().entrySet()) {
            lines.add(text().f("event.outcome.root", "element", text().element(entry.getKey()),
                "delta", signed(entry.getValue())));
        }
        if (resolution.bonusCultivation() > 0) {
            lines.add(text().f("event.outcome.cultivation", "amount", resolution.bonusCultivation()));
        }
        if (!resolution.preCombatRewardGrants().isEmpty()) {
            lines.add(t("event.outcome.reward"));
        }
        if (resolution.triggersEnemyEncounter()) {
            lines.add(t("event.outcome.combat"));
        }
        if (lines.isEmpty()) {
            lines.add(t("event.outcome.nothing"));
        }
        Table panel = kit.panel();
        panel.add(kit.label(encounter.name(), "large")).left().padBottom(12).row();
        for (String line : lines) {
            panel.add(kit.label(line)).left().padTop(4).row();
        }
        UiKit.Modal[] modal = new UiKit.Modal[1];
        panel.add(kit.button(t("ui.continue"), () -> modal[0].close())).right().width(240).height(64).padTop(24);
        modal[0] = kit.modal(panel, false, true, () -> {
            DialogueOverlay.play(this, encounter.postDialogue(), () -> Gdx.app.postRunnable(this::rebuild));
        });
    }

    private void breakthrough() {
        if (!run.canBreakthrough()) {
            return;
        }
        run.breakthrough();
        save();
        rebuild();
    }

    private void openRewardModal() {
        Optional<RewardSelector.RewardOffering> pending = run.pendingRewardOffering();
        if (pending.isEmpty()) {
            return;
        }
        RewardSelector.RewardOffering offering = pending.get();
        boolean breakthroughReward = offering.quality() == RewardQuality.EXCEPTIONAL && !run.pendingRewardCompletesNode();
        Table panel = new Table(kit.skin());
        panel.add(kit.label(breakthroughReward
            ? text().f("reward.breakthroughTitle", "realm", run.realm().level())
            : t("reward.title"), "large")).colspan(offering.choices().size()).padBottom(24).row();
        for (Reward reward : offering.choices()) {
            Ability ability = ctx.bootstrap().abilitiesById().get(reward.id());
            Table card = ability != null
                ? AbilityViews.card(this, ability,
                    karmic.desktop.game.AbilityDescriber.LiveContext.outsideCombat(1.0, run.spiritStacks()))
                : nonAbilityCard(reward.id());
            card.setTouchable(com.badlogic.gdx.scenes.scene2d.Touchable.enabled);
            UiKit.onClick(card, () -> pickReward(reward, ability));
            if (ability != null) {
                UiKit.onRightClick(card, () -> AbilityViews.inspect(this, ability));
            }
            panel.add(card).width(380).height(560).pad(0, 24, 0, 24).top();
        }
        panel.row();
        panel.add(kit.button(t("reward.skip"), () -> kit.confirm(t("reward.skipConfirm"), this::declineRewards)))
            .colspan(offering.choices().size()).right().padRight(24).padTop(16).width(220).height(60);
        rewardModal = kit.modal(panel, false, false, null);

        TextButton hide = kit.button(t("reward.hide"), "small", () -> setRewardHidden(true));
        hide.setBounds(UiKit.WIDTH / 2f - 110, 24, 220, 56);
        rewardModal.layer().addActor(hide);
        showRewardButton = kit.button(t("reward.show"), () -> setRewardHidden(false));
        showRewardButton.setBounds(UiKit.WIDTH / 2f - 140, 24, 280, 64);
        showRewardButton.setVisible(false);
        stage.addActor(showRewardButton);
    }

    private void setRewardHidden(boolean hidden) {
        if (rewardModal != null) {
            rewardModal.setHidden(hidden);
        }
        if (showRewardButton != null) {
            showRewardButton.setVisible(hidden);
            showRewardButton.toFront();
        }
    }

    private karmic.desktop.game.AbilityDescriber.LiveContext runLiveContext(Ability ability) {
        double potency = 1.0 + run.abilityPotencyBonusPercent(ability.id()) / 100.0;
        return karmic.desktop.game.AbilityDescriber.LiveContext.outsideCombat(potency, run.spiritStacks());
    }

    private Table nonAbilityCard(String rewardId) {
        NonAbilityReward reward = ctx.bootstrap().rewards().validEntries().stream()
            .filter(candidate -> candidate.id().equals(rewardId))
            .findFirst()
            .orElse(null);
        Table card = new Table(kit.skin());
        card.setBackground(ui().box(UiSkin.BOX, null, 0));
        card.pad(16).top().defaults().left().width(340);
        card.add(kit.wrapped(reward != null ? reward.name() : rewardId, "large-dark")).row();
        card.add(kit.box(rewardId).fill(UiSkin.PANEL_LIGHT)).height(150).padTop(10).row();
        if (reward != null && reward.description() != null) {
            card.add(kit.wrapped(reward.description(), "small-dark")).padTop(8).row();
        }
        return card;
    }

    void pickReward(Reward reward, Ability ability) {
        if (ability == null) {
            claim(reward.id(), null);
            return;
        }
        Table panel = kit.panel();
        panel.add(kit.label(text().f("reward.chooseSlot", "name", text().abilityName(ability.id())), "large"))
            .left().padBottom(16).row();
        UiKit.Modal[] modal = new UiKit.Modal[1];
        panel.add(loadoutTable(ability, () -> modal[0].close())).row();
        panel.add(kit.button(t("ui.cancel"), () -> modal[0].close())).right().width(200).height(60).padTop(16);
        modal[0] = kit.modal(panel, true, true, null);
    }

    private void chooseSlot(Ability ability, Integer overwriteIndex, Runnable closePicker) {
        if (overwriteIndex == null) {
            closePicker.run();
            claim(ability.id(), null);
            return;
        }
        List<Ability> slots = ability.type() == AbilityType.ACTIVE
            ? run.abilityLoadout().activeAbilities()
            : run.abilityLoadout().passiveAbilities();
        String replaced = text().abilityName(slots.get(overwriteIndex).id());
        kit.confirm(text().f("reward.overwriteConfirm", "old", replaced, "new", text().abilityName(ability.id())), () -> {
            closePicker.run();
            claim(ability.id(), overwriteIndex);
        });
    }

    private void claim(String rewardId, Integer overwriteIndex) {
        try {
            run.claimReward(rewardId, overwriteIndex);
        } catch (RuntimeException exception) {
            reportError("Claim failed", exception);
            return;
        }
        afterRewardResolved();
    }

    private void declineRewards() {
        run.declineRewards();
        afterRewardResolved();
    }

    private void afterRewardResolved() {
        if (run.phase() == RunPhase.COMPLETED) {
            finishRun();
            return;
        }
        save();
        rebuild();
    }

    private void finishRun() {
        try {
            CompletedRunRecord record = ctx.completeRun();
            app.showSummary(record);
        } catch (IOException exception) {
            reportError("Saving completed run failed", exception);
        }
    }

    private static String signed(int value) {
        return value > 0 ? "+" + value : Integer.toString(value);
    }
}

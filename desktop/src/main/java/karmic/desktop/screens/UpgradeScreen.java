package karmic.desktop.screens;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import karmic.desktop.KarmicDesktopApp;
import karmic.desktop.ui.PlaceholderBox;
import karmic.desktop.ui.Tip;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;
import karmic.meta.DifficultyModifierNode;
import karmic.meta.MetaProgressionState;
import karmic.meta.PermanentUpgradeNode;
import karmic.meta.UpgradeTree;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Permanent upgrade tree (bottom-up, fits one screen). Destiny top-left, difficulty modifier icons along the
 * top (hidden until unlocked), right detail panel with Buy / Activate, and Full Refund bottom-left.
 */
public final class UpgradeScreen extends BaseScreen {
    private static final float NODE_W = 190f;
    private static final float NODE_H = 84f;

    private String selectedUpgrade;
    private String selectedModifier;

    public UpgradeScreen(KarmicDesktopApp app) {
        super(app);
    }

    @Override
    protected void onEscape() {
        app.showTitle();
    }

    @Override
    protected void build() {
        MetaProgressionState meta = ctx.meta();
        UpgradeTree tree = meta.upgradeTree();

        addTree(meta, tree);
        addDetailPanel(meta, tree);

        Table top = new Table(kit.skin());
        top.setBounds(0, UiKit.HEIGHT - 90, UiKit.WIDTH, 90);
        top.pad(0, 30, 0, 30);
        top.add(kit.label(text().f("upgrades.destiny", "amount", meta.destinyPoints()), "large")).left().width(360);
        Table modifiers = new Table();
        if (meta.difficultyModifiersUnlocked()) {
            for (DifficultyModifierNode modifier : tree.difficultyModifiers()) {
                boolean active = meta.activeDifficultyModifierIds().contains(modifier.id());
                PlaceholderBox icon = kit.box(modifier.name() + "\n" + (active ? t("upgrades.active") : t("upgrades.inactive")));
                if (active) {
                    icon.fill(MapView.CURRENT_FILL);
                }
                if (modifier.id().equals(selectedModifier)) {
                    icon.outline(UiSkin.ACCENT, 5);
                }
                UiKit.onClick(icon, () -> {
                    selectedModifier = modifier.id();
                    selectedUpgrade = null;
                    rebuild();
                });
                modifiers.add(icon).size(170, 70).padRight(10);
            }
        }
        top.add(modifiers).expandX();
        if (ctx.settings().developerMode) {
            top.add(kit.button(t("dev.button"), this::openDevTools)).width(140).height(60).padRight(12);
        }
        top.add(kit.button(t("ui.back"), app::showTitle)).width(180).height(60);
        stage.addActor(top);

        TextButton refund = kit.button(t("upgrades.refund"), () -> kit.confirm(
            text().f("upgrades.refundConfirm", "amount", meta.spentDestinyPoints()), this::refund));
        refund.setDisabled(meta.ownedUpgradeIds().isEmpty() || meta.isInRun());
        if (meta.isInRun()) {
            kit.tip(refund, () -> Tip.of(null, t("upgrades.lockedInRun")));
        }
        refund.setBounds(30, 30, 300, 70);
        stage.addActor(refund);
    }

    private void addTree(MetaProgressionState meta, UpgradeTree tree) {
        Map<String, Integer> depth = new HashMap<>();
        for (PermanentUpgradeNode node : tree.nodesInTopologicalOrder()) {
            int d = 0;
            for (String prereq : node.prerequisiteIds()) {
                d = Math.max(d, depth.getOrDefault(prereq, 0) + 1);
            }
            depth.put(node.id(), d);
        }
        int maxDepth = depth.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        Map<Integer, List<PermanentUpgradeNode>> rows = new HashMap<>();
        for (PermanentUpgradeNode node : tree.nodesInTopologicalOrder()) {
            rows.computeIfAbsent(depth.get(node.id()), key -> new ArrayList<>()).add(node);
        }
        float areaX = 30;
        float areaY = 130;
        float areaW = 1330;
        float areaH = 800;
        float rowStep = maxDepth == 0 ? 0 : (areaH - NODE_H) / maxDepth;
        Map<String, float[]> centers = new HashMap<>();
        for (Map.Entry<Integer, List<PermanentUpgradeNode>> entry : rows.entrySet()) {
            List<PermanentUpgradeNode> nodes = entry.getValue();
            float y = areaY + NODE_H / 2 + entry.getKey() * rowStep;
            for (int i = 0; i < nodes.size(); i++) {
                float x = areaX + areaW * (i + 1) / (nodes.size() + 1);
                centers.put(nodes.get(i).id(), new float[] {x, y});
            }
        }
        Group area = new Group();
        area.setSize(UiKit.WIDTH, UiKit.HEIGHT);
        area.setTouchable(Touchable.childrenOnly);
        List<float[]> segments = new ArrayList<>();
        List<Color> colors = new ArrayList<>();
        for (PermanentUpgradeNode node : tree.nodesInTopologicalOrder()) {
            float[] to = centers.get(node.id());
            for (String prereq : node.prerequisiteIds()) {
                float[] from = centers.get(prereq);
                if (from != null) {
                    segments.add(new float[] {from[0], from[1] + NODE_H / 2, to[0], to[1] - NODE_H / 2});
                    colors.add(meta.ownedUpgradeIds().contains(prereq) ? UiSkin.OUTLINE_BLUE : UiSkin.DISABLED);
                }
            }
        }
        area.addActor(new MapView.EdgeLayer(ui().whiteRegion(), segments, colors, UiKit.WIDTH, UiKit.HEIGHT));
        for (PermanentUpgradeNode node : tree.nodesInTopologicalOrder()) {
            float[] center = centers.get(node.id());
            PlaceholderBox box = kit.box(node.name() + "\n" + node.cost());
            boolean owned = meta.ownedUpgradeIds().contains(node.id());
            boolean prerequisitesMet = meta.ownedUpgradeIds().containsAll(node.prerequisiteIds());
            if (owned) {
                box.fill(MapView.CURRENT_FILL).outline(UiSkin.OUTLINE_BLUE, 5);
            } else if (prerequisitesMet) {
                box.outline(UiSkin.OUTLINE_GREEN, 5);
            } else {
                box.disabled(true);
            }
            if (node.id().equals(selectedUpgrade)) {
                box.outline(UiSkin.ACCENT, 6);
            }
            box.setBounds(center[0] - NODE_W / 2, center[1] - NODE_H / 2, NODE_W, NODE_H);
            UiKit.onClick(box, () -> {
                selectedUpgrade = node.id();
                selectedModifier = null;
                rebuild();
            });
            area.addActor(box);
        }
        stage.addActor(area);
    }

    private void addDetailPanel(MetaProgressionState meta, UpgradeTree tree) {
        Table panel = new Table(kit.skin());
        panel.setBackground(ui().box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 2));
        panel.setBounds(1400, 30, 490, 930);
        panel.pad(24).top().left().defaults().left().width(440);
        if (selectedUpgrade != null) {
            PermanentUpgradeNode node = tree.find(selectedUpgrade).orElseThrow();
            boolean owned = meta.ownedUpgradeIds().contains(node.id());
            boolean prerequisitesMet = meta.ownedUpgradeIds().containsAll(node.prerequisiteIds());
            panel.add(kit.wrapped(node.name(), "large")).row();
            panel.add(kit.label(owned ? t("upgrades.state.purchased")
                : prerequisitesMet ? t("upgrades.state.available") : t("upgrades.state.locked"), "small-muted")).row();
            panel.add(kit.wrapped(node.description(), "body")).padTop(16).row();
            panel.add(kit.label(text().f("upgrades.cost", "amount", node.cost()))).padTop(16).row();
            panel.add(kit.label(t("upgrades.requires"), "small-muted")).padTop(16).row();
            panel.add(kit.wrapped(names(tree, node.prerequisiteIds()), "body")).row();
            List<String> unlocks = new ArrayList<>();
            for (PermanentUpgradeNode other : tree.nodesInTopologicalOrder()) {
                if (other.prerequisiteIds().contains(node.id())) {
                    unlocks.add(other.id());
                }
            }
            panel.add(kit.label(t("upgrades.unlocks"), "small-muted")).padTop(16).row();
            panel.add(kit.wrapped(names(tree, unlocks), "body")).row();
            panel.add().expandY().row();
            TextButton buy = kit.button(owned ? t("upgrades.state.purchased") : t("upgrades.buy"), () -> {
                meta.purchaseUpgrade(node.id());
                persist();
            });
            buy.setDisabled(!meta.canPurchaseUpgrade(node.id()));
            if (meta.isInRun()) {
                kit.tip(buy, () -> Tip.of(null, t("upgrades.lockedInRun")));
            }
            panel.add(buy).height(70).bottom();
        } else if (selectedModifier != null) {
            DifficultyModifierNode modifier = tree.findDifficultyModifier(selectedModifier).orElseThrow();
            boolean active = meta.activeDifficultyModifierIds().contains(modifier.id());
            panel.add(kit.wrapped(modifier.name(), "large")).row();
            panel.add(kit.label(active ? t("upgrades.active") : t("upgrades.inactive"), "small-muted")).row();
            panel.add(kit.wrapped(modifier.description(), "body")).padTop(16).row();
            panel.add().expandY().row();
            TextButton toggleModifier = kit.button(active ? t("upgrades.deactivate") : t("upgrades.activate"), () -> {
                meta.setDifficultyModifierActive(modifier.id(), !active);
                persist();
            });
            toggleModifier.setDisabled(meta.isInRun());
            if (meta.isInRun()) {
                kit.tip(toggleModifier, () -> Tip.of(null, t("upgrades.lockedInRun")));
            }
            panel.add(toggleModifier).height(70).bottom();
        } else {
            panel.add(kit.wrapped(t("upgrades.selectHint"), "body-muted")).row();
        }
        stage.addActor(panel);
    }

    private String names(UpgradeTree tree, List<String> ids) {
        if (ids.isEmpty()) {
            return t("upgrades.none");
        }
        List<String> names = new ArrayList<>();
        for (String id : ids) {
            names.add(tree.find(id).map(PermanentUpgradeNode::name).orElse(id));
        }
        return String.join(", ", names);
    }

    private void refund() {
        ctx.meta().refundAllUpgrades();
        persist();
    }

    private void persist() {
        try {
            ctx.saveProfile();
        } catch (IOException exception) {
            reportError("Save failed", exception);
        }
        rebuild();
    }
}

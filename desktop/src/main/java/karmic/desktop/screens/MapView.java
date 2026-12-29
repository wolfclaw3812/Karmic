package karmic.desktop.screens;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import karmic.desktop.ui.PlaceholderBox;
import karmic.desktop.ui.Tip;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;
import karmic.map.FloorMapGenerator.Edge;
import karmic.map.FloorMapGenerator.FloorMap;
import karmic.map.FloorMapGenerator.Node;
import karmic.run.RunSession;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Left-to-right floor DAG in a drag-to-pan scroll pane. Outlines: green = selectable next, blue = visited,
 * red = unreachable (or combat unavailable), none = reachable later; the current node is filled.
 */
final class MapView {
    static final float COLUMN_SPACING = 340f;
    static final float ROW_SPACING = 190f;
    static final float NODE_WIDTH = 170f;
    static final float NODE_HEIGHT = 96f;
    static final Color CURRENT_FILL = Color.valueOf("ffe9a8");

    private MapView() {}

    static ScrollPane build(BaseScreen screen, RunSession run, float viewWidth, float viewHeight, Consumer<String> onSelect) {
        FloorMap map = run.currentFloorMap();
        int columnCount = map.columns().size() + 2;
        int maxRows = 1;
        for (List<Node> column : map.columns()) {
            maxRows = Math.max(maxRows, column.size());
        }
        float contentWidth = Math.max(viewWidth, 120 + (columnCount - 1) * COLUMN_SPACING + NODE_WIDTH + 120);
        float contentHeight = Math.max(viewHeight, 80 + maxRows * ROW_SPACING);

        Map<String, float[]> centers = new HashMap<>();
        placeColumn(List.of(map.start()), 0, contentHeight, centers);
        for (int i = 0; i < map.columns().size(); i++) {
            placeColumn(map.columns().get(i), i + 1, contentHeight, centers);
        }
        placeColumn(List.of(map.end()), columnCount - 1, contentHeight, centers);

        Set<String> visited = new HashSet<>(run.nodesEntered());
        visited.add(map.start().id());
        Set<String> available = new HashSet<>(run.availableNextNodeIds());
        Set<String> reachable = reachableFrom(map, run.currentNodeId());

        Group content = new Group();
        content.setSize(contentWidth, contentHeight);
        List<float[]> segments = new ArrayList<>();
        List<Color> segmentColors = new ArrayList<>();
        for (Edge edge : map.edges()) {
            float[] from = centers.get(edge.from());
            float[] to = centers.get(edge.to());
            if (from == null || to == null) {
                continue;
            }
            segments.add(new float[] {from[0] + NODE_WIDTH / 2, from[1], to[0] - NODE_WIDTH / 2, to[1]});
            boolean traveled = visited.contains(edge.from()) && visited.contains(edge.to());
            boolean live = reachable.contains(edge.from()) && reachable.contains(edge.to())
                || edge.from().equals(run.currentNodeId()) && available.contains(edge.to());
            segmentColors.add(traveled ? UiSkin.OUTLINE_BLUE : live ? UiSkin.TEXT : UiSkin.DISABLED);
        }
        content.addActor(new EdgeLayer(screen.ui().whiteRegion(), segments, segmentColors, contentWidth, contentHeight));

        for (Node node : map.allNodes()) {
            float[] center = centers.get(node.id());
            PlaceholderBox box = screen.kit.box(label(screen, map, node), "body-dark");
            box.setBounds(center[0] - NODE_WIDTH / 2, center[1] - NODE_HEIGHT / 2, NODE_WIDTH, NODE_HEIGHT);
            boolean combatBlocked = !run.isCombatNodeAvailable(node.id());
            if (node.id().equals(run.currentNodeId())) {
                box.fill(CURRENT_FILL);
            }
            if (available.contains(node.id()) && !combatBlocked) {
                box.outline(UiSkin.OUTLINE_GREEN, 6);
            } else if (visited.contains(node.id())) {
                box.outline(UiSkin.OUTLINE_BLUE, 6);
            } else if (!reachable.contains(node.id()) || combatBlocked) {
                box.outline(UiSkin.OUTLINE_RED, 6);
            }
            if (combatBlocked) {
                screen.kit.tip(box, () -> Tip.of(screen.t("map.unavailable"), screen.t("map.unavailableBody")));
            }
            if (onSelect != null && available.contains(node.id())) {
                UiKit.onClick(box, () -> onSelect.accept(node.id()));
            }
            content.addActor(box);
        }

        ScrollPane pane = new ScrollPane(content, screen.kit.skin());
        pane.setFlickScroll(true);
        pane.setOverscroll(false, false);
        pane.setScrollingDisabled(false, contentHeight <= viewHeight);
        pane.setSize(viewWidth, viewHeight);
        pane.layout();
        float[] current = centers.get(run.currentNodeId());
        if (current != null) {
            pane.setScrollX(MathUtils.clamp(current[0] - viewWidth / 3f, 0, contentWidth - viewWidth));
            pane.updateVisualScroll();
        }
        return pane;
    }

    private static String label(BaseScreen screen, FloorMap map, Node node) {
        if (map.isStartNode(node.id())) {
            return screen.t("map.start");
        }
        String category = screen.t("node." + node.category().name().toLowerCase());
        return map.isEndNode(node.id()) ? screen.t("map.boss") + "\n" + category : category;
    }

    private static void placeColumn(List<Node> nodes, int column, float height, Map<String, float[]> centers) {
        float x = 120 + NODE_WIDTH / 2 + column * COLUMN_SPACING;
        float total = (nodes.size() - 1) * ROW_SPACING;
        for (int i = 0; i < nodes.size(); i++) {
            float y = height / 2 + total / 2 - i * ROW_SPACING;
            centers.put(nodes.get(i).id(), new float[] {x, y});
        }
    }

    private static Set<String> reachableFrom(FloorMap map, String start) {
        Set<String> seen = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        queue.add(start);
        while (!queue.isEmpty()) {
            String id = queue.poll();
            if (seen.add(id)) {
                queue.addAll(map.outgoingNodeIds(id));
            }
        }
        return seen;
    }

    /** Draws straight edge segments as rotated quads from the shared white pixel. */
    static final class EdgeLayer extends Actor {
        private final TextureRegion pixel;
        private final List<float[]> segments;
        private final List<Color> colors;

        EdgeLayer(TextureRegion pixel, List<float[]> segments, List<Color> colors, float width, float height) {
            this.pixel = pixel;
            this.segments = segments;
            this.colors = colors;
            setSize(width, height);
            setTouchable(Touchable.disabled);
        }

        @Override
        public void draw(Batch batch, float parentAlpha) {
            Color previous = batch.getColor().cpy();
            for (int i = 0; i < segments.size(); i++) {
                float[] s = segments.get(i);
                float x1 = getX() + s[0];
                float y1 = getY() + s[1];
                float dx = s[2] - s[0];
                float dy = s[3] - s[1];
                float length = (float) Math.sqrt(dx * dx + dy * dy);
                float angle = MathUtils.atan2(dy, dx) * MathUtils.radiansToDegrees;
                Color color = colors.get(i);
                batch.setColor(color.r, color.g, color.b, color.a * parentAlpha);
                batch.draw(pixel, x1, y1 - 2, 0, 2, length, 4, 1, 1, angle);
            }
            batch.setColor(previous);
        }
    }

    /** View-only map overlay (from combat or other screens); closes with the Map button or Esc. */
    static void openOverlay(BaseScreen screen, RunSession run) {
        UiKit kit = screen.kit;
        var panel = kit.panel();
        panel.add(kit.label(screen.text().floorName(run.currentFloor()) + " — " + screen.t("map.viewOnly"), "large"))
            .left().row();
        panel.add(build(screen, run, 1700, 760, null)).size(1700, 760).padTop(10).row();
        UiKit.Modal[] modal = new UiKit.Modal[1];
        panel.add(kit.button(screen.t("ui.close"), () -> modal[0].close())).right().width(200).height(60).padTop(10);
        modal[0] = kit.modal(panel, false, true, null);
    }
}

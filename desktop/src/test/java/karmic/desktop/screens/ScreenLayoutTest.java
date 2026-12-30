package karmic.desktop.screens;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenLayoutTest {
    private Group root;
    private Actor nodeBox;
    private Actor backButton;

    /** Mirrors the upgrade-tree screen: a full-screen childrenOnly tree layer beneath a top bar. */
    @BeforeEach
    void buildUpgradeTreeLayout() {
        root = new Group();
        root.setSize(1920, 1080);

        Group treeArea = new Group();
        treeArea.setSize(1920, 1080);
        treeArea.setTouchable(Touchable.childrenOnly);
        nodeBox = new Actor();
        nodeBox.setBounds(200, 200, 190, 84);
        treeArea.addActor(nodeBox);

        Group topBar = new Group();
        topBar.setBounds(0, 990, 1920, 90);
        backButton = new Actor();
        backButton.setBounds(1710, 15, 180, 60);
        topBar.addActor(backButton);

        root.addActor(treeArea);
        root.addActor(topBar);
    }

    @Test
    void upgradeTreeLayerDoesNotSwallowTopBarBackButtonHits() {
        assertSame(backButton, root.hit(1800, 1035, true));
    }

    @Test
    void upgradeTreeNodesRemainHittableThroughChildrenOnlyLayer() {
        assertSame(nodeBox, root.hit(250, 240, true));
    }

    @Test
    void floorMapHorizontalSpacingProvidesClearGapBetweenNodes() {
        float horizontalGap = MapView.COLUMN_SPACING - MapView.NODE_WIDTH;
        assertTrue(horizontalGap >= 150f, "Expected horizontal gap between map nodes >= 150px, was " + horizontalGap);
    }
}

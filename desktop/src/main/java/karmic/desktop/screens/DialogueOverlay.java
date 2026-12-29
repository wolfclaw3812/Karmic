package karmic.desktop.screens;

import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import karmic.combat.EnemyEncounterModels.DialogueLine;
import karmic.desktop.ui.PlaceholderBox;
import karmic.desktop.ui.UiKit;
import karmic.desktop.ui.UiSkin;

import java.util.List;

/**
 * Visual-novel overlay: text panel rises from the bottom, name plate above it on the left, and a single
 * portrait (player/ally left, enemy right; a new speaker replaces the old). Click advances; it cannot be closed.
 * Lines appear in full for the prototype (typewriter later). Skipped entirely when "skip all dialogue" is on.
 */
final class DialogueOverlay {
    private final BaseScreen screen;
    private final List<DialogueLine> lines;
    private final Runnable onFinished;
    private int index;
    private UiKit.Modal modal;
    private Label nameLabel;
    private Label textLabel;
    private Table namePlate;
    private PlaceholderBox portrait;

    private DialogueOverlay(BaseScreen screen, List<DialogueLine> lines, Runnable onFinished) {
        this.screen = screen;
        this.lines = lines;
        this.onFinished = onFinished;
    }

    static void play(BaseScreen screen, List<DialogueLine> lines, Runnable onFinished) {
        if (lines == null || lines.isEmpty() || screen.ctx.settings().skipAllDialogue) {
            onFinished.run();
            return;
        }
        new DialogueOverlay(screen, lines, onFinished).show();
    }

    private void show() {
        UiKit kit = screen.kit;
        Group layer = new Group();
        layer.setSize(UiKit.WIDTH, UiKit.HEIGHT);

        portrait = kit.box("", "large-dark");
        portrait.setSize(420, 560);
        layer.addActor(portrait);

        Table panel = new Table(kit.skin());
        panel.setBackground(kit.ui().box(UiSkin.PANEL, UiSkin.TEXT_MUTED, 2));
        panel.setBounds(60, 30, UiKit.WIDTH - 120, 260);
        panel.pad(28).top().left();
        textLabel = kit.wrapped("", "large");
        panel.add(textLabel).growX().top().left().row();
        panel.add().expandY().row();
        panel.add(kit.label(screen.t("dialogue.clickToContinue"), "small-muted")).right();
        layer.addActor(panel);

        namePlate = new Table(kit.skin());
        namePlate.setBackground(kit.ui().box(UiSkin.BOX, null, 0));
        nameLabel = kit.label("", "body-dark");
        namePlate.add(nameLabel).pad(8, 24, 8, 24);
        layer.addActor(namePlate);

        UiKit.onClick(layer, this::advance);
        modal = kit.modal(layer, false, false, null);
        modal.layer().clearChildren();
        modal.layer().addActor(layer);
        showLine();
    }

    private void showLine() {
        DialogueLine line = lines.get(index);
        String speaker = speakerName(line);
        boolean enemy = line.speakerId() != null;
        nameLabel.setText(speaker);
        namePlate.pack();
        namePlate.setPosition(80, 30 + 260 + 6);
        namePlate.setVisible(!speaker.isBlank());
        portrait.setVisible(!speaker.isBlank());
        portrait.text(screen.t("portrait.label") + "\n" + speaker);
        portrait.setPosition(enemy ? UiKit.WIDTH - 120 - 420 : 120, 300);
        textLabel.setText(line.text());
    }

    private String speakerName(DialogueLine line) {
        if (line.speakerName() != null && !line.speakerName().isBlank()) {
            return line.speakerName();
        }
        if (line.speakerId() != null && line.speakerId() > 0) {
            return screen.text().enemyName(line.speakerId());
        }
        return "";
    }

    private void advance() {
        index++;
        if (index >= lines.size()) {
            modal.close();
            onFinished.run();
        } else {
            showLine();
        }
    }
}

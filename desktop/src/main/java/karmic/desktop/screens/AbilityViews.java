package karmic.desktop.screens;

import com.badlogic.gdx.scenes.scene2d.ui.Table;
import karmic.combat.CombatSnapshot.ParticipantSnapshot;
import karmic.desktop.game.AbilityDescriber;
import karmic.desktop.game.AbilityDescriber.Description;
import karmic.desktop.game.AbilityDescriber.LiveContext;
import karmic.desktop.ui.PlaceholderBox;
import karmic.desktop.ui.Tip;
import karmic.desktop.ui.UiKit;
import karmic.engine.EngineContracts.Ability;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Shared ability/enemy presentation: compact tiles, full cards, hover cards, and right-click inspect views. */
final class AbilityViews {
    private AbilityViews() {}

    static Tip tip(BaseScreen screen, Ability ability, LiveContext live) {
        Description description = screen.ctx.describer().describe(ability, live);
        List<String> lines = new ArrayList<>();
        lines.add(screen.t("ability.type." + ability.type().name().toLowerCase()) + " · " + description.cost());
        lines.add(screen.t("ability.targeting") + ": " + description.targeting());
        lines.addAll(description.lines());
        return new Tip(description.name(), lines, description.keywords());
    }

    /** Compact icon tile (placeholder shows the icon name); hover expands into the full card. */
    static PlaceholderBox tile(BaseScreen screen, Ability ability, Supplier<LiveContext> live, boolean inspectable) {
        String iconName = ability.icon() != null ? ability.icon() : screen.text().abilityName(ability.id());
        PlaceholderBox tile = screen.kit.box(iconName);
        screen.kit.tip(tile, () -> tip(screen, ability, live == null ? LiveContext.NONE : live.get()));
        if (inspectable) {
            UiKit.onRightClick(tile, () -> inspect(screen, ability));
        }
        return tile;
    }

    /** Full card used in reward offers: name, type, cost, targeting, and current effects. */
    static Table card(BaseScreen screen, Ability ability) {
        return card(screen, ability, LiveContext.NONE);
    }

    static Table card(BaseScreen screen, Ability ability, LiveContext live) {
        UiKit kit = screen.kit;
        Description description = screen.ctx.describer().describe(ability, live);
        Table card = new Table(kit.skin());
        card.setBackground(kit.ui().box(karmic.desktop.ui.UiSkin.BOX, null, 0));
        card.pad(16).top().defaults().left().width(340);
        card.add(kit.wrapped(description.name(), "large-dark")).row();
        card.add(kit.label(screen.t("ability.type." + ability.type().name().toLowerCase()) + " · "
            + description.cost(), "small-dark")).padTop(6).row();
        card.add(kit.label(description.targeting(), "small-dark")).padTop(2).row();
        card.add(kit.box(ability.icon() != null ? ability.icon() : description.name())
            .fill(karmic.desktop.ui.UiSkin.PANEL_LIGHT)).height(150).padTop(10).row();
        for (String line : description.lines()) {
            var label = kit.wrapped(line, "small-dark");
            card.add(label).padTop(6).row();
        }
        screen.kit.tip(card, () -> new Tip(null, List.of(), description.keywords()));
        return card;
    }

    /** Right-click inspect: dims the screen, shows art, base effects, and space for future features. */
    static void inspect(BaseScreen screen, Ability ability) {
        UiKit kit = screen.kit;
        Description description = screen.ctx.describer().describe(ability, LiveContext.NONE, true);
        Table panel = kit.panel();
        panel.add(kit.box(ability.icon() != null ? ability.icon() : description.name(), "large-dark"))
            .size(420, 420).top().padRight(28);
        Table info = new Table();
        info.top().left().defaults().left().width(560);
        info.add(kit.label(description.name(), "large")).row();
        info.add(kit.label(screen.t("ability.type." + ability.type().name().toLowerCase()) + " · "
            + description.cost(), "small-muted")).padTop(6).row();
        info.add(kit.label(screen.t("ability.targeting") + ": " + description.targeting(), "small-muted")).row();
        for (String line : description.lines()) {
            info.add(kit.wrapped(line, "body")).padTop(8).row();
        }
        for (String keyword : description.keywords()) {
            info.add(kit.wrapped(screen.text().keywordName(keyword) + " — " + screen.text().keywordDescription(keyword),
                "small-muted")).padTop(6).row();
        }
        info.add(kit.box(screen.t("inspect.reserved")).fill(karmic.desktop.ui.UiSkin.PANEL_LIGHT))
            .height(120).padTop(20).row();
        panel.add(info).top();
        kit.modal(panel, true, true, null);
    }

    /** Enemy inspect: name, sprite, and ability lineup (hover only, no nested inspect). */
    static void inspectEnemy(BaseScreen screen, ParticipantSnapshot enemy) {
        UiKit kit = screen.kit;
        Table panel = kit.panel();
        String name = enemy.enemyTemplateId() != null ? screen.text().enemyName(enemy.enemyTemplateId()) : enemy.name();
        panel.add(kit.label(name, "large")).left().colspan(2).row();
        panel.add(kit.box(screen.t("sprite.label") + ": " + name, "large-dark")).size(380, 380).padTop(12).padRight(28);
        Table lineup = new Table();
        lineup.top().left().defaults().size(150, 110).pad(6);
        int index = 0;
        List<Ability> abilities = new ArrayList<>(enemy.activeAbilities());
        abilities.addAll(enemy.passiveAbilities());
        for (Ability ability : abilities) {
            lineup.add(tile(screen, ability,
                () -> new LiveContext(enemy, null, screen.ctx.bootstrap().combatConfig(), 1.0), false));
            if (++index % 4 == 0) {
                lineup.row();
            }
        }
        panel.add(lineup).top().width(680);
        kit.modal(panel, true, true, null);
    }

    static AbilityDescriber.LiveContext none() {
        return LiveContext.NONE;
    }
}

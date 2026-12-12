package com.mycompany.coinsenseapplication;

import static com.mycompany.coinsenseapplication.Workspace.*;
import java.util.Locale;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;

final class PageLayout {
    private PageLayout() {}

    static FlowPane pageHeader(String description, Node... actions) {
        var header = Workspace.actions(label(description, "muted"));
        header.getChildren().addAll(actions);
        header.getStyleClass().add("page-intro");
        return header;
    }

    static TilePane tiles(VBox owner, double minimumWidth, int maxColumns, Node... children) {
        var tiles = new TilePane(12, 12, children);
        tiles.getStyleClass().add("page-tiles");
        tiles.setPrefColumns(maxColumns);
        tiles.setMinWidth(0);
        tiles.prefTileWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(() -> {
            double available = Math.max(1, owner.getWidth() - owner.getInsets().getLeft() - owner.getInsets().getRight());
            int columns = Math.max(1, Math.min(maxColumns, (int) ((available + 12) / (minimumWidth + 12))));
            return Math.floor((available - (columns - 1) * 12) / columns);
        }, owner.widthProperty(), owner.insetsProperty()));
        for (Node node : children) if (node instanceof Region region) region.setMaxWidth(Double.MAX_VALUE);
        return tiles;
    }

    static GridPane split(Region left, Region right) {
        var grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(14);
        grid.getChildren().addAll(left, right);
        for (Region pane : new Region[]{left, right}) {
            pane.setMinWidth(0);
            pane.setMaxWidth(Double.MAX_VALUE);
            GridPane.setValignment(pane, javafx.geometry.VPos.TOP);
        }
        Runnable arrange = () -> {
            boolean wide = grid.getWidth() >= 752;
            GridPane.setConstraints(left, 0, 0);
            GridPane.setConstraints(right, wide ? 1 : 0, wide ? 0 : 1);
            var first = new ColumnConstraints();
            first.setPercentWidth(wide ? 47 : 100);
            grid.getColumnConstraints().setAll(first);
            if (wide) {
                var second = new ColumnConstraints();
                second.setPercentWidth(53);
                grid.getColumnConstraints().add(second);
            }
        };
        grid.widthProperty().addListener((obs, old, value) -> {
            if ((old.doubleValue() >= 752) != (value.doubleValue() >= 752)) arrange.run();
        });
        arrange.run();
        return grid;
    }

    static TitledPane disclosure(String title, Node content) {
        var panel = new TitledPane(title, content);
        panel.setExpanded(false);
        panel.getStyleClass().add("disclosure");
        return panel;
    }

    static MenuItem option(Workspace ui, String title, Runnable action) {
        var item = new MenuItem(title);
        item.setOnAction(e -> ui.safe(action));
        return item;
    }

    static MenuButton more(String name, MenuItem... items) {
        var menu = new MenuButton("⋮", null, items);
        menu.setAccessibleText(name);
        menu.setTooltip(new Tooltip(name));
        menu.getStyleClass().add("more-button");
        return menu;
    }

    static Label symbol(String category) {
        String key = category.toLowerCase(Locale.ROOT);
        String glyph;
        String tone;
        if (key.matches(".*(salary|allowance|income).*")) { glyph = "↓"; tone = "mint"; }
        else if (key.matches(".*(hous|rent|home).*")) { glyph = "⌂"; tone = "gold"; }
        else if (key.matches(".*(food|dining|grocer).*")) { glyph = "◉"; tone = "mint"; }
        else if (key.matches(".*(transport|car|travel).*")) { glyph = "➜"; tone = "blue"; }
        else if (key.matches(".*(shop|medical|health|emergency).*")) { glyph = "+"; tone = "coral"; }
        else if (key.matches(".*(laptop|computer|desk).*")) { glyph = "▣"; tone = "mint"; }
        else if (key.matches(".*(internet|entertainment|insurance).*")) { glyph = "◇"; tone = "plum"; }
        else { glyph = "◎"; tone = "gold"; }
        var badge = label(glyph, "category-icon");
        badge.getStyleClass().add("tone-" + tone);
        return badge;
    }

    static void visible(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    static String percent(long current, long target) {
        return target == 0 && current > 0 ? "No allocation" : Math.round(100 * Finance.ratio(current, target)) + "%";
    }
}

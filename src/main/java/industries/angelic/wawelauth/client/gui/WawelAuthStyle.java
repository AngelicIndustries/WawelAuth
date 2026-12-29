package industries.angelic.wawelauth.client.gui;

import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import net.minecraft.client.gui.Gui;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.drawable.Rectangle;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.GuiContext;
import com.cleanroommc.modularui.theme.WidgetTheme;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widget.scroll.VerticalScrollData;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.layout.Column;
import com.cleanroommc.modularui.widgets.layout.Row;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.gui.sodiumgui.SodiumGuiTheme;
import industries.angelic.angellib.util.GuiText;

/**
 * Small ModularUI facade for the Sodium settings-screen visual language.
 */
@SideOnly(Side.CLIENT)
final class WawelAuthStyle {

    static final int THEME = 0xFF94E4D3;
    static final int THEME_LIGHTER = 0xFFCCFDEE;
    static final int THEME_DARKER = 0xFF7A9E9E;
    static final int TEXT_PRIMARY = 0xFFFFFFFF;
    static final int TEXT_BUTTON_IDLE = 0xFFE0E0E0;
    static final int TEXT_SECONDARY = 0xFFAAAAAA;
    static final int TEXT_MUTED = THEME_DARKER;
    static final int TEXT_DANGER = 0xFFD84444;
    static final int TEXT_DANGER_HOVER = 0xFFFF5555;

    static final int BACKGROUND_LIGHT = 0x30000000;
    static final int BACKGROUND_MEDIUM = 0x50000000;
    static final int BACKGROUND_HOVER = 0xE0000000;
    static final int BACKGROUND_DEFAULT = 0x78000000;
    static final int BACKGROUND_DARKER = 0xB0000000;
    static final int BACKGROUND_HIGHLIGHT = 0x08FFFFFF;

    static final int PANEL = BACKGROUND_LIGHT;
    static final int PANEL_INSET = BACKGROUND_MEDIUM;
    static final int BUTTON_IDLE = 0xFF34383B;
    static final int BUTTON_HOVER = 0xFF42474B;
    private static final int BUTTON_DISABLED = 0xFF282B2D;
    private static final int TEXT_DISABLED = 0xFF969C9F;
    static final int ROW_IDLE = BACKGROUND_LIGHT;
    static final int ROW_SELECTED = BACKGROUND_DEFAULT;
    static final int ROW_HOVER = BACKGROUND_HOVER;
    static final int FIELD = 0x90000000;
    static final int FIELD_HOVER = BACKGROUND_DARKER;
    static final int SCROLLBAR_TRACK = 0x96323232;
    static final int SCROLLBAR_THUMB = 0x96646464;
    static final int FINGERPRINT = THEME_LIGHTER;
    static final int WARNING = 0xFFFF8C30;
    static final int DANGER = 0xFFFF5555;
    static final int SUCCESS = 0xFF55FF55;

    private static final int SCROLLBAR_WIDTH = 7;
    private static final int ROW_SELECTION_BAR_WIDTH = 3;

    private enum ButtonStyle {

        NORMAL(BUTTON_IDLE, BUTTON_HOVER, TEXT_BUTTON_IDLE, TEXT_PRIMARY),
        PRIMARY(0xFF2B4A43, 0xFF365C53, TEXT_BUTTON_IDLE, TEXT_PRIMARY),
        DANGER(BUTTON_IDLE, BUTTON_HOVER, 0xFFFF8989, 0xFFFFA6A6);

        final int background;
        final int hoverBackground;
        final int label;
        final int hoverLabel;

        ButtonStyle(int background, int hoverBackground, int label, int hoverLabel) {
            this.background = background;
            this.hoverBackground = hoverBackground;
            this.label = label;
            this.hoverLabel = hoverLabel;
        }
    }

    private WawelAuthStyle() {}

    static int accent() {
        return ensureAlpha(
            SodiumGuiTheme.getDefault()
                .getAccentColor());
    }

    static IDrawable rect(int color) {
        return new Rectangle().color(color);
    }

    static IDrawable verticalGradient(int colorTop, int colorBottom) {
        return new Rectangle().verticalGradient(colorTop, colorBottom);
    }

    static IDrawable panelBackground() {
        return verticalGradient(BACKGROUND_LIGHT, BACKGROUND_DEFAULT);
    }

    static IDrawable listBackground() {
        return verticalGradient(BACKGROUND_LIGHT, BACKGROUND_DEFAULT);
    }

    static IDrawable flat(int color, BooleanSupplier selected) {
        return flat(color, selected, WawelAuthStyle::accent);
    }

    static IDrawable flat(int color, BooleanSupplier selected, IntSupplier accentColor) {
        return (context, x, y, width, height, widgetTheme) -> {
            Gui.drawRect(x, y, x + width, y + height, color);
            if (selected != null && selected.getAsBoolean()) {
                Gui.drawRect(x, y + height - 1, x + width, y + height, accentColor.getAsInt());
            }
        };
    }

    private static IDrawable underlined(int color) {
        return (context, x, y, width, height, widgetTheme) -> {
            Gui.drawRect(x, y, x + width, y + height, color);
            Gui.drawRect(x, y + height - 1, x + width, y + height, accent());
        };
    }

    static IDrawable selectableRow(int idleColor, BooleanSupplier selected, IntSupplier accentColor) {
        return (context, x, y, width, height, widgetTheme) -> {
            int color = selected != null && selected.getAsBoolean() ? ROW_SELECTED : idleColor;
            Gui.drawRect(x, y, x + width, y + height, color);
            if (selected != null && selected.getAsBoolean()) {
                Gui.drawRect(x + width - ROW_SELECTION_BAR_WIDTH, y, x + width, y + height, accentColor.getAsInt());
            }
        };
    }

    static IDrawable dynamicRect(IntSupplier color) {
        return new IDrawable() {

            @Override
            public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme widgetTheme) {
                Gui.drawRect(x, y, x + width, y + height, color.getAsInt());
            }
        };
    }

    static ButtonWidget<?> button(ButtonWidget<?> button) {
        button.background(rect(BUTTON_IDLE))
            .hoverBackground(rect(BUTTON_HOVER));
        return button;
    }

    static ButtonWidget<?> textButton(ButtonWidget<?> button, int width, String key) {
        return textButton(button, width, () -> key);
    }

    static ButtonWidget<?> textButton(ButtonWidget<?> button, int width, Supplier<String> key) {
        return textButton(button, width, key, () -> true);
    }

    static ButtonWidget<?> textButton(ButtonWidget<?> button, int width, String key, BooleanSupplier enabled) {
        return textButton(button, width, () -> key, enabled);
    }

    static ButtonWidget<?> textButton(ButtonWidget<?> button, int width, Supplier<String> key,
        BooleanSupplier enabled) {
        return labeledButton(button, width, key, enabled, ButtonStyle.NORMAL);
    }

    static ButtonWidget<?> primaryButton(ButtonWidget<?> button, int width, String key) {
        return primaryButton(button, width, key, () -> true);
    }

    static ButtonWidget<?> primaryButton(ButtonWidget<?> button, int width, String key, BooleanSupplier enabled) {
        return primaryButton(button, width, () -> key, enabled);
    }

    static ButtonWidget<?> primaryButton(ButtonWidget<?> button, int width, Supplier<String> key,
        BooleanSupplier enabled) {
        return labeledButton(button, width, key, enabled, ButtonStyle.PRIMARY);
    }

    static ButtonWidget<?> dangerTextButton(ButtonWidget<?> button, int width, String key) {
        return dangerTextButton(button, width, key, () -> true);
    }

    static ButtonWidget<?> dangerTextButton(ButtonWidget<?> button, int width, String key, BooleanSupplier enabled) {
        return labeledButton(button, width, () -> key, enabled, ButtonStyle.DANGER);
    }

    private static ButtonWidget<?> labeledButton(ButtonWidget<?> button, int width, Supplier<String> key,
        BooleanSupplier enabled, ButtonStyle style) {
        button.background(dynamicRect(() -> enabled.getAsBoolean() ? style.background : BUTTON_DISABLED))
            .hoverBackground(dynamicRect(() -> enabled.getAsBoolean() ? style.hoverBackground : BUTTON_DISABLED));
        button.overlay(
            IKey.dynamic(() -> GuiText.ellipsizeToPixelWidth(GuiText.tr(key.get()), width))
                .color(
                    () -> enabled.getAsBoolean() ? button.isBelowMouse() ? style.hoverLabel : style.label
                        : TEXT_DISABLED));
        return button;
    }

    static ButtonWidget<?> button(ButtonWidget<?> button, BooleanSupplier selected) {
        button.background(flat(BUTTON_IDLE, selected))
            .hoverBackground(flat(BUTTON_HOVER, selected));
        return button;
    }

    static ButtonWidget<?> rowButton(ButtonWidget<?> button, BooleanSupplier selected) {
        return rowButton(button, selected, WawelAuthStyle::accent);
    }

    static ButtonWidget<?> rowButton(ButtonWidget<?> button, BooleanSupplier selected, IntSupplier accentColor) {
        button.background(selectableRow(ROW_IDLE, selected, accentColor))
            .hoverBackground(selectableRow(ROW_HOVER, selected, accentColor));
        return button;
    }

    static ButtonWidget<?> iconButton(ButtonWidget<?> button) {
        button.disableThemeBackground(true)
            .disableHoverThemeBackground(true);
        return button;
    }

    static final int FORM_PADDING = 10;
    static final int FORM_GAP = 6;

    static Column form(ModularPanel panel, int width) {
        Column content = new Column();
        content.widthRel(1.0f)
            .coverChildrenHeight()
            .background(IDrawable.EMPTY)
            .disableHoverBackground();
        dialog(panel).width(width)
            .coverChildrenHeight()
            .padding(FORM_PADDING)
            .child(content);
        return content;
    }

    static Widget<?> formGap() {
        return new Widget<>().size(1, FORM_GAP);
    }

    /** Omit unavailable actions and share the row between visible buttons. */
    static Row actions(ButtonWidget<?>... buttons) {
        Row row = new Row();
        row.widthRel(1.0f)
            .height(18)
            .childPadding(FORM_GAP)
            .collapseDisabledChild();
        for (ButtonWidget<?> button : buttons) {
            if (button == null) continue;
            row.child(
                button.expanded()
                    .heightRel(1.0f));
        }
        return row;
    }

    static <T extends ModularPanel> T dialog(T dialog) {
        dialog.background((context, x, y, width, height, theme) -> PopupFrame.draw(x, y, width, height))
            .disableHoverBackground();
        return dialog;
    }

    static TextFieldWidget textField(TextFieldWidget field) {
        field.background(underlined(FIELD))
            .hoverBackground(underlined(FIELD_HOVER))
            .setTextColor(TEXT_PRIMARY)
            .hintColor(TEXT_SECONDARY)
            .setMarkedColor(accent());
        return field;
    }

    static void styleList(ListWidget<?, ?> list) {
        VerticalScrollData scrollData = new VerticalScrollData(false, SCROLLBAR_WIDTH);
        scrollData.texture(rect(SCROLLBAR_THUMB));
        list.scrollDirection(scrollData)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .showScrollShadows(false);
        list.getScrollArea()
            .setScrollBarBackgroundColor(SCROLLBAR_TRACK);
    }

    private static int ensureAlpha(int color) {
        return (color & 0xFF000000) == 0 ? color | 0xFF000000 : color;
    }
}

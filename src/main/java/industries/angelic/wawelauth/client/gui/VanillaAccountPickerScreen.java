package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.PopupFrame.FORM_GAP;
import static industries.angelic.wawelauth.client.gui.StandalonePickerLayout.EDIT;
import static industries.angelic.wawelauth.client.gui.StandalonePickerLayout.PAD;
import static industries.angelic.wawelauth.client.gui.StandalonePickerLayout.ROW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.picker.PickerList;
import industries.angelic.wawelauth.compat.ScrollAxis;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

/** Standalone account chooser. PickerTarget owns binding and join resumption. */
@SideOnly(Side.CLIENT)
final class VanillaAccountPickerScreen extends ScrollableScreen {

    private final Scrollbar bar = new Scrollbar();

    private final StandaloneBackdrop backdrop;

    private enum Column {
        FULL,
        LEFT,
        RIGHT
    }

    private static final int MANAGE = 1;
    private static final int CANCEL = 2;
    private static final int PROXY = 3;
    private static final int LAN = 4;
    private static final int LOCAL = 5;
    private static final int LOGIN = 6;
    private static final int REGISTER = 7;
    private static final int ASSISTANCE = 8;
    private static final int CLOSE = 9;
    private static final int ROW_BASE = 100;
    private static final int EDIT_BASE = 10000;
    private static final ResourceLocation EDIT_ICON = new ResourceLocation("wawelauth", "textures/unauthed.png");

    private final GuiScreen parent;
    private final PickerTarget target;
    private final PickerList list;
    private final Map<String, ClientProvider> providers = new HashMap<>();
    private final ScrollAxis wheelAxis = new ScrollAxis();
    private final String status;
    private final String automatic;
    private final List<GuiButton> actions = new ArrayList<>();
    private StandalonePickerLayout layout;
    private GuiButton assistance;
    private GuiButton closeButton;
    private GuiButton focusedAction;
    private boolean keyboardFocus;
    private float scrollPixels;
    private int hoveredLabel = -1;
    private long hoverStart;
    private String clippedLabel;

    VanillaAccountPickerScreen(GuiScreen parent, PickerTarget target, String status) {
        this.parent = parent;
        // Reopening from a dialog must restore the list behind the picker, never the closed dialog.
        backdrop = new StandaloneBackdrop(parent);
        this.target = target;
        list = new PickerList(target.picker);
        // The picker is a snapshot. Avoid a database query per face per frame.
        WawelClient client = WawelClient.instance();
        if (client != null) for (AccountPicker.Row row : target.picker.rows) {
            if (!providers.containsKey(row.provider))
                providers.put(row.provider, client.resolveProviderByName(row.provider));
        }
        this.status = status == null || status.isEmpty() ? null : status;
        automatic = target.picker.target.isWorld() ? target.automaticLabel() : null;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        actions.clear();
        focusedAction = null;
        boolean join = target.picker.target == AccountPicker.Target.JOIN;
        String manage = "wawelauth.gui.common.manage_accounts";
        String local = "wawelauth.gui.server_picker.manage_local_auth";
        String proxy = "wawelauth.gui.server_picker.server_proxy";
        String lan = "wawelauth.gui.lan_providers.button";
        boolean hasLocal = target.showLocalControls();
        String utility = target.server != null ? proxy : target.worldDirectory != null ? lan : null;
        int rows = 1;
        if (hasLocal) rows++;
        if (utility != null) rows++;
        if (target.canEditServerLogin) rows++;
        if (target.showLocalActions) rows++;
        if (join) rows++;
        layout = new StandalonePickerLayout(
            width,
            height,
            list.size(),
            target.server != null,
            status != null,
            rows,
            PopupFrame.CONTROL_HEIGHT);
        list.resize(layout.rows);
        bar.layout(layout.left + layout.listWidth, layout.top, layout.area, layout.area, list.size() * ROW);
        snapToList();
        // One extra slot for a partially visible row during smooth scrolling.
        for (int slot = 0; slot < Math.min(layout.rows + 1, list.size()); slot++) {
            buttonList.add(new RowButton(slot, false));
            buttonList.add(new RowButton(slot, true));
        }
        int y = layout.actions;
        button(MANAGE, y, manage, true, Column.FULL);
        if (hasLocal) button(LOCAL, y += layout.stride, local, target.localAvailable, Column.FULL);
        if (utility != null) {
            button(target.server != null ? PROXY : LAN, y += layout.stride, utility, true, Column.FULL);
        }
        if (target.canEditServerLogin) {
            assistance = button(ASSISTANCE, y += layout.stride, target.serverLoginKey(), true, Column.FULL);
        }
        if (join) button(CANCEL, y += layout.stride, "gui.cancel", true, Column.FULL);
        if (target.showLocalActions) {
            y += layout.stride;
            button(LOGIN, y, "wawelauth.gui.common.login", target.localAvailable, Column.LEFT);
            button(REGISTER, y, "wawelauth.gui.common.register", target.localActions.canRegister(), Column.RIGHT);
        }
        closeButton = new CloseButton(join ? CLOSE : CANCEL);
        buttonList.add(closeButton);
    }

    private GuiButton button(int id, int y, String key, boolean enabled, Column column) {
        int half = (layout.width - FORM_GAP) / 2;
        int x = layout.left + (column == Column.RIGHT ? half + FORM_GAP : 0);
        int w = column == Column.LEFT ? half : layout.left + layout.width - x;
        GuiButton button = new PopupFrame.Button(
            id,
            x,
            y,
            w,
            GuiText.tr(key),
            id == LOGIN ? PopupFrame.ButtonStyle.PRIMARY : PopupFrame.ButtonStyle.NORMAL);
        button.enabled = enabled;
        buttonList.add(button);
        actions.add(button);
        return button;
    }

    private int maxScroll() {
        return Math.max(0, list.size() - layout.rows) * ROW;
    }

    private void snapToList() {
        wheelAxis.stop();
        scrollPixels = list.first() * ROW;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        backdrop.draw(this);
        int x = layout.left;
        PopupFrame.draw(x - PAD, layout.header - PAD, layout.width + 2 * PAD, layout.panelHeight);
        clippedLabel = null;
        String title = target.title();
        if (target.server != null) {
            title = GuiText.tr(
                target.picker.target == AccountPicker.Target.JOIN ? "wawelauth.gui.server_picker.join_heading"
                    : "wawelauth.gui.server_picker.heading");
            String name = target.server.serverName;
            if (name == null || name.isEmpty()) name = GuiText.tr("wawelauth.gui.common.server");
            heading(name, layout.header + 12, layout.width, 10, PopupFrame.TEXT_SECONDARY, mouseX, mouseY);
        }
        heading(title, layout.header, layout.width - 16, 12, PopupFrame.THEME_LIGHTER, mouseX, mouseY);
        if (status != null) heading(status, layout.top + layout.area + 6, layout.width, 10, 0xFF55FF55, mouseX, mouseY);

        scrollPixels = wheelAxis.position(scrollPixels, maxScroll());
        int offset = Math.round(scrollPixels);
        list.scroll(offset / ROW - list.first());
        bar.draw(Gui::drawRect, offset);

        super.drawScreen(mouseX, mouseY, partialTicks);
        if (focusedAction != null) {
            int y = focusedAction.yPosition + focusedAction.height;
            drawRect(
                focusedAction.xPosition,
                y - 1,
                focusedAction.xPosition + focusedAction.width,
                y,
                PopupFrame.accent());
        }
        tooltip(mouseX, mouseY, offset);
    }

    private void heading(String text, int top, int limit, int h, int color, int mouseX, int mouseY) {
        String visible = GuiText.ellipsizeToPixelWidth(text, limit);
        fontRendererObj.drawString(visible, layout.left, top + (h - 8) / 2, color);
        if (!visible.equals(text) && mouseX >= layout.left
            && mouseX < layout.left + limit
            && mouseY >= top
            && mouseY < top + h) clippedLabel = text;
    }

    private void tooltip(int x, int y, int offset) {
        if (!layout.contains(x, y)) hoveredLabel = -1;
        if (clippedLabel != null) {
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(clippedLabel, width / 2 - 24),
                x,
                y,
                fontRendererObj);
        } else if (assistance != null && assistance.func_146115_a()) {
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(
                    GuiText.tr("wawelauth.gui.server_login.tooltip"),
                    Math.max(72, width / 2 - 24)),
                x,
                y,
                fontRendererObj);
        } else if (closeButton.func_146115_a()) {
            drawHoveringText(
                Collections.singletonList(GuiText.tr("wawelauth.gui.common.close")),
                x,
                y,
                fontRendererObj);
        } else if (layout.contains(x, y)) {
            int index = (offset + y - layout.top) / ROW;
            if (index >= list.size()) return;
            AccountPicker.Row row = list.row(index);
            if (row == null) return;
            int labelX = layout.left + (row.uuid == null ? 14 : 24);
            if (x >= layout.left + layout.listWidth - EDIT) {
                drawHoveringText(
                    Collections.singletonList(GuiText.tr("wawelauth.gui.server_picker.manage_account")),
                    x,
                    y,
                    fontRendererObj);
            } else if (x < labelX) {
                drawHoveringText(
                    Arrays.asList(
                        GuiText.tr("wawelauth.gui.server_picker.tooltip.provider", row.providerLabel),
                        StatusColors.getLabel(row.status)),
                    x,
                    y,
                    fontRendererObj);
            } else if (hoveredLabel != index) {
                hoveredLabel = index;
                hoverStart = Minecraft.getSystemTime();
            } else if (Minecraft.getSystemTime() - hoverStart >= 1000) {
                drawHoveringText(
                    Arrays.asList(
                        GuiText.tr("wawelauth.gui.server_picker.tooltip.account", row.name == null ? "?" : row.name),
                        GuiText.tr("wawelauth.gui.server_picker.tooltip.provider", row.providerLabel)),
                    x,
                    y,
                    fontRendererObj);
            }
        }
    }

    private final class CloseButton extends GuiButton {

        CloseButton(int id) {
            super(id, layout.left + layout.width - 12, layout.header, 12, 12, "");
        }

        @Override
        public void drawButton(Minecraft mc, int x, int y) {
            field_146123_n = mousePressed(mc, x, y);
            if (field_146123_n)
                drawRect(xPosition, yPosition, xPosition + width, yPosition + height, PopupFrame.BUTTON_HOVER);
            int color = field_146123_n ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_BUTTON_IDLE;
            int left = xPosition + 2;
            int top = yPosition + 2;
            for (int i = 0; i < 7; i++) {
                drawRect(left + i, top + i, left + i + 1, top + i + 1, color);
                drawRect(left + 6 - i, top + i, left + 7 - i, top + i + 1, color);
            }
        }
    }

    private final class RowButton extends GuiButton {

        private final int slot;
        private final boolean edit;
        private int renderedIndex;

        RowButton(int slot, boolean edit) {
            super(
                (edit ? EDIT_BASE : ROW_BASE) + slot,
                edit ? layout.left + layout.listWidth - EDIT : layout.left,
                layout.top + slot * ROW,
                edit ? EDIT : layout.listWidth - EDIT - 1,
                ROW,
                "");
            this.slot = slot;
            this.edit = edit;
            visible = false;
        }

        @Override
        public boolean mousePressed(Minecraft mc, int x, int y) {
            return layout.contains(x, y) && super.mousePressed(mc, x, y);
        }

        @Override
        public void drawButton(Minecraft mc, int x, int y) {
            renderedIndex = list.first() + slot;
            int bottom = layout.top + layout.area;
            yPosition = layout.top + renderedIndex * ROW - Math.round(scrollPixels);
            visible = renderedIndex < list.size() && yPosition < bottom && yPosition + height > layout.top;
            if (!visible) return;
            AccountPicker.Row row = list.row(renderedIndex);
            if (edit && row == null) {
                visible = false;
                return;
            }
            if (!edit) width = row == null ? layout.listWidth : layout.listWidth - EDIT - 1;
            boolean clipped = yPosition < layout.top || yPosition + height > bottom;
            if (clipped) PopupFrame.beginScissor(mc, layout.left, layout.top, layout.listWidth, layout.area);
            try {
                boolean hover = mousePressed(mc, x, y);
                if (edit) drawEdit(hover);
                else {
                    // The row also highlights while hovering its separate manage button.
                    boolean overEdit = layout.contains(x, y) && x > xPosition + width
                        && y >= yPosition
                        && y < yPosition + height;
                    drawAccount(row, hover || overEdit);
                }
            } finally {
                if (clipped) PopupFrame.endScissor();
            }
        }

        private void drawEdit(boolean hover) {
            drawRect(
                xPosition,
                yPosition,
                xPosition + width,
                yPosition + height,
                hover ? PopupFrame.BUTTON_HOVER : PopupFrame.BUTTON_IDLE);
            PopupFrame.texture(
                EDIT_ICON,
                xPosition + 1,
                yPosition,
                width,
                height,
                hover ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_SECONDARY);
        }

        private void drawAccount(AccountPicker.Row row, boolean hover) {
            boolean selected = row == null ? target.picker.selectedId < 0 : target.picker.selectedId == row.id;
            boolean focused = keyboardFocus && focusedAction == null && list.focus() == renderedIndex;
            PopupFrame.row(xPosition, yPosition, width, height, selected, hover || focused);
            if (focused)
                drawRect(xPosition, yPosition + height - 1, xPosition + width, yPosition + height, PopupFrame.accent());
            boolean active = selected || hover || focused;
            int color = active ? PopupFrame.THEME_LIGHTER : PopupFrame.TEXT_SECONDARY;
            if (row == null) {
                fontRendererObj.drawString(
                    GuiText.ellipsizeToPixelWidth(automatic, width - 8),
                    xPosition + 4,
                    yPosition + 4,
                    color);
                return;
            }
            int left = xPosition + 2;
            if (row.uuid != null) {
                AccountFace.draw(
                    row.name == null ? "?" : row.name,
                    row.uuid,
                    providers.get(row.provider),
                    left,
                    yPosition + 4,
                    8,
                    8,
                    active ? 1 : 0.6f);
                left += 10;
            }
            int top = yPosition + 4;
            drawRect(left + 1, top, left + 9, top + 8, 0xFF2A2A2A);
            drawRect(left + 2, top + 1, left + 8, top + 7, StatusColors.getColor(row.status));
            int labelX = left + 12;
            String name = target.accountLabel(row, Math.min(153, xPosition + width - labelX - 3));
            fontRendererObj.drawString(name, labelX, top, color);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (!target.picker.isOpen() || !button.enabled) return;
        if (button instanceof RowButton account) {
            // Input can arrive between changing the viewport and drawing its new rows.
            if (account.edit) manage(account.renderedIndex);
            else select(account.renderedIndex);
        } else {
            switch (button.id) {
                case CANCEL, CLOSE -> close();
                case MANAGE -> leave(AccountNavigator::openAccounts);
                case LOCAL -> leave(() -> AccountNavigator.openForLocalAuth(target.server));
                case PROXY -> dialog(PickerTarget.Dialog.PROXY);
                case ASSISTANCE -> {
                    target.cycleServerLogin();
                    button.displayString = GuiText.tr(target.serverLoginKey());
                }
                case LAN -> dialog(PickerTarget.Dialog.LAN);
                case LOGIN, REGISTER -> localAction(button);
            }
        }
    }

    private void localAction(GuiButton button) {
        button.enabled = false;
        button.displayString = GuiText.tr("wawelauth.gui.local_auth.status.resolving");
        target.resolveLocalProvider(provider -> {
            if (mc.currentScreen != this) return;
            if (provider == null || !target.matchesLocalProvider(provider)) {
                leave(() -> AccountNavigator.openForLocalAuth(target.server));
                return;
            }
            AccountNavigator.openVanillaForm(parent, target.refresh(), provider, button.id == REGISTER);
        });
    }

    GuiScreen parentScreen() {
        return parent;
    }

    private void dialog(PickerTarget.Dialog dialog) {
        AccountNavigator.openDialog(target, dialog);
    }

    private void manage(int index) {
        if (index < 0) return;
        AccountPicker.Row row = list.row(index);
        if (row != null) leave(() -> AccountNavigator.openForProvider(row.provider, row.id));
    }

    private void select(int index) {
        if (index >= 0 && target.picker.isOpen()) target.select(list.row(index), false, this::close, this::leave);
    }

    private void close() {
        mc.displayGuiScreen(parent);
    }

    private void leave(Runnable action) {
        close();
        action.run();
    }

    @Override
    public void onGuiClosed() {
        wheelAxis.stop();
        target.picker.cancel();
    }

    private void tab(boolean reverse) {
        // The list occupies one tab stop. Its arrows move between accounts.
        int index = actions.indexOf(focusedAction);
        do {
            index += reverse ? -1 : 1;
            if (index < -1) index = actions.size() - 1;
            if (index == actions.size()) index = -1;
            focusedAction = index < 0 ? null : actions.get(index);
        } while (focusedAction == null ? list.size() == 0 : !focusedAction.enabled);
    }

    @Override
    protected void keyTyped(char character, int key) {
        keyboardFocus = true;
        switch (key) {
            case Keyboard.KEY_ESCAPE -> close();
            case Keyboard.KEY_TAB -> tab(isShiftKeyDown());
            case Keyboard.KEY_UP -> list.move(-1);
            case Keyboard.KEY_DOWN -> list.move(1);
            case Keyboard.KEY_PRIOR -> list.move(-layout.rows);
            case Keyboard.KEY_NEXT -> list.move(layout.rows);
            case Keyboard.KEY_HOME -> list.move(-list.size());
            case Keyboard.KEY_END -> list.move(list.size());
            case Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER -> {
                if (focusedAction != null) actionPerformed(focusedAction);
                else if (isShiftKeyDown()) manage(list.focus());
                else select(list.focus());
            }
            default -> {
                return;
            }
        }
        if (key != Keyboard.KEY_TAB && key != Keyboard.KEY_RETURN && key != Keyboard.KEY_NUMPADENTER)
            focusedAction = null;
        snapToList();
    }

    @Override
    protected boolean scrollbar(Scrollbar.Event event, int x, int y) {
        if (!bar.handle(event, x, y, Math.round(scrollPixels), next -> scrollPixels = next)) return false;
        wheelAxis.stop();
        keyboardFocus = false;
        focusedAction = null;
        return true;
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int rows = -Integer.signum(Mouse.getEventDWheel());
        if (rows != 0 || Mouse.getEventButtonState()) {
            keyboardFocus = false;
            focusedAction = null;
        }
        if (rows != 0 && !wheelAxis.wheel(scrollPixels, rows * ROW, maxScroll())) {
            list.scroll(rows);
            snapToList();
        }
    }
}

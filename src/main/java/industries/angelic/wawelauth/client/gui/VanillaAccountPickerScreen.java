package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;
import java.util.Collections;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.picker.PickerList;

/** Optional 1.7.10 renderer. The same target handles storage and connection resumption for both views. */
@SideOnly(Side.CLIENT)
final class VanillaAccountPickerScreen extends GuiScreen {

    private static final int ROW_HEIGHT = 26;
    private static final int MANAGE = 1;
    private static final int CANCEL = 2;
    private static final int PROXY = 3;
    private static final int LAN = 4;
    private static final int LOCAL = 5;
    private static final int LOGIN = 6;
    private static final int REGISTER = 7;
    private static final int REMINDER = 8;
    private static final int ROW_BASE = 100;
    private static final int EDIT_BASE = 10000;

    private final GuiScreen parent;
    private final PickerTarget target;
    private final PickerList list;
    private final String status;
    private final String automatic;
    private int left;
    private int top;
    private int listWidth;
    private int visibleRows;
    private GuiButton reminder;

    VanillaAccountPickerScreen(GuiScreen parent, PickerTarget target, String status) {
        this.parent = parent;
        this.target = target;
        list = new PickerList(target.picker);
        this.status = status;
        automatic = target.picker.target.isWorld() ? target.automaticLabel() : null;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        listWidth = Math.min(280, width - 24);
        left = (width - listWidth) / 2;
        int half = (listWidth - 4) / 2;
        int right = left + half + 4;
        int y = height - 28;
        button(MANAGE, left, y, half, "wawelauth.gui.common.manage_accounts", true);
        button(CANCEL, right, y, half, "gui.cancel", true);
        if (target.server != null) {
            y -= 24;
            if (target.canEditServerLogin) {
                reminder = button(REMINDER, left, y, listWidth, target.serverLoginLabel(), true);
                y -= 24;
            }
            if (target.showLocalControls()) {
                button(PROXY, left, y, half, "wawelauth.gui.server_picker.server_proxy", true);
                button(LOCAL, right, y, half, "wawelauth.gui.server_picker.manage_local_auth", target.localAvailable);
            } else {
                button(PROXY, left, y, listWidth, "wawelauth.gui.server_picker.server_proxy", true);
            }
            if (target.showLocalActions) {
                y -= 24;
                button(LOGIN, left, y, half, "wawelauth.gui.common.login", target.localAvailable);
                button(REGISTER, right, y, half, "wawelauth.gui.common.register", target.canRegister);
            }
        } else if (target.worldDirectory != null) {
            y -= 24;
            button(LAN, left, y, listWidth, "wawelauth.gui.lan_providers.button", true);
        }

        int header = status == null ? 28 : 42;
        visibleRows = Math.max(1, (y - header - 8) / ROW_HEIGHT);
        top = header + (y - header - visibleRows * ROW_HEIGHT) / 2;
        list.resize(visibleRows);
        for (int slot = 0; slot < Math.min(visibleRows, list.size()); slot++) {
            int rowY = top + slot * ROW_HEIGHT;
            buttonList.add(new RowButton(slot, rowY));
            buttonList.add(new GuiButton(EDIT_BASE + slot, left + listWidth - 24, rowY + 3, 22, 20, "...") {

                @Override
                public void drawButton(Minecraft mc, int mouseX, int mouseY) {
                    visible = list.row(list.first() + id - EDIT_BASE) != null;
                    super.drawButton(mc, mouseX, mouseY);
                }
            });
        }
    }

    private GuiButton button(int id, int x, int y, int width, String key, boolean enabled) {
        GuiButton button = new GuiButton(
            id,
            x,
            y,
            width,
            20,
            GuiText.ellipsizeToPixelWidth(GuiText.tr(key), width - 8));
        button.enabled = enabled;
        buttonList.add(button);
        return button;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(
            fontRendererObj,
            GuiText.ellipsizeToPixelWidth(target.title(), width - 16),
            width / 2,
            11,
            0xFFFFFF);
        if (status != null) {
            drawCenteredString(
                fontRendererObj,
                GuiText.ellipsizeToPixelWidth(status, width - 16),
                width / 2,
                25,
                0x80FF90);
        }
        int area = visibleRows * ROW_HEIGHT;
        drawRect(left - 2, top - 2, left + listWidth + 2, top + area + 2, 0x99000000);
        if (list.size() == 0) {
            drawCenteredString(
                fontRendererObj,
                GuiText.tr("wawelauth.gui.common.no_account_selected"),
                width / 2,
                top + area / 2 - 4,
                0xAAAAAA);
        } else if (visibleRows < list.size()) {
            int bar = Math.max(6, area * visibleRows / list.size());
            int pos = top + (area - bar) * list.first() / (list.size() - visibleRows);
            drawRect(left + listWidth + 4, pos, left + listWidth + 7, pos + bar, 0xFFA0A0A0);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (reminder != null && reminder.func_146115_a()) {
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(
                    GuiText.tr("wawelauth.gui.server_login.tooltip"),
                    Math.max(72, width / 2 - 24)),
                mouseX,
                mouseY,
                fontRendererObj);
        }
        if (mouseX < left || mouseX >= left + listWidth || mouseY < top || mouseY >= top + area) return;
        int index = list.first() + (mouseY - top) / ROW_HEIGHT;
        if (index >= list.size()) return;
        AccountPicker.Row row = list.row(index);
        if (row == null) return;
        if (mouseX >= left + listWidth - 24) {
            drawHoveringText(
                Collections.singletonList(GuiText.tr("wawelauth.gui.server_picker.manage_account")),
                mouseX,
                mouseY,
                fontRendererObj);
        } else if (mouseX < left + 30) {
            drawHoveringText(
                Arrays.asList(
                    GuiText.tr("wawelauth.gui.server_picker.tooltip.provider", row.providerLabel),
                    StatusColors.getLabel(row.status)),
                mouseX,
                mouseY,
                fontRendererObj);
        }
    }

    private final class RowButton extends GuiButton {

        private final int slot;

        RowButton(int slot, int y) {
            super(ROW_BASE + slot, left, y, listWidth - 26, ROW_HEIGHT - 1, "");
            this.slot = slot;
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            int index = list.first() + slot;
            AccountPicker.Row row = list.row(index);
            boolean selected = row == null ? target.picker.selectedId < 0 : target.picker.selectedId == row.id;
            boolean hover = mouseX >= xPosition && mouseX < xPosition + width
                && mouseY >= yPosition
                && mouseY < yPosition + height;
            int end = xPosition + width;
            int bottom = yPosition + height;
            if (index == list.focus()) drawRect(xPosition, yPosition, end, bottom, 0xFFB0B0B0);
            drawRect(xPosition + 1, yPosition + 1, end - 1, bottom - 1, hover ? 0xFF404558 : 0xFF191919);
            if (selected) drawRect(xPosition + 1, yPosition + 1, xPosition + 4, bottom - 1, 0xFF61E8D3);
            int color = hover ? 0xFFFFA0 : 0xFFFFFF;
            if (row == null) {
                drawString(
                    fontRendererObj,
                    GuiText.ellipsizeToPixelWidth(automatic, width - 16),
                    xPosition + 8,
                    yPosition + 9,
                    color);
                return;
            }
            String name = row.name == null ? "?" : row.name;
            AccountFace.draw(name, row.uuid, row.provider, xPosition + 8, yPosition + 4, 16, 16, 1);
            drawRect(xPosition + 21, yPosition + 16, xPosition + 27, yPosition + 22, StatusColors.getColor(row.status));
            drawString(
                fontRendererObj,
                GuiText.ellipsizeToPixelWidth(name, width - 38),
                xPosition + 32,
                yPosition + 4,
                color);
            drawString(
                fontRendererObj,
                GuiText.ellipsizeToPixelWidth(row.providerLabel, width - 38),
                xPosition + 32,
                yPosition + 14,
                0xAAAAAA);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (!target.picker.isOpen()) return;
        if (button.id >= EDIT_BASE) {
            AccountPicker.Row row = list.row(list.first() + button.id - EDIT_BASE);
            if (row != null) leave(() -> AccountNavigator.openForProvider(row.provider, row.id));
        } else if (button.id >= ROW_BASE) {
            select(list.first() + button.id - ROW_BASE);
        } else {
            switch (button.id) {
                case CANCEL -> close();
                case MANAGE -> leave(AccountNavigator::openAccounts);
                case LOCAL -> leave(() -> AccountNavigator.openForLocalAuth(target.server));
                case PROXY -> dialog(PickerTarget.Dialog.PROXY);
                case REMINDER -> {
                    target.cycleServerLogin();
                    button.displayString = GuiText
                        .ellipsizeToPixelWidth(GuiText.tr(target.serverLoginLabel()), listWidth - 8);
                }
                case LAN -> dialog(PickerTarget.Dialog.LAN);
                case LOGIN -> login(button);
                case REGISTER -> dialog(PickerTarget.Dialog.REGISTER);
            }
        }
    }

    private void login(GuiButton button) {
        if (!button.enabled) return;
        button.enabled = false;
        button.displayString = GuiText
            .ellipsizeToPixelWidth(GuiText.tr("wawelauth.gui.local_auth.status.resolving"), button.width - 8);
        target.resolveLocalProvider(provider -> {
            if (mc.currentScreen != this) return;
            if (provider == null || !target.matchesLocalProvider(provider)) {
                leave(() -> AccountNavigator.openForLocalAuth(target.server));
                return;
            }
            AccountNavigator.openVanillaLogin(parent, target.refresh(), provider);
        });
    }

    private void dialog(PickerTarget.Dialog dialog) {
        leave(() -> AccountNavigator.openDialog(target, dialog));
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
        target.picker.cancel();
    }

    @Override
    protected void keyTyped(char character, int key) {
        switch (key) {
            case Keyboard.KEY_ESCAPE -> close();
            case Keyboard.KEY_UP -> list.move(-1);
            case Keyboard.KEY_DOWN -> list.move(1);
            case Keyboard.KEY_PRIOR -> list.move(-visibleRows);
            case Keyboard.KEY_NEXT -> list.move(visibleRows);
            case Keyboard.KEY_HOME -> list.move(-list.size());
            case Keyboard.KEY_END -> list.move(list.size());
            case Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER -> select(list.focus());
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        list.scroll(-Integer.signum(Mouse.getEventDWheel()));
    }
}

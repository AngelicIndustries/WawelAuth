package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.lan.LanProviders;

/** Edits the same per-world allow list from the picker and both LAN menus. */
final class StandaloneLanScreen extends ScrollableScreen {

    private final Scrollbar bar = new Scrollbar();

    private final StandaloneBackdrop backdrop = new StandaloneBackdrop();

    private static final int PAD = PopupFrame.FORM_PADDING;
    private static final int GAP = PopupFrame.FORM_GAP;
    private static final int ROW = 16;
    private static final int LIST_MARGIN = 4;
    private static final int HEADER = PAD + 14 + LIST_MARGIN;
    private static final int FOOTER = LIST_MARGIN + ROW + GAP + PopupFrame.CONTROL_HEIGHT + PAD;
    private final File directory;
    private final Runnable back;
    private List<LanProviders.Row> providers;
    private int x, y, inner, rows, first;
    private GuiButton offline;

    StandaloneLanScreen(File directory, Runnable back) {
        this.directory = directory;
        this.back = back;
    }

    private void refreshProviders() {
        WawelClient client = WawelClient.instance();
        providers = LanProviders.rows(directory, client == null ? null : client.getProviderRegistry());
    }

    @Override
    public void initGui() {
        refreshProviders();
        inner = Math.min(180, width - 2 * PAD - 10);
        rows = Math.min(Math.max(1, Math.min(8, (height - HEADER - FOOTER - 10) / ROW)), Math.max(1, providers.size()));
        x = (width - inner) / 2;
        y = (height - panelHeight()) / 2;
        bar.layout(x + inner - Scrollbar.WIDTH, y + HEADER, rows * ROW, rows, providers.size());
        rebuild();
    }

    private int panelHeight() {
        return HEADER + rows * ROW + FOOTER;
    }

    private void rebuild() {
        first = Math.max(0, Math.min(first, providers.size() - rows));
        buttonList.clear();
        for (int i = first; i < Math.min(first + rows, providers.size()); i++) {
            LanProviders.Row row = providers.get(i);
            addToggle(
                i,
                y + HEADER + ROW * (i - first),
                ProviderDisplayName.displayName(row.provider.getName()),
                row.accepted);
        }
        offline = addToggle(
            -1,
            y + HEADER + rows * ROW + LIST_MARGIN,
            GuiText.tr("wawelauth.gui.lan_providers.offline_players"),
            LanProviders.letsOthersIn(directory));
        buttonList.add(
            new PopupFrame.Button(
                -2,
                x,
                y + panelHeight() - PAD - PopupFrame.CONTROL_HEIGHT,
                inner,
                GuiText.tr("gui.done"),
                PopupFrame.ButtonStyle.PRIMARY));
    }

    private GuiButton addToggle(int id, int top, String label, boolean checked) {
        int gutter = id >= 0 && providers.size() > rows ? StandalonePickerLayout.SCROLLBAR : 0;
        GuiButton button = new Toggle(id, x, top, inner - gutter, label, checked);
        buttonList.add(button);
        return button;
    }

    /** Keep provider names and check marks on fixed columns as the allow list changes. */
    private static final class Toggle extends GuiButton {

        private final boolean checked;

        Toggle(int id, int x, int y, int width, String label, boolean checked) {
            super(id, x, y, width, ROW, label);
            this.checked = checked;
        }

        @Override
        public void drawButton(Minecraft mc, int x, int y) {
            if (!visible) return;
            field_146123_n = mousePressed(mc, x, y);
            PopupFrame.row(xPosition, yPosition, width, height, checked, field_146123_n);
            int left = xPosition + 4, top = yPosition + 3;
            drawRect(left, top, left + 9, top + 9, PopupFrame.TEXT_PRIMARY);
            drawRect(left + 1, top + 1, left + 8, top + 8, 0xFF1A1A1A);
            if (checked) drawRect(left + 2, top + 2, left + 7, top + 7, PopupFrame.TEXT_PRIMARY);
            mc.fontRenderer.drawString(
                GuiText.ellipsizeToPixelWidth(displayString, width - 20),
                xPosition + 18,
                yPosition + (height - mc.fontRenderer.FONT_HEIGHT) / 2 + 1,
                checked ? PopupFrame.THEME_LIGHTER : PopupFrame.TEXT_SECONDARY);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == -2) {
            back.run();
            return;
        }
        if (button == offline) {
            LanProviders.setLetsOthersIn(directory, !LanProviders.letsOthersIn(directory));
        } else {
            LanProviders.Row row = providers.get(button.id);
            LanProviders.setAccepted(directory, row.provider, !row.accepted);
        }
        refreshProviders();
        rebuild();
    }

    @Override
    protected boolean scrollbar(Scrollbar.Event event, int x, int y) {
        return bar.handle(event, x, y, first, next -> {
            first = next;
            rebuild();
        });
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int delta = Mouse.getEventDWheel();
        if (delta != 0 && mc.currentScreen == this && providers.size() > rows) {
            first -= Integer.signum(delta);
            rebuild();
        }
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN) back.run();
        if (key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) {
            first += key == Keyboard.KEY_DOWN ? 1 : -1;
            rebuild();
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        backdrop.draw(this);
        PopupFrame.draw(x - PAD, y, inner + PAD * 2, panelHeight());
        fontRendererObj
            .drawString(GuiText.tr("wawelauth.gui.lan_providers.title"), x, y + PAD + 3, PopupFrame.THEME_LIGHTER);
        bar.draw(Gui::drawRect, first);
        super.drawScreen(mouseX, mouseY, ticks);
        String tooltip = null;
        if (offline.mousePressed(mc, mouseX, mouseY)) tooltip = "offline_players_tooltip";
        else if (mouseX >= x && mouseX < x + inner && mouseY >= y + PAD && mouseY < y + PAD + 14)
            tooltip = "title_tooltip";
        if (tooltip != null) {
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(
                    GuiText.tr("wawelauth.gui.lan_providers." + tooltip),
                    Math.min(width / 2 - 24, 200)),
                mouseX,
                mouseY,
                fontRendererObj);
        }
    }
}

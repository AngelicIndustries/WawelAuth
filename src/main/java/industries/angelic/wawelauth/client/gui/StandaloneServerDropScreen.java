package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.PopupFrame.CONTROL_HEIGHT;
import static industries.angelic.wawelauth.client.gui.PopupFrame.FORM_GAP;
import static industries.angelic.wawelauth.client.gui.PopupFrame.FORM_PADDING;

import java.util.List;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.ServerData;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;

/** Show the hint and confirmation in the same popup. Later drops cannot change a pending confirmation. */
@SideOnly(Side.CLIENT)
public final class StandaloneServerDropScreen extends GuiScreen {

    private final StandaloneBackdrop backdrop = new StandaloneBackdrop();

    private static final int LINE = 12;
    private static final float DETAIL_SCALE = 0.85f;
    private static final long HINT_TIMEOUT_MS = 8000L;
    private static final String PREFIX = "wawelauth.gui.drop.";
    private final GuiScreen parent;
    private long lastPulse;
    private ServerData pending;
    private List<String> detail, error;
    private int x, y, inner, panelHeight;
    private boolean failed;

    public StandaloneServerDropScreen(GuiScreen parent) {
        this.parent = parent;
        pulse();
    }

    public void pulse() {
        lastPulse = System.currentTimeMillis();
    }

    public void dismissHint() {
        if (pending == null) mc.displayGuiScreen(parent);
    }

    public void confirm(String name, String address) {
        if (pending != null) return;
        pending = new ServerData(name, address);
        initGui();
    }

    @Override
    public void updateScreen() {
        if (System.currentTimeMillis() - lastPulse > HINT_TIMEOUT_MS) dismissHint();
    }

    @Override
    public void initGui() {
        buttonList.clear();
        inner = Math.min(pending == null ? 200 : 240, width - 2 * FORM_PADDING);
        x = (width - inner) / 2;
        // The complete destination needs to remain visible before accepting a drop.
        detail = fontRendererObj.listFormattedStringToWidth(
            pending == null ? GuiText.tr(PREFIX + "hint_subtitle") : pending.serverIP,
            (int) (inner / DETAIL_SCALE));
        panelHeight = pending == null ? 50 : 2 * FORM_PADDING + 14 + 2 * (LINE + 4) + FORM_GAP + CONTROL_HEIGHT;
        panelHeight += LINE * (detail.size() - 1);
        if (failed) {
            error = fontRendererObj.listFormattedStringToWidth(GuiText.tr("wawelauth.gui.server_login.failed"), inner);
            panelHeight += FORM_GAP + LINE * error.size();
        }
        y = (height - panelHeight) / 2;
        if (pending == null) return;
        int row = y + panelHeight - FORM_PADDING - CONTROL_HEIGHT;
        int half = (inner - FORM_GAP) / 2;
        buttonList.add(
            new PopupFrame.Button(
                0,
                x,
                row,
                half,
                GuiText.tr("wawelauth.gui.common.cancel"),
                PopupFrame.ButtonStyle.NORMAL));
        buttonList.add(
            new PopupFrame.Button(
                1,
                x + half + FORM_GAP,
                row,
                inner - half - FORM_GAP,
                GuiText.tr(PREFIX + "add_server"),
                PopupFrame.ButtonStyle.PRIMARY));
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        backdrop.draw(this);
        PopupFrame.draw(x - FORM_PADDING, y, inner + FORM_PADDING * 2, panelHeight);
        int top = y + FORM_PADDING;
        if (pending == null) {
            centered(GuiText.tr(PREFIX + "hint_title"), top + 5, 1f, PopupFrame.THEME_LIGHTER);
            for (String line : detail) {
                centered(line, top + 18.5f, DETAIL_SCALE, PopupFrame.TEXT_SECONDARY);
                top += LINE;
            }
            return;
        }
        String title = GuiText.ellipsizeToPixelWidth(GuiText.tr(PREFIX + "confirm_title"), inner);
        fontRendererObj.drawString(title, x, top + 3, PopupFrame.THEME_LIGHTER);
        String name = GuiText.ellipsizeToPixelWidth(pending.serverName, inner);
        fontRendererObj.drawString(name, x, top + 18, PopupFrame.TEXT_PRIMARY);
        top += 14 + LINE + 6;
        for (String line : detail) {
            PopupFrame.text(line, x, top + 2.5f, DETAIL_SCALE, PopupFrame.TEXT_SECONDARY);
            top += LINE;
        }
        if (failed) {
            top += FORM_GAP;
            for (String line : error) {
                fontRendererObj.drawString(line, x, top, PopupFrame.DANGER);
                top += LINE;
            }
        }
        super.drawScreen(mouseX, mouseY, ticks);
    }

    private void centered(String text, float top, float scale, int color) {
        float left = x + (inner - fontRendererObj.getStringWidth(text) * scale) / 2;
        PopupFrame.text(text, left, top, scale, color);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 0) {
            mc.displayGuiScreen(parent);
        } else if (button.id == 1 && pending != null) {
            if (ServerBindingPersistence.addServer(pending)) {
                mc.displayGuiScreen(new GuiMultiplayer(parent instanceof GuiMainMenu ? parent : new GuiMainMenu()));
            } else {
                failed = true;
                initGui();
            }
        }
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (key == Keyboard.KEY_ESCAPE) mc.displayGuiScreen(parent);
    }
}

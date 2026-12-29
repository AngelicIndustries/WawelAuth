package industries.angelic.wawelauth.client.gui;

import java.util.List;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.auth.AccountForm;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;

@SideOnly(Side.CLIENT)
abstract class VanillaFormScreen extends GuiScreen implements AccountForm.View {

    private final String provider;
    String status = "";
    Tone tone = Tone.PROGRESS;
    int left, top, formWidth;

    VanillaFormScreen(String provider) {
        this.provider = provider;
    }

    final void layout(int formHeight) {
        formWidth = Math.min(244, width - 32);
        left = (width - formWidth) / 2;
        top = (height - formHeight) / 2;
    }

    final void heading(String key) {
        drawDefaultBackground();
        drawHeading(key, width - 16);
    }

    final void drawHeading(String key, int maxWidth) {
        String title = GuiText.tr(key, ProviderDisplayName.displayName(provider));
        drawCenteredString(fontRendererObj, GuiText.ellipsizeToPixelWidth(title, maxWidth), width / 2, top, 0xFFFFFF);
    }

    /** Keep the full provider name visible before trust or deletion. */
    final void confirmationHeading(String key, String name) {
        drawDefaultBackground();
        List<String> lines = fontRendererObj.listFormattedStringToWidth(GuiText.tr(key, name), width - 16);
        for (int i = 0; i < lines.size(); i++) {
            drawCenteredString(fontRendererObj, lines.get(i), width / 2, top + 10 * i, 0xFFFFFF);
        }
    }

    final void position(GuiTextField field, int y, int size) {
        field.xPosition = left;
        field.yPosition = y;
        field.width = size;
        field.setSelectionPos(field.getSelectionEnd());
    }

    final GuiButton button(int id, int x, int y, int size, String label) {
        GuiButton button = new GuiButton(id, x, y, size, 20, label);
        buttonList.add(button);
        return button;
    }

    @Override
    public void message(String key, Tone tone) {
        text(GuiText.tr(key), tone);
    }

    @Override
    public void text(String text, Tone tone) {
        status = text == null ? "" : text;
        this.tone = tone;
    }

    @Override
    public void deviceCode(String code) {}

    final void drawStatus(int offset, int rows, boolean above, int mouseX, int mouseY) {
        List<String> lines = fontRendererObj.listFormattedStringToWidth(status, formWidth);
        int y = top + offset - (above ? Math.min(rows, lines.size()) * 10 : 0);
        int color = tone == Tone.ERROR ? 0xFF5555 : 0xFFFFFF;
        for (int i = 0; i < Math.min(rows, lines.size()); i++) {
            drawCenteredString(fontRendererObj, lines.get(i), width / 2, y + i * 10, color);
        }
        if (lines.size() > rows && mouseY >= y && mouseY < y + rows * 10) {
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(status, Math.max(72, width / 2 - 24)),
                mouseX,
                mouseY,
                fontRendererObj);
        }
    }
}

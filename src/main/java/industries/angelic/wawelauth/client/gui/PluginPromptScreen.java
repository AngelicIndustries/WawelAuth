package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.gui.GuiScreen;

import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;

/** In-game plugin prompts keep ticking on the current play connection. */
abstract class PluginPromptScreen extends GuiScreen {

    static final int GAP = PopupFrame.FORM_GAP;
    static final int ROW = PopupFrame.CONTROL_HEIGHT;
    static final int WIDTH = 240;
    private final String title;
    private final String destination;
    private String subtitle;
    private int top, headerHeight;
    int left, bodyY, buttonsY;

    PluginPromptScreen(String title, String destination) {
        this.title = title;
        this.destination = destination;
    }

    final void layout(int bodyHeight) {
        buttonList.clear();
        left = (width - WIDTH) / 2;
        subtitle = GuiText.ellipsizeToPixelWidth(destination, WIDTH);
        headerHeight = fontRendererObj.splitStringWidth(title, WIDTH) + 5;
        top = (height - (headerHeight + 10 + GAP + bodyHeight + ROW)) / 2;
        bodyY = top + headerHeight + 10 + GAP;
        buttonsY = bodyY + bodyHeight;
    }

    final PopupFrame.Button halfButton(int id, boolean right, int y, String key, ButtonStyle style) {
        int half = (WIDTH - GAP) / 2;
        PopupFrame.Button button = new PopupFrame.Button(
            id,
            left + (right ? half + GAP : 0),
            y,
            half,
            GuiText.tr(key),
            style);
        buttonList.add(button);
        return button;
    }

    @Override
    public final void drawScreen(int x, int y, float ticks) {
        drawDefaultBackground();
        int padding = PopupFrame.FORM_PADDING;
        PopupFrame.draw(left - padding, top - padding, WIDTH + 2 * padding, buttonsY + ROW - top + 2 * padding);
        fontRendererObj.drawSplitString(title, left, top, WIDTH, PopupFrame.THEME_LIGHTER);
        int subtitleY = top + headerHeight;
        fontRendererObj.drawString(subtitle, left, subtitleY, PopupFrame.TEXT_SECONDARY);
        drawBody(x, y);
        super.drawScreen(x, y, ticks);
        if (!subtitle.equals(destination) && x >= left && x < left + WIDTH && y >= subtitleY && y < subtitleY + 10) {
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(destination, width / 2 - 16),
                x,
                y,
                fontRendererObj);
        }
    }

    void drawBody(int mouseX, int mouseY) {}

    @Override
    public final boolean doesGuiPauseGame() {
        return false;
    }
}

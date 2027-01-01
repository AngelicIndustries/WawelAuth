package industries.angelic.wawelauth.client.gui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.auth.AccountForm;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;

@SideOnly(Side.CLIENT)
abstract class VanillaFormScreen extends GuiScreen implements AccountForm.View {

    private final StandaloneBackdrop backdrop = new StandaloneBackdrop();

    static final int GAP = PopupFrame.FORM_GAP;
    static final int ROW = PopupFrame.CONTROL_HEIGHT;
    static final int STEP = ROW + GAP;
    static final int LINE = 11;
    private static final int MAX_STATUS_ROWS = 3;

    private final String provider;
    String status = "";
    Tone tone = Tone.PROGRESS;
    int left, formWidth, bodyY;
    private int top, contentHeight, statusY, buttonsY;
    private List<String> titleLines, statusLines;
    private int titleY;
    private boolean changed;
    private Runnable underlay;

    VanillaFormScreen(String provider) {
        this.provider = provider;
    }

    final int contentWidth() {
        return available(240);
    }

    final String title(String key) {
        return GuiText.tr(key, ProviderDisplayName.displayName(provider));
    }

    final int textHeight(String text) {
        return LINE * fontRendererObj.listFormattedStringToWidth(text, contentWidth())
            .size();
    }

    final void paragraph(String text, int y, int color) {
        List<String> lines = fontRendererObj.listFormattedStringToWidth(text, formWidth);
        for (String line : lines) {
            fontRendererObj.drawString(line, left, y, color);
            y += LINE;
        }
    }

    final int available(int desired) {
        return Math.min(desired, width - 32);
    }

    final int smallHeight(String text, int innerWidth) {
        return 10 * fontRendererObj.listFormattedStringToWidth(text, (int) (available(innerWidth) / 0.8f))
            .size();
    }

    final void smallText(String text, float y) {
        List<String> lines = fontRendererObj.listFormattedStringToWidth(text, (int) (formWidth / 0.8f));
        for (String line : lines) {
            PopupFrame.text(line, left, y, 0.8f, PopupFrame.TEXT_SECONDARY);
            y += 10;
        }
    }

    private void prepare(String heading, int innerWidth) {
        buttonList.clear();
        underlay = null;
        formWidth = available(innerWidth);
        titleLines = fontRendererObj.listFormattedStringToWidth(heading, formWidth);
        statusLines = fontRendererObj.listFormattedStringToWidth(status, formWidth);
        left = (width - formWidth) / 2;
        changed = false;
    }

    /** Classic forms have a 14px title and reserve one status row so validation keeps controls in place. */
    final void form(String heading, int innerWidth, int bodyHeight, int actionRows, boolean reserveStatus) {
        prepare(heading, innerWidth);
        int header = 14 + (titleLines.size() - 1) * LINE;
        int body = bodyHeight == 0 ? 0 : GAP + bodyHeight;
        int feedback = !reserveStatus && status.isEmpty() ? GAP
            : 16 + Math.max(0, Math.min(statusLines.size(), MAX_STATUS_ROWS) - 1) * LINE;
        contentHeight = header + body + feedback + actionRows * STEP - GAP;
        top = (height - contentHeight) / 2;
        titleY = top + 3;
        bodyY = top + header + GAP;
        statusY = top + header + body + 4;
        buttonsY = top + header + body + feedback;
    }

    /** Only the confirmation owns the live buttons. Render the form beneath it with no hover target. */
    final void confirmation(String heading, int innerWidth, String detail, Runnable fields) {
        int x = left, y = top, w = formWidth, h = contentHeight;
        List<String> lines = titleLines;
        List<GuiButton> controls = new ArrayList<>(buttonList);
        form(heading, innerWidth, 8 + smallHeight(detail, innerWidth), 1, true);
        underlay = () -> {
            frame(x, y, w, h, lines, y + 3);
            fields.run();
            for (GuiButton control : controls) control.drawButton(mc, -1, -1);
            StandaloneBackdrop.dim(this);
        };
    }

    final void background() {
        if (changed) arrange();
        backdrop.draw(this);
        if (underlay != null) underlay.run();
        frame(left, top, formWidth, contentHeight, titleLines, titleY);
    }

    private void frame(int x, int y, int w, int h, List<String> lines, int headingY) {
        int pad = PopupFrame.FORM_PADDING;
        PopupFrame.draw(x - pad, y - pad, w + 2 * pad, h + 2 * pad);
        for (int i = 0; i < lines.size(); i++)
            fontRendererObj.drawString(lines.get(i), x, headingY + i * LINE, PopupFrame.THEME_LIGHTER);
    }

    abstract void arrange();

    final GuiButton button(int id, int x, int y, int size, String label) {
        return button(id, x, y, size, label, ButtonStyle.NORMAL);
    }

    final GuiButton button(int id, int x, int y, int size, String label, ButtonStyle style) {
        GuiButton button = new PopupFrame.Button(id, x, y, size, label, style);
        buttonList.add(button);
        return button;
    }

    final GuiButton action(int id, int column, int count, int row, String key, ButtonStyle style) {
        int x = (formWidth + GAP) * column / count;
        int end = (formWidth + GAP) * (column + 1) / count - GAP;
        return button(id, left + x, buttonsY + row * STEP, end - x, GuiText.tr(key), style);
    }

    @Override
    public void message(String key, Tone tone) {
        text(GuiText.tr(key), tone);
    }

    @Override
    public void text(String text, Tone tone) {
        status = text == null ? "" : text;
        this.tone = tone;
        changed = true;
    }

    @Override
    public void deviceCode(String code) {}

    int progressColor() {
        return PopupFrame.TEXT_SECONDARY;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        super.drawScreen(mouseX, mouseY, ticks);
        if (status.isEmpty()) return;
        int color = switch (tone) {
            case ERROR -> PopupFrame.DANGER;
            case SUCCESS -> 0xFF55FF55;
            case PROGRESS -> progressColor();
        };
        for (int i = 0; i < Math.min(MAX_STATUS_ROWS, statusLines.size()); i++) {
            String line = statusLines.get(i);
            if (i == MAX_STATUS_ROWS - 1 && statusLines.size() > MAX_STATUS_ROWS)
                line = GuiText.ellipsizeToPixelWidth(line + "...", formWidth);
            fontRendererObj.drawString(line, left, statusY + i * LINE, color);
        }
        if (statusLines.size() > MAX_STATUS_ROWS && mouseX >= left
            && mouseX < left + formWidth
            && mouseY >= statusY
            && mouseY < statusY + MAX_STATUS_ROWS * LINE) {
            drawHoveringText(
                fontRendererObj.listFormattedStringToWidth(status, Math.max(72, width / 2 - 24)),
                mouseX,
                mouseY,
                fontRendererObj);
        }
    }

    final StandaloneBackdrop backdrop() {
        return backdrop;
    }
}

package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.PopupFrame.CONTROL_HEIGHT;
import static industries.angelic.wawelauth.client.gui.PopupFrame.FORM_GAP;
import static industries.angelic.wawelauth.client.gui.PopupFrame.FORM_PADDING;

import java.util.List;
import java.util.function.IntConsumer;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import org.lwjgl.input.Keyboard;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.client.auth.ProviderEditor;
import industries.angelic.wawelauth.wawelclient.ProviderForms;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

/** One opening owns its displayed subject. Escape always takes the non-destructive action. */
final class StandaloneConfirmScreen extends GuiScreen {

    private final StandaloneBackdrop backdrop = new StandaloneBackdrop();

    private static final int TITLE_HEIGHT = 14;
    private static final int LINE = 12;
    private static final int HINT_COLOR = 0xFFD84444;
    private static final int FACE = 18;

    private final GuiScreen parent;
    private final String heading, body, note;

    interface Portrait {

        void draw(int x, int y);
    }

    private final Portrait portrait;
    private final String cancel, confirm, alternative;
    private final IntConsumer answer;
    private List<String> title, detail, hint;
    private int x, y, inner, panelHeight;

    StandaloneConfirmScreen(GuiScreen parent, String heading, String body, String note, Portrait portrait,
        String cancel, String confirm, String alternative, IntConsumer answer) {
        this.parent = parent;
        this.heading = heading;
        this.body = body;
        this.note = note;
        this.portrait = portrait;
        this.cancel = cancel;
        this.confirm = confirm;
        this.alternative = alternative;
        this.answer = answer;
    }

    static GuiScreen removeProvider(GuiScreen parent, String name, String heading, String body, String note) {
        WawelClient client = WawelClient.instance();
        ClientProvider provider = client == null ? null : client.resolveProviderByName(name);
        if (provider == null) return parent;
        ProviderEditor editor = new ProviderForms(
            client.getProviderRegistry(),
            () -> WawelClient.instance() == client ? client.getProviderRegistry() : null).edit(provider);
        if (!editor.editable) return parent;
        return new StandaloneConfirmScreen(
            parent,
            heading,
            body,
            note,
            null,
            "wawelauth.gui.common.cancel",
            "wawelauth.gui.common.remove",
            null,
            choice -> {
                if (choice == 1) {
                    try {
                        editor.remove();
                    } catch (RuntimeException e) {
                        WawelAuth.LOG.warn("Failed to remove local provider '{}': {}", name, e.getMessage());
                    }
                }
            });
    }

    @Override
    public void initGui() {
        boolean importing = alternative != null;
        inner = Math.min(importing ? 260 : 296, width - 2 * FORM_PADDING);
        title = fontRendererObj.listFormattedStringToWidth(heading, inner);
        int bodyWidth = inner - (portrait == null ? 0 : FACE + 4);
        detail = fontRendererObj.listFormattedStringToWidth(body, importing ? (int) (bodyWidth / 0.9f) : bodyWidth);
        hint = fontRendererObj.listFormattedStringToWidth(note, inner);
        panelHeight = 2 * FORM_PADDING + TITLE_HEIGHT * title.size() + FORM_GAP + CONTROL_HEIGHT;
        if (importing) {
            // The launcher portrait sits in a 24px row with a 4px margin above and below.
            panelHeight += 8 + importRowHeight() + 4 + LINE * hint.size();
        } else {
            panelHeight += 3 + LINE * detail.size() + FORM_GAP + 11 * hint.size();
        }
        x = (width - inner) / 2;
        y = (height - panelHeight) / 2;
        int row = y + panelHeight - FORM_PADDING - CONTROL_HEIGHT;
        if (importing) {
            int split = (inner - 110 - 2 * FORM_GAP) / 2;
            button(1, x, row, split, confirm, PopupFrame.ButtonStyle.PRIMARY);
            button(0, x + split + FORM_GAP, row, split, cancel, PopupFrame.ButtonStyle.NORMAL);
            button(2, x + inner - 110, row, 110, alternative, PopupFrame.ButtonStyle.NORMAL);
        } else {
            int split = (inner - FORM_GAP) / 2;
            button(0, x, row, split, cancel, PopupFrame.ButtonStyle.NORMAL);
            button(1, x + split + FORM_GAP, row, inner - split - FORM_GAP, confirm, PopupFrame.ButtonStyle.DANGER);
        }
    }

    private void button(int id, int left, int row, int size, String key, PopupFrame.ButtonStyle style) {
        buttonList.add(new PopupFrame.Button(id, left, row, size, GuiText.tr(key), style));
    }

    private int importRowHeight() {
        return Math.max(24, LINE * detail.size());
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        backdrop.draw(this);
        PopupFrame.draw(x - FORM_PADDING, y, inner + 2 * FORM_PADDING, panelHeight);
        int top = y + FORM_PADDING;
        lines(title, x, top + 3, TITLE_HEIGHT, 1f, PopupFrame.THEME_LIGHTER);
        top += TITLE_HEIGHT * title.size();
        if (alternative != null) {
            top += 4;
            int rowHeight = importRowHeight();
            if (portrait != null) portrait.draw(x, top + (rowHeight - FACE) / 2);
            lines(
                detail,
                x + (portrait == null ? 0 : FACE + 4),
                top + (rowHeight - detail.size() * LINE) / 2 + 1,
                LINE,
                0.9f,
                PopupFrame.TEXT_SECONDARY);
            lines(hint, x, top + rowHeight + 8, LINE, 1f, PopupFrame.TEXT_PRIMARY);
        } else {
            top += 3;
            lines(detail, x, top + 2, LINE, 1f, PopupFrame.TEXT_SECONDARY);
            lines(hint, x, top + LINE * detail.size() + FORM_GAP + 2.5f, 11, 0.85f, HINT_COLOR);
        }
        super.drawScreen(mouseX, mouseY, ticks);
    }

    private void lines(List<String> lines, int left, float top, int height, float scale, int color) {
        for (String line : lines) {
            PopupFrame.text(line, left, top, scale, color);
            top += height;
        }
    }

    private void finish(int choice) {
        answer.accept(choice);
        mc.displayGuiScreen(parent);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        finish(button.id);
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (key == Keyboard.KEY_ESCAPE) finish(0);
    }
}

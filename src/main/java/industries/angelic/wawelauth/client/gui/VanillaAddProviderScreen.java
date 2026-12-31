package industries.angelic.wawelauth.client.gui;

import java.util.List;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiButton;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.ProviderDiscovery;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.compat.ScrollAxis;

@SideOnly(Side.CLIENT)
final class VanillaAddProviderScreen extends VanillaFormScreen {

    private static final int DISCOVER = 0, CANCEL = 1, TRUST = 2;
    private static final int MAX_ROOT_ROWS = 5;
    private final Consumer<String> result;
    private final ProviderDiscovery discovery;
    private StandaloneField name, url;
    private ProviderDiscovery.Review review;
    private List<String> rootLines;
    private int rootRows;
    private List<String> fingerprintLines;
    private final ScrollAxis wheelAxis = new ScrollAxis();
    private float scrollPixels;
    private GuiButton discover, trust;

    VanillaAddProviderScreen(ProviderDiscovery.Service service, Consumer<String> result) {
        super(null);
        this.result = result;
        discovery = new ProviderDiscovery(service, task -> mc.func_152344_a(task), this, found -> {
            review = found;
            initGui();
        });
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        if (name == null) {
            name = new StandaloneField(fontRendererObj, GuiText.tr("wawelauth.gui.add_provider.hint.display_name"));
            url = new StandaloneField(fontRendererObj, GuiText.tr("wawelauth.gui.add_provider.hint.url"));
            name.setMaxStringLength(32);
            url.setMaxStringLength(256);
            name.setFocused(true);
        }
        arrange();
    }

    @Override
    void arrange() {
        if (review == null) {
            form(GuiText.tr("wawelauth.gui.add_provider.title"), 220, STEP + ROW, 1, true);
            name.place(left, bodyY, formWidth);
            url.place(left, bodyY + STEP, formWidth);
            action(CANCEL, 0, 2, 0, "gui.cancel", ButtonStyle.NORMAL);
            discover = action(DISCOVER, 1, 2, 0, "wawelauth.gui.add_provider.discover", ButtonStyle.PRIMARY);
            discover.enabled = discovery.ready();
        } else {
            String fingerprint = review.fingerprint == null ? GuiText.tr("wawelauth.gui.add_provider.no_public_key")
                : review.fingerprint;
            int innerWidth = available(260);
            fingerprintLines = fontRendererObj.listFormattedStringToWidth(fingerprint, (int) (innerWidth / 0.7f));
            rootLines = fontRendererObj.listFormattedStringToWidth(
                GuiText.tr("wawelauth.gui.common.api_root", review.root),
                (int) ((innerWidth - 4) / 0.8f));
            rootRows = Math.min(MAX_ROOT_ROWS, rootLines.size());
            int extra = (rootRows - 1) * LINE + Math.max(0, fingerprintLines.size() - 2) * 7;
            form(GuiText.tr("wawelauth.gui.add_provider.confirm_title", review.name), 260, 36 + extra, 1, false);
            scroll(0);
            action(CANCEL, 0, 2, 0, "wawelauth.gui.add_provider.reject", ButtonStyle.NORMAL);
            trust = action(TRUST, 1, 2, 0, "wawelauth.gui.add_provider.trust", ButtonStyle.PRIMARY);
            trust.enabled = tone != Tone.ERROR;
        }
    }

    @Override
    public void updateScreen() {
        if (review == null) {
            name.updateCursorCounter();
            url.updateCursorCounter();
            discover.enabled = discovery.ready();
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        background();
        if (review == null) {
            name.draw(mouseX, mouseY);
            url.draw(mouseX, mouseY);
        } else {
            int y = bodyY - 4;
            int area = rootRows * LINE;
            scrollPixels = wheelAxis.position(scrollPixels, maxScroll());
            int offset = Math.round(scrollPixels);
            PopupFrame.beginScissor(mc, left, y, formWidth, area);
            try {
                for (int i = offset / LINE; i < rootLines.size() && i * LINE < offset + area; i++) {
                    PopupFrame
                        .text(rootLines.get(i), left, y + 1.5f + LINE * i - offset, 0.8f, PopupFrame.TEXT_SECONDARY);
                }
            } finally {
                PopupFrame.endScissor();
            }
            if (maxScroll() > 0) {
                int x = left + formWidth - 3;
                int size = Math.max(4, area * rootRows / rootLines.size());
                int bar = y + (area - size) * offset / maxScroll();
                drawRect(x, y, x + 3, y + area, PopupFrame.BUTTON_IDLE);
                drawRect(x, bar, x + 3, bar + size, PopupFrame.accent());
            }
            int label = y + area + 4;
            fontRendererObj
                .drawString(GuiText.tr("wawelauth.gui.common.fingerprint"), left, label, PopupFrame.TEXT_SECONDARY);
            for (int i = 0; i < fingerprintLines.size(); i++) {
                PopupFrame
                    .text(fingerprintLines.get(i), left, label + 12.5f + 6.3f * i, 0.7f, PopupFrame.THEME_LIGHTER);
            }
        }
        super.drawScreen(mouseX, mouseY, ticks);
    }

    private int maxScroll() {
        return (rootLines.size() - rootRows) * LINE;
    }

    private void scroll(int amount) {
        wheelAxis.stop();
        scrollPixels = Math.max(0, Math.min(maxScroll(), scrollPixels + amount * LINE));
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int rows = -Integer.signum(Mouse.getEventDWheel());
        if (review != null && rows != 0 && !wheelAxis.wheel(scrollPixels, rows * LINE, maxScroll())) {
            scroll(rows);
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (discovery.ready()) {
            name.mouseClicked(x, y, button);
            url.mouseClicked(x, y, button);
        }
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) result.accept(null);
        else if (review != null) {
            if (key == Keyboard.KEY_DOWN) scroll(1);
            if (key == Keyboard.KEY_UP) scroll(-1);
        } else if (discovery.ready()) {
            switch (key) {
                case Keyboard.KEY_TAB -> {
                    url.setFocused(name.isFocused());
                    name.setFocused(!url.isFocused());
                }
                case Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER -> discovery.submit(name.getText(), url.getText());
                default -> {
                    if (name.isFocused()) name.textboxKeyTyped(character, key);
                    else url.textboxKeyTyped(character, key);
                }
            }
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (!button.enabled) return;
        switch (button.id) {
            case DISCOVER -> discovery.submit(name.getText(), url.getText());
            case CANCEL -> result.accept(null);
            case TRUST -> {
                trust.enabled = false;
                try {
                    review.trust();
                } catch (RuntimeException error) {
                    text(error.getMessage(), Tone.ERROR);
                    return;
                }
                result.accept(review.name);
            }
        }
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        discovery.close();
        if (review != null) review.reject();
    }
}

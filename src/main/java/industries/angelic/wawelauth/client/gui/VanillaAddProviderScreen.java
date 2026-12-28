package industries.angelic.wawelauth.client.gui;

import java.util.List;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.ProviderDiscovery;

@SideOnly(Side.CLIENT)
final class VanillaAddProviderScreen extends VanillaFormScreen {

    private static final int DISCOVER = 0, CANCEL = 1, TRUST = 2;
    private static final int ROOT_ROWS = 5;
    private final Consumer<String> result;
    private final ProviderDiscovery discovery;
    private GuiTextField name, url;
    private ProviderDiscovery.Review review;
    private List<String> rootLines;
    private int firstLine;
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
            name = new GuiTextField(fontRendererObj, 0, 0, 0, 20);
            url = new GuiTextField(fontRendererObj, 0, 0, 0, 20);
            name.setMaxStringLength(32);
            url.setMaxStringLength(256);
            name.setFocused(true);
        }
        layout(review == null ? 170 : 204);
        int half = (formWidth - 4) / 2;
        if (review == null) {
            position(name, top + 41, formWidth);
            position(url, top + 85, formWidth);
            discover = button(DISCOVER, left, top + 150, half, GuiText.tr("wawelauth.gui.add_provider.discover"));
            discover.enabled = discovery.ready();
            button(CANCEL, left + formWidth - half, top + 150, half, GuiText.tr("gui.cancel"));
        } else {
            rootLines = fontRendererObj.listFormattedStringToWidth(review.root, formWidth - 8);
            scroll(0);
            button(CANCEL, left, top + 184, half, GuiText.tr("wawelauth.gui.add_provider.reject"));
            trust = button(
                TRUST,
                left + formWidth - half,
                top + 184,
                half,
                GuiText.tr("wawelauth.gui.add_provider.trust"));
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
        if (review == null) {
            heading("wawelauth.gui.add_provider.title");
            drawString(
                fontRendererObj,
                GuiText.tr("wawelauth.gui.add_provider.hint.display_name"),
                left,
                top + 28,
                0xAAAAAA);
            name.drawTextBox();
            drawString(
                fontRendererObj,
                GuiText.ellipsizeToPixelWidth(GuiText.tr("wawelauth.gui.add_provider.hint.url"), formWidth),
                left,
                top + 72,
                0xAAAAAA);
            url.drawTextBox();
        } else {
            confirmationHeading("wawelauth.gui.add_provider.confirm_title", review.name);
            drawString(fontRendererObj, GuiText.tr("wawelauth.gui.common.api_root_label"), left, top + 23, 0xAAAAAA);
            for (int i = 0; i < ROOT_ROWS && firstLine + i < rootLines.size(); i++) {
                drawString(fontRendererObj, rootLines.get(firstLine + i), left, top + 37 + 10 * i, 0xFFFFFF);
            }
            if (rootLines.size() > ROOT_ROWS) {
                int x = left + formWidth - 3;
                int y = top + 37;
                int size = Math.max(4, 50 * ROOT_ROWS / rootLines.size());
                int bar = y + (50 - size) * firstLine / (rootLines.size() - ROOT_ROWS);
                drawRect(x, y, x + 3, y + 50, 0xFF333333);
                drawRect(x, bar, x + 3, bar + size, 0xFFBBBBBB);
            }
            drawString(fontRendererObj, GuiText.tr("wawelauth.gui.common.fingerprint"), left, top + 96, 0xAAAAAA);
            String fingerprint = review.fingerprint == null ? GuiText.tr("wawelauth.gui.add_provider.no_public_key")
                : review.fingerprint;
            fontRendererObj.drawSplitString(fingerprint, left, top + 110, formWidth, 0x80E8D8);
        }
        super.drawScreen(mouseX, mouseY, ticks);
        drawStatus(review == null ? 114 : 156, review == null ? 3 : 2, false, mouseX, mouseY);
    }

    private void scroll(int amount) {
        firstLine = Math.max(0, Math.min(rootLines.size() - ROOT_ROWS, firstLine + amount));
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        if (review != null) scroll(-Integer.signum(Mouse.getEventDWheel()));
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

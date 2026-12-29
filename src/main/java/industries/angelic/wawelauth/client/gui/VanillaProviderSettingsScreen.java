package industries.angelic.wawelauth.client.gui;

import java.util.function.BiConsumer;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.ProviderEditor;

@SideOnly(Side.CLIENT)
final class VanillaProviderSettingsScreen extends VanillaFormScreen {

    private static final int APPLY = 0, DONE = 1, RESET = 2, DELETE = 3, PROXY = 4, CONFIRM = 5, CANCEL = 6;
    private final ProviderEditor editor;
    private final BiConsumer<String, Boolean> result;
    private GuiTextField name;
    private GuiButton apply, reset, delete, proxy, done;
    private boolean confirming;

    VanillaProviderSettingsScreen(ProviderEditor editor, BiConsumer<String, Boolean> result) {
        super(editor.name());
        this.editor = editor;
        this.result = result;
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        layout(confirming || !editor.editable ? 122 : 194);
        int half = (formWidth - 4) / 2;
        int right = left + formWidth - half;
        if (confirming) {
            button(CANCEL, left, top + 102, half, GuiText.tr("gui.cancel"));
            button(CONFIRM, right, top + 102, half, GuiText.tr("wawelauth.gui.common.delete"));
            return;
        }
        if (editor.editable) {
            if (name == null) {
                name = new GuiTextField(fontRendererObj, 0, 0, 0, 20);
                name.setMaxStringLength(32);
                name.setText(editor.name());
                name.setFocused(true);
            }
            position(name, top + 40, formWidth);
            apply = button(APPLY, left, top + 101, half, GuiText.tr("wawelauth.gui.account_manager.apply"));
            reset = button(RESET, right, top + 101, half, GuiText.tr("wawelauth.gui.common.reset"));
            String remove = GuiText.tr("wawelauth.gui.account_manager.delete_provider");
            if (fontRendererObj.getStringWidth(remove) > half - 8) remove = GuiText.tr("wawelauth.gui.common.delete");
            delete = button(DELETE, left, top + 126, half, remove);
        }
        proxy = button(
            PROXY,
            editor.editable ? right : left,
            top + (editor.editable ? 126 : 77),
            editor.editable ? half : formWidth,
            GuiText.tr("wawelauth.gui.account_manager.proxy_settings"));
        done = button(DONE, left, top + (editor.editable ? 174 : 102), formWidth, GuiText.tr("gui.done"));
        updateButtons();
    }

    private void updateButtons() {
        if (!editor.editable || confirming) return;
        boolean dirty = editor.dirty(name.getText());
        apply.enabled = reset.enabled = dirty;
        delete.enabled = proxy.enabled = done.enabled = !dirty;
    }

    @Override
    public void updateScreen() {
        if (name != null) name.updateCursorCounter();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        if (confirming) {
            confirmationHeading("wawelauth.gui.account_manager.delete_provider_title", editor.name());
            fontRendererObj.drawSplitString(
                GuiText.tr("wawelauth.gui.account_manager.delete_provider_warning"),
                left,
                top + 30,
                formWidth,
                0xFF5555);
        } else {
            heading("wawelauth.gui.account_manager.provider_settings");
            if (editor.editable) {
                drawString(
                    fontRendererObj,
                    GuiText.tr("wawelauth.gui.account_manager.provider_name"),
                    left,
                    top + 27,
                    0xAAAAAA);
                name.drawTextBox();
            } else {
                drawCenteredString(
                    fontRendererObj,
                    GuiText.ellipsizeToPixelWidth(ProviderDisplayName.displayName(editor.name()), formWidth),
                    width / 2,
                    top + 20,
                    0xFFFFFF);
                fontRendererObj.drawSplitString(
                    GuiText.tr("wawelauth.gui.account_manager.provider_managed_locked"),
                    left,
                    top + 40,
                    formWidth,
                    0xAAAAAA);
            }
        }
        updateButtons();
        super.drawScreen(mouseX, mouseY, ticks);
        if (editor.editable) drawStatus(69, 2, false, mouseX, mouseY);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (name != null && !confirming) name.mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            if (confirming) confirmation(false);
            else result.accept(editor.name(), false);
        } else if (!confirming && editor.editable) {
            if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
                if (editor.dirty(name.getText())) apply();
            } else name.textboxKeyTyped(character, key);
            updateButtons();
        }
    }

    private void confirmation(boolean open) {
        status = "";
        confirming = open;
        initGui();
    }

    private void apply() {
        try {
            String error = editor.apply(name.getText());
            if (error != null) message(error, Tone.ERROR);
            else reset();
        } catch (RuntimeException error) {
            text(error.getMessage(), Tone.ERROR);
        }
    }

    private void reset() {
        name.setText(editor.name());
        name.setFocused(true);
        status = "";
        updateButtons();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (!button.enabled) return;
        switch (button.id) {
            case DONE, PROXY -> result.accept(editor.name(), button.id == PROXY);
            case APPLY -> apply();
            case RESET -> reset();
            case DELETE -> confirmation(true);
            case CANCEL -> confirmation(false);
            case CONFIRM -> {
                try {
                    editor.remove();
                } catch (RuntimeException error) {
                    text(error.getMessage(), Tone.ERROR);
                    return;
                }
                result.accept(null, false);
            }
        }
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }
}

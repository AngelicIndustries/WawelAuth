package industries.angelic.wawelauth.client.gui;

import java.util.function.BiConsumer;

import net.minecraft.client.gui.GuiButton;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.ProviderEditor;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;

@SideOnly(Side.CLIENT)
final class VanillaProviderSettingsScreen extends VanillaFormScreen {

    private static final int APPLY = 0, DONE = 1, RESET = 2, DELETE = 3, PROXY = 4, CONFIRM = 5, CANCEL = 6;
    private final ProviderEditor editor;
    private final BiConsumer<String, Boolean> result;
    private StandaloneField name;
    private String detail, providerLabel;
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
        if (editor.editable && name == null) {
            name = new StandaloneField(fontRendererObj, GuiText.tr("wawelauth.gui.account_manager.provider_name"));
            name.setMaxStringLength(32);
            name.setText(editor.name());
            name.setFocused(true);
        }
        arrange();
    }

    @Override
    void arrange() {
        String heading = GuiText.tr("wawelauth.gui.account_manager.provider_settings");
        providerLabel = editor.editable ? GuiText.tr("wawelauth.gui.account_manager.provider_name")
            : GuiText.tr("wawelauth.gui.account_manager.provider_line", ProviderDisplayName.displayName(editor.name()));
        if (editor.editable) {
            detail = null;
            form(heading, 264, 10 + ROW, 2, true);
            name.place(left, bodyY + 10, formWidth);
            delete = action(DELETE, 1, 2, 0, "wawelauth.gui.account_manager.delete_provider", ButtonStyle.DANGER);
            proxy = action(PROXY, 0, 2, 0, "wawelauth.gui.account_manager.proxy_settings", ButtonStyle.NORMAL);
            apply = action(APPLY, 0, 3, 1, "wawelauth.gui.account_manager.apply", ButtonStyle.PRIMARY);
            reset = action(RESET, 1, 3, 1, "wawelauth.gui.common.reset", ButtonStyle.NORMAL);
            done = action(DONE, 2, 3, 1, "gui.done", ButtonStyle.PRIMARY);
        } else {
            detail = GuiText.tr("wawelauth.gui.account_manager.provider_builtin_config_note");
            form(heading, 264, 11 + smallHeight(detail, 264), 1, false);
            proxy = action(PROXY, 0, 2, 0, "wawelauth.gui.account_manager.proxy_settings", ButtonStyle.NORMAL);
            done = action(DONE, 1, 2, 0, "gui.done", ButtonStyle.PRIMARY);
        }
        updateButtons();
        if (confirming) {
            detail = GuiText.tr("wawelauth.gui.account_manager.delete_provider_warning");
            int x = left, y = bodyY - 1;
            confirmation(
                GuiText.tr("wawelauth.gui.account_manager.delete_provider_title", editor.name()),
                240,
                detail,
                () -> {
                    fontRendererObj.drawString(providerLabel, x, y, PopupFrame.TEXT_SECONDARY);
                    name.draw(-1, -1);
                });
            action(CANCEL, 0, 2, 0, "gui.cancel", ButtonStyle.NORMAL);
            action(CONFIRM, 1, 2, 0, "wawelauth.gui.common.delete", ButtonStyle.DANGER);
        }
    }

    private void updateButtons() {
        if (!editor.editable) return;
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
        background();
        if (confirming) smallText(detail, bodyY + 1.5f);
        else {
            fontRendererObj.drawString(
                GuiText.ellipsizeToPixelWidth(providerLabel, formWidth),
                left,
                bodyY - 1,
                PopupFrame.TEXT_SECONDARY);
            if (editor.editable) name.draw(mouseX, mouseY);
            else smallText(detail, bodyY + 12.5f);
        }
        updateButtons();
        super.drawScreen(mouseX, mouseY, ticks);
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
        text("", Tone.PROGRESS);
        arrange();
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

package industries.angelic.wawelauth.client.gui;

import java.util.List;

import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;

import industries.angelic.wawelauth.client.ClipboardHelper;
import industries.angelic.wawelauth.client.gui.FormPopup.Field;
import industries.angelic.wawelauth.client.gui.FormPopup.Kind;

/** LWJGL 2 keyboard events and native text selection for shared forms. */
abstract class LegacyFormScreen extends LegacyPopupScreen implements FormPopup.Host {

    private static final ResourceLocation CLIPBOARD = new ResourceLocation(
        "wawelauth",
        "textures/gui/clipboard-note.png");
    private FormPopup form;

    protected abstract FormPopup form();

    @Override
    protected final PopupView createView() {
        return form = form();
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        boolean first = form == null;
        super.initGui();
        if (first && form instanceof LoginPopup login) login.opened();
    }

    private static final class Editor extends Field {

        final StandaloneField box;

        Editor(StandaloneField box) {
            this.box = box;
        }

        @Override
        public String value() {
            return box instanceof VanillaSecretField secret ? secret.value() : box.getText();
        }

        @Override
        public void set(String value) {
            box.setText(value);
        }

        @Override
        public void mask() {
            if (box instanceof VanillaSecretField secret) secret.reveal(false);
        }

        @Override
        public boolean focused() {
            return box.isFocused();
        }
    }

    @Override
    public Field editor(String key, int limit, Kind kind) {
        String hint = GuiText.tr(key);
        StandaloneField field;
        if (kind == Kind.TEXT) field = new StandaloneField(fontRendererObj, hint);
        else {
            VanillaSecretField secret = new VanillaSecretField(fontRendererObj, hint);
            secret.showControl(kind == Kind.PASSWORD);
            field = secret;
        }
        field.setMaxStringLength(limit);
        return new Editor(field);
    }

    private static StandaloneField box(Field field) {
        return ((Editor) field).box;
    }

    @Override
    protected void bindFields() {
        Field selected = form.takeFocus();
        for (Field field : form.fields) {
            box(field).place(field.x, field.y, field.width);
            box(field).setFocused(field == selected);
        }
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        for (Field field : form.fields) box(field).updateCursorCounter();
    }

    @Override
    protected void drawFields(int x, int y) {
        if (form.confirming()) x = y = -1;
        for (Field field : form.fields) box(field).draw(x, y);
        form.drawConfirmation(this);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (form.editing()) for (Field field : form.fields) box(field).mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) form.close();
        else if (key == Keyboard.KEY_UP && form.scroll(-1) || key == Keyboard.KEY_DOWN && form.scroll(1)) return;
        else if (form.editing()) {
            if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
                if (!Keyboard.isRepeatEvent()) form.submit();
            } else if (key == Keyboard.KEY_TAB) {
                form.tab(isShiftKeyDown());
                bindFields();
            } else for (Field field : form.fields) {
                if (!field.focused()) continue;
                if (box(field) instanceof VanillaSecretField && (character == 3 || character == 24)) return;
                if (box(field).textboxKeyTyped(character, key)) form.edited();
                return;
            }
        }
    }

    @Override
    public String fit(String text, int width) {
        return GuiText.ellipsizeToPixelWidth(text, width);
    }

    @Override
    public List<String> wrap(String text, int width) {
        return fontRendererObj.listFormattedStringToWidth(text, width);
    }

    @Override
    public void scaled(String text, int x, float y, float scale, int color) {
        PopupFrame.text(text, x, y, scale, color);
    }

    @Override
    public void pasteIcon(int x, int y, boolean hover) {
        PopupFrame.texture(CLIPBOARD, x, y, 12, 12, hover ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_BUTTON_IDLE);
    }

    @Override
    public String clipboard() {
        return ClipboardHelper.readFromClipboard();
    }

    @Override
    public boolean copy(String text) {
        return ClipboardHelper.tryCopyToClipboard(text);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        form.dispose();
    }
}

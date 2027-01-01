package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import java.util.List;

import industries.angelic.wawelauth.client.gui.FormPopup;
import industries.angelic.wawelauth.client.gui.FormPopup.Field;
import industries.angelic.wawelauth.client.gui.FormPopup.Kind;
import industries.angelic.wawelauth.client.gui.PopupView;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

/** Binds the shared form to Minecraft's native selection, text input and narration. */
abstract class FormScreen extends SharedPopupScreen implements FormPopup.Host {
    private static final ResourceLocation CLIPBOARD = ResourceLocation.fromNamespaceAndPath("wawelauth", "textures/gui/clipboard-note.png");
    private FormPopup form;
    private EditBox refocus;

    FormScreen(String title) { super(Component.literal(title)); }

    protected abstract FormPopup form();

    @Override protected final PopupView createView() { return form = form(); }

    private final class Editor extends Field {
        final EditBox box;
        final boolean eye;

        Editor(String key, int limit, Kind kind) {
            eye = kind == Kind.PASSWORD;
            box = kind == Kind.TEXT ? new EditBox(font, 0, 0, 220, 12, Component.translatable(key))
                : new SecretBox(font, 0, 0, 220, key);
            box.setBordered(false);
            box.setMaxLength(limit);
            box.setTextColor(TEXT_PRIMARY);
        }

        @Override public String value() { return box.getValue(); }
        @Override public void set(String value) { box.setValue(value); }
        @Override public void mask() { if (box instanceof SecretBox secret) secret.mask(); }
        @Override public boolean focused() { return box.isFocused(); }

        void attach() {
            box.setPosition(x + 4, y + 5);
            box.setWidth(width - 8 - (eye ? CONTROL_HEIGHT : 0));
            box.setEditable(form.editing());
            box.active = form.editing();
            addWidget(box);
        }
    }

    @Override public Field editor(String key, int limit, Kind kind) { return new Editor(key, limit, kind); }

    @Override protected void bindFields() {
        Field selected = form.takeFocus();
        for (var field : form.fields) ((Editor)field).attach();
        for (var field : form.fields) {
            Editor editor = (Editor)field;
            if (editor.eye) addRenderableWidget(((SecretBox)editor.box).eye(field.x + field.width - CONTROL_HEIGHT,
                field.y, this::focusEditor)).active = form.editing();
        }
        refocus = selected == null ? null : ((Editor)selected).box;
        setFocused(refocus);
    }

    private void focusEditor(EditBox editor) {
        setFocused(editor);
        refocus = editor;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        refocus = null;
        boolean handled = super.mouseClicked(x, y, button);
        // Native buttons claim focus after their action, even if it rebuilt the form (e.g. Paste).
        if (refocus != null) setFocused(refocus);
        else if (getFocused() != null && !children().contains(getFocused())) setFocused(null);
        return handled;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (getFocused() instanceof EditBox && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            form.submit();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void tick() {
        super.tick();
        for (var field : form.fields) ((Editor)field).box.tick();
    }

    @Override protected void drawFields(int mouseX, int mouseY, float partial) {
        for (var field : form.fields) {
            int x = field.x, y = field.y, right = x + field.width, bottom = y + CONTROL_HEIGHT;
            boolean hover = mouseX >= x && mouseX < right && mouseY >= y && mouseY < bottom;
            graphics.fill(x, y, right, bottom, hover ? FIELD_HOVER : FIELD);
            graphics.fill(x, bottom - 1, right, bottom, accent());
            EditBox box = ((Editor)field).box;
            if (box.getValue().isEmpty()) {
                // A native empty EditBox blinks an underscore over the beginning of the hint.
                if (box.isFocused()) graphics.fill(x + 3, y + 4, x + 4, y + 14, TEXT_PRIMARY);
                text(box.getMessage().getString(), x + 4, y + 5, box.getWidth(), TEXT_SECONDARY, false);
            } else box.render(graphics, mouseX, mouseY, partial);
        }
    }

    @Override public List<String> wrap(String text, int width) {
        return font.getSplitter().splitLines(text, width, Style.EMPTY).stream().map(FormattedText::getString).toList();
    }

    @Override public void small(String text, int x, float y) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(.8f, .8f, 1);
        graphics.drawString(font, text, 0, 0, TEXT_SECONDARY, false);
        graphics.pose().popPose();
    }

    @Override public void pasteIcon(int x, int y, boolean hover) {
        float tint = hover ? 1 : .88f;
        graphics.setColor(tint, tint, tint, 1);
        graphics.blit(CLIPBOARD, x, y, 0, 0, 12, 12, 12, 12);
        graphics.setColor(1, 1, 1, 1);
    }

    @Override public String clipboard() { return minecraft.keyboardHandler.getClipboard(); }
    @Override public void copy(String text) { minecraft.keyboardHandler.setClipboard(text); }
    @Override public void removed() { form.dispose(); }
}

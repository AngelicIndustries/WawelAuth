package industries.angelic.wawelauth.mc1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;

import net.minecraft.client.Minecraft;
import industries.angelic.wawelauth.client.gui.FormPopup;
import industries.angelic.wawelauth.client.gui.FormPopup.Field;
import industries.angelic.wawelauth.client.gui.FormPopup.Kind;
import industries.angelic.wawelauth.client.gui.PopupView;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

/** Binds the shared form to Minecraft's native selection, text input and narration. */
abstract class FormScreen extends SharedPopupScreen implements FormPopup.Host {
    private static final ResourceLocation CLIPBOARD = new ResourceLocation("wawelauth", "textures/gui/clipboard-note.png");
    private FormPopup form;
    private EditBox refocus;

    FormScreen(String title) { super(Component.literal(title)); }

    protected abstract FormPopup form();

    @Override protected final PopupView createView() { return form = form(); }

    private final class Editor extends Field {
        final EditBox box;
        final Button eye;

        Editor(String key, int limit, Kind kind) {
            box = kind == Kind.TEXT ? new EditBox(font, 0, 0, 220, 12, Component.translatable(key))
                : new SecretBox(font, 0, 0, 220, key);
            eye = kind == Kind.PASSWORD ? ((SecretBox)box).eye(0, 0, FormScreen.this::focusEditor) : null;
            box.setBordered(false);
            box.setMaxLength(limit);
            box.setTextColor(TEXT_PRIMARY);
            box.setResponder(ignored -> {
                if (form != null && form.editing()) form.edited();
            });
        }

        @Override public String value() { return box.getValue(); }
        @Override public void set(String value) { box.setValue(value); }
        @Override public void mask() { if (box instanceof SecretBox secret) secret.mask(); }
        @Override public boolean focused() { return box.isFocused(); }

        boolean contains(double mx, double my) {
            return mx >= x && mx < x + width && my >= y && my < y + CONTROL_HEIGHT;
        }

        void attach() {
            box.setPosition(x + 4, y + 5);
            box.setWidth(width - 8 - (eye != null ? CONTROL_HEIGHT : 0));
            box.setEditable(form.editing());
            box.active = form.editing();
            if (!form.confirming()) addWidget(box);
            if (eye != null) {
                eye.setPosition(x + width - CONTROL_HEIGHT, y);
                eye.active = form.editing();
            }
        }
    }

    @Override public Field editor(String key, int limit, Kind kind) { return new Editor(key, limit, kind); }

    @Override protected void bindFields() {
        Field selected = form.takeFocus();
        for (var field : form.fields) ((Editor)field).attach();
        for (var field : form.fields) {
            Editor editor = (Editor)field;
            if (editor.eye != null && !form.confirming()) addWidget(editor.eye);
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
        // The painted padding belongs to the editor. Let Minecraft handle focus and dragging.
        if (button == 0 && form.editing() && !form.confirming()) {
            for (var field : form.fields) {
                Editor editor = (Editor)field;
                if (!editor.contains(x, y)) continue;
                if (editor.eye != null && x >= editor.eye.getX()) break;
                EditBox box = editor.box;
                x = Math.max(box.getX(), Math.min(x, box.getX() + box.getWidth() - 1));
                y = Math.max(box.getY(), Math.min(y, box.getY() + box.getHeight() - 1));
                break;
            }
        }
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
        if (key == GLFW.GLFW_KEY_TAB && getFocused() instanceof EditBox && form.editing() && form.cycleEditors()) {
            form.tab(hasShiftDown());
            setFocused(((Editor)form.takeFocus()).box);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void tick() {
        super.tick();
        for (var field : form.fields) ((Editor)field).box.tick();
    }

    @Override protected void drawFields(int mouseX, int mouseY, float partial) {
        if (form.confirming()) mouseX = mouseY = -1;
        for (var field : form.fields) {
            int x = field.x, y = field.y, right = x + field.width, bottom = y + CONTROL_HEIGHT;
            Editor editor = (Editor)field;
            graphics.fill(x, y, right, bottom, editor.contains(mouseX, mouseY) ? FIELD_HOVER : FIELD);
            graphics.fill(x, bottom - 1, right, bottom, accent());
            if (editor.eye != null) editor.eye.render(graphics, mouseX, mouseY, partial);
            EditBox box = editor.box;
            if (box.getValue().isEmpty()) {
                // A native empty EditBox blinks an underscore over the beginning of the hint.
                if (box.isFocused()) graphics.fill(x + 3, y + 4, x + 4, y + 14, TEXT_PRIMARY);
                text(box.getMessage().getString(), x + 4, y + 5, box.getWidth(), TEXT_SECONDARY, false);
            } else box.render(graphics, mouseX, mouseY, partial);
        }
    }

    @Override protected void drawControls(GuiGraphics g, int x, int y, float partial) {
        if (!form.confirming()) {
            super.drawControls(g, x, y, partial);
            return;
        }
        // Native editor glyphs and shadows sit above a flat fill at the same depth.
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, 50);
            form.drawConfirmation(this);
            super.drawControls(g, x, y, partial);
        } finally {
            g.pose().popPose();
        }
    }

    @Override public void pasteIcon(int x, int y, boolean hover) {
        float tint = hover ? 1 : .88f;
        graphics.setColor(tint, tint, tint, 1);
        graphics.blit(CLIPBOARD, x, y, 0, 0, 12, 12, 12, 12);
        graphics.setColor(1, 1, 1, 1);
    }

    @Override public String clipboard() { return minecraft.keyboardHandler.getClipboard(); }
    @Override public boolean copy(String text) {
        minecraft.keyboardHandler.setClipboard(text);
        return text.equals(minecraft.keyboardHandler.getClipboard());
    }
    @Override public void removed() {
        form.dispose();
        super.removed();
    }
}

package industries.angelic.wawelauth.forge1201.client;

import industries.angelic.wawelauth.client.gui.PickerPopup;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

/** The platform supplies skin handles, input and the native narration focus. */
abstract class AccountPickerScreen extends SharedPopupScreen implements PickerPopup.Surface {
    private static final ResourceLocation EDIT = ManagerScreen.icon("textures/unauthed.png");
    private final AccountTextures textures = new AccountTextures();
    protected final Screen parent;
    private PickerPopup popup;

    AccountPickerScreen(Screen parent, Component title) {
        super(title);
        this.parent = parent;
    }

    @Override protected abstract PickerPopup createView();

    @Override protected void init() {
        // Re-read the saved rows after returning from the manager or another dialog.
        popup = createView();
        bindView(popup);
    }

    protected void manage(AccountPicker.Row row) {
        minecraft.setScreen(new ManagerScreen(this, row.provider, row.id));
    }

    protected void back() { minecraft.setScreen(parent); }

    @Override public void removed() {
        textures.close();
        super.removed();
    }

    @Override public void render(GuiGraphics g, int x, int y, float partialTick) {
        popup.pointer(x, y);
        super.render(g, x, y, partialTick);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        var input = switch (key) {
            case GLFW.GLFW_KEY_TAB -> PickerPopup.Key.TAB;
            case GLFW.GLFW_KEY_UP -> PickerPopup.Key.UP;
            case GLFW.GLFW_KEY_DOWN -> PickerPopup.Key.DOWN;
            case GLFW.GLFW_KEY_PAGE_UP -> PickerPopup.Key.PAGE_UP;
            case GLFW.GLFW_KEY_PAGE_DOWN -> PickerPopup.Key.PAGE_DOWN;
            case GLFW.GLFW_KEY_HOME -> PickerPopup.Key.HOME;
            case GLFW.GLFW_KEY_END -> PickerPopup.Key.END;
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> PickerPopup.Key.ENTER;
            default -> null;
        };
        if (input == null) return super.keyPressed(key, scan, modifiers);
        popup.key(input, hasShiftDown());
        if (minecraft.screen == this) {
            int index = popup.controls.indexOf(popup.focus());
            setFocused(index < 0 ? null : children().get(index));
        }
        return true;
    }

    @Override public void face(AccountPicker.Row row, int x, int y, boolean active) {
        var look = textures.look(row);
        if (look == null) return;
        if (!active) graphics.setColor(.6f, .6f, .6f, 1);
        PlayerFaceRenderer.draw(graphics, look.skin, x, y, 8);
        if (!active) graphics.setColor(1, 1, 1, 1);
    }

    @Override public void editIcon(int x, int y, int color) {
        float tint = (color & 255) / 255f;
        graphics.setColor(tint, tint, tint, 1);
        graphics.blit(EDIT, x, y, 0, 0, 16, 16, 16, 16);
        graphics.setColor(1, 1, 1, 1);
    }

    @Override public void clip(int x, int y, int w, int h) {
        graphics.enableScissor(x, y, x + w, y + h);
    }

    @Override public void unclip() { graphics.disableScissor(); }

    @Override public int textWidth(String text) { return font.width(text); }
}

package industries.angelic.wawelauth.client.gui;

import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;

abstract class LegacyPreviewScreen extends LegacyPopupScreen implements PreviewPopup.Surface {

    final StandaloneManagerPreview playerPreview = new StandaloneManagerPreview();

    LegacyPreviewScreen(StandaloneBackdrop backdrop) {
        super(backdrop);
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) super.keyTyped(c, key);
    }

    @Override
    public PreviewBackMode mode() {
        return playerPreview.mode();
    }

    @Override
    public void cycle() {
        playerPreview.cycle();
    }

    @Override
    public void small(String value, int x, int y, int w, int color) {
        PopupFrame.text(GuiText.ellipsizeToPixelWidth(value, (int) (w / .8f)), x, y, .8f, color);
    }

    @Override
    public void icon(String path, int x, int y, int w, int h, int tint) {
        PopupFrame.texture(new ResourceLocation("wawelauth", path), x, y, w, h, tint);
    }
}

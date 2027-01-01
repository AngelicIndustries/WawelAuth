package industries.angelic.wawelauth.forge1201.client;

import com.mojang.blaze3d.systems.RenderSystem;
import industries.angelic.wawelauth.client.gui.PreviewBackMode;
import industries.angelic.wawelauth.client.gui.PreviewPopup;

abstract class PreviewScreen extends SharedPopupScreen implements PreviewPopup.Surface {
    final ManagerPreview preview = new ManagerPreview();

    PreviewScreen(String title) { super(title); }

    @Override public PreviewBackMode mode() { return preview.mode; }
    @Override public void cycle() { preview.cycle(); }

    @Override public void small(String text, int x, int y, int w, int color) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(.8f, .8f, 1);
        graphics.drawString(font, fit(text, (int) (w / .8f)), 0, 0, color, false);
        graphics.pose().popPose();
    }

    @Override public void icon(String path, int x, int y, int w, int h, int tint) {
        RenderSystem.setShaderColor((tint >> 16 & 255) / 255f, (tint >> 8 & 255) / 255f, (tint & 255) / 255f, 1);
        try {
            graphics.blit(ManagerScreen.icon(path), x, y, 0, 0, w, h, w, h);
        } finally {
            RenderSystem.setShaderColor(1, 1, 1, 1);
        }
    }
}

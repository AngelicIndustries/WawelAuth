package industries.angelic.wawelauth.forge1201.client;

import industries.angelic.wawelauth.client.gui.PreviewBackMode;
import industries.angelic.wawelauth.client.gui.PreviewPopup;

abstract class PreviewScreen extends SharedPopupScreen implements PreviewPopup.Surface {
    private final GuiIcons icons = new GuiIcons();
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
        icons.draw(graphics, path, x, y, w, h, tint);
    }
}

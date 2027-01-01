package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

/** Drawing capabilities shared by the creator and the upload preview. */
public abstract class PreviewPopup extends PopupView {

    public interface Surface extends Canvas {

        void small(String value, int x, int y, int width, int color);

        void icon(String path, int x, int y, int width, int height, int tint);

        void player(int x, int y, int width, int height, int mouseX, int mouseY);

        PreviewBackMode mode();

        void cycle();
    }

    protected final Surface surface;
    private Control previewMode;
    private String hint;

    protected PreviewPopup(String titleKey, Surface surface) {
        super(titleKey);
        this.surface = surface;
    }

    protected final void modeButton(int x, int y, boolean enabled) {
        previewMode = new Control(
            x,
            y,
            22,
            22,
            tr(
                surface.mode()
                    .translationKey()),
            enabled ? Style.NORMAL : Style.DISABLED,
            () -> {
                surface.cycle();
                refresh();
            }) {

            @Override
            public void draw(Canvas c, boolean hover) {
                c.fill(x, y, x + width, y + height, hover ? BUTTON_HOVER : BUTTON_IDLE);
                surface.icon(
                    surface.mode()
                        .icon(),
                    x + 2,
                    y + 2,
                    18,
                    18,
                    hover ? TEXT_PRIMARY : TEXT_BUTTON_IDLE);
            }
        };
        add(previewMode);
    }

    protected final void preview(int x, int y, int w, int h) {
        surface.fill(x, y, x + w, y + h, 0x50000000);
        surface.player(x, y, w, h, mouseX, mouseY);
    }

    @Override
    public final void draw(Canvas c) {
        hint = null;
        content(c);
    }

    protected abstract void content(Canvas c);

    protected final void info(String text, int x, int y, int w, int color) {
        surface.small(text, x, y, w, color);
        if (!text.isEmpty() && mouseX >= x && mouseX < x + w && mouseY >= y - 2 && mouseY < y + 10) hint = text;
    }

    @Override
    public String tooltip(int x, int y) {
        return previewMode != null && previewMode.contains(x, y) && controls.contains(previewMode) ? previewMode.label
            : hint;
    }
}

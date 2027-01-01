package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.TextureEditor.*;
import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.io.File;
import java.util.function.BiConsumer;

import industries.angelic.wawelauth.wawelcore.data.TextureType;

/** File drop, model selection and confirmation share the original account and draft. */
public final class TexturePopup extends PreviewPopup {

    private final TextureEditor draft;
    private final Runnable back, saved;
    private final BiConsumer<TextureType, File> select;
    private boolean loading;

    public TexturePopup(TextureEditor draft, Surface surface, BiConsumer<TextureType, File> select, Runnable back,
        Runnable saved) {
        super(KEY + "texture_title", surface);
        this.draft = draft;
        this.select = select;
        this.back = back;
        this.saved = saved;
    }

    public boolean begin(TextureType type, File image) {
        if (loading || image == null || draft.busy() || !draft.permitted(true, type)) return false;
        draft.dropped = null;
        loading = true;
        return true;
    }

    public void loaded(TextureType type, File image) {
        loading = false;
        draft.selected(type, image);
    }

    public void failed(Exception failure) {
        loading = false;
        draft.unavailable(failure);
    }

    @Override
    public void close() {
        if (!draft.busy()) back.run();
    }

    @Override
    public void tick() {
        if (!draft.busy()) return;
        if (draft.completed()) saved.run();
        else if (!draft.busy()) refresh();
    }

    private void activate(int id) {
        if (draft.busy()) return;
        switch (id) {
            case BACK -> close();
            case SKIN, CAPE -> select.accept(id == SKIN ? TextureType.SKIN : TextureType.CAPE, draft.dropped);
            case CLASSIC, SLIM -> {
                draft.slim = id == SLIM;
                refresh();
            }
            case CONFIRM -> {
                draft.submit();
                refresh();
            }
        }
    }

    @Override
    protected void layout() {
        draft.layout(width, height);
        for (TextureEditor.Control item : draft.buttons) {
            if (item.id == PREVIEW_MODE) {
                modeButton(item.x, item.y, item.enabled);
                continue;
            }
            Style style = !item.enabled ? Style.DISABLED : switch (item.style) {
                case PRIMARY -> Style.PRIMARY;
                case DANGER -> Style.DANGER;
                default -> Style.NORMAL;
            };
            add(new Control(item.x, item.y, item.width, item.height, tr(item.key), style, () -> activate(item.id)) {

                @Override
                public void draw(Canvas c, boolean hover) {
                    hover &= item.enabled;
                    if (item.style == TextureEditor.Style.ZONE) {
                        int accent = item.enabled ? c.accent() : FIELD_EDGE;
                        c.fill(x, y, x + width, y + height, (accent & 0xffffff) | (hover ? 0x66000000 : 0x22000000));
                        c.fill(x, y + height - 1, x + width, y + height, accent);
                        c.text(
                            label,
                            x,
                            y + (height - 8) / 2,
                            width,
                            !item.enabled ? TEXT_DISABLED : hover ? TEXT_PRIMARY : TEXT_BUTTON_IDLE,
                            true);
                    } else if (item.style == TextureEditor.Style.ICON) {
                        c.fill(x, y, x + width, y + height, hover ? BUTTON_HOVER : BUTTON_IDLE);
                        boolean selected = draft.slim == (item.id == SLIM);
                        String path = "textures/player_model_" + (item.id == SLIM ? "slim" : "wide") + ".png";
                        surface.icon(path, x + 6, y - 1, 12, 24, selected || hover ? TEXT_PRIMARY : 0xFF686868);
                        if (selected) c.fill(x, y + height - 1, x + width, y + height, c.accent());
                    } else super.draw(c, hover);
                }
            });
        }
    }

    @Override
    public String tooltip(int x, int y) {
        for (int i = 0; i < controls.size(); i++) {
            var item = draft.buttons.get(i);
            Control control = controls.get(i);
            if (item.style == TextureEditor.Style.ICON && item.enabled && control.contains(x, y)) return control.label;
        }
        return super.tooltip(x, y);
    }

    @Override
    protected void content(Canvas c) {
        int x = draft.left, y = draft.top, w = draft.inner;
        panel(c, x - PAD, y - PAD, x + w + PAD, draft.bottom + PAD);
        c.text(draft.title(), x, y + 3, w, THEME_LIGHTER, draft.dropped != null);
        if (draft.dropped != null) return;
        int status = draft.previewY;
        if (draft.type != null && !draft.reset) {
            preview(x, draft.previewY, w, draft.previewHeight);
            status += draft.previewHeight + GAP;
            if (draft.type == TextureType.SKIN)
                surface.small(tr(KEY + "skin_model") + ":", x, draft.controls - GAP - 16, 60, TEXT_SECONDARY);
        }
        info(loading ? tr(ManagerPanel.COMMON + "working") : draft.status, x, status + 2, w - 4, draft.statusColor);
    }
}

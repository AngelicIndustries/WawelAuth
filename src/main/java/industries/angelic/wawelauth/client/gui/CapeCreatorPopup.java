package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.CapeEditor.*;
import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.Locale;

import industries.angelic.wawelauth.client.capecreator.CapeCreator;
import industries.angelic.wawelauth.client.capecreator.CapeExport;
import industries.angelic.wawelauth.wawelclient.CapeUploadInfo;

/** Creator layout, editing and export actions. The host supplies the live player and color picker. */
public final class CapeCreatorPopup extends PreviewPopup {

    private final CapeEditor editor;
    private final CapeCreator creator;
    private final Runnable pick, back;
    private boolean dragging, busy, canExport, hasBackground;
    private CapeUploadInfo upload;
    private Control apng, gif, clear, artwork;

    public CapeCreatorPopup(CapeEditor editor, Surface surface, Runnable pick, Runnable back) {
        super(KEY + "title", surface);
        this.editor = editor;
        creator = editor.creator;
        this.pick = pick;
        this.back = back;
    }

    @Override
    protected void resize() {
        inner = Math.min(416, width - 8) - 2 * PAD;
        left = (width - inner) / 2;
        top = (height - HEIGHT) / 2 + 27;
        dragging = false;
    }

    @Override
    protected void opened() {
        editor.probeUpload();
        editor.requestPreview();
    }

    @Override
    public void tick() {
        if (busy != editor.busy || canExport != editor.canExport()
            || upload != editor.uploadInfo
            || hasBackground != (creator.getBackgroundName() != null)) refresh();
    }

    @Override
    public void close() {
        back.run();
    }

    @Override
    protected void layout() {
        busy = editor.busy;
        hasBackground = creator.getBackgroundName() != null;
        canExport = editor.canExport();
        upload = editor.uploadInfo;
        Style choose = busy ? Style.DISABLED : Style.NORMAL;
        artwork = new Control(left + 62, top, 52, 16, tr(KEY + "choose"), choose, editor::chooseImage);
        add(artwork);
        add(new Control(left + 62, top + STEP, 52, 16, tr(KEY + "choose"), choose, editor::chooseBackground));
        add(new Control(left + 62, top + 47, 30, 14, tr(KEY + "color"), Style.NORMAL, pick) {

            @Override
            public void draw(Canvas c, boolean hover) {
                c.fill(x, y, x + width, y + height, hover ? TEXT_PRIMARY : 0xFF000000);
                c.fill(x + 1, y + 1, x + width - 1, y + height - 1, 0xFF000000 | creator.getColor());
            }
        });
        clear = null;
        if (hasBackground) {
            clear = new Control(left + 194, top + STEP, 16, 16, "x", Style.NORMAL, () -> {
                creator.clearBackground();
                editor.requestPreview();
                refresh();
            });
            add(clear);
        }
        add(new Control(left, top + 4 * STEP, 210, 16, tr(KEY + "elytra"), Style.NORMAL, () -> {
            creator.setOnElytra(!creator.isOnElytra());
            editor.requestPreview();
        }) {

            @Override
            public void draw(Canvas c, boolean hover) {
                c.fill(x, y + 3, x + 9, y + 12, TEXT_PRIMARY);
                c.fill(x + 1, y + 4, x + 8, y + 11, 0xFF1A1A1A);
                if (creator.isOnElytra()) c.fill(x + 2, y + 5, x + 7, y + 10, TEXT_PRIMARY);
                c.text(label, x + 14, y + 4, 196, creator.isOnElytra() ? THEME_LIGHTER : TEXT_SECONDARY, false);
            }
        });
        apng = format(CapeExport.Format.APNG, 62);
        gif = format(CapeExport.Format.GIF, 106);
        int right = left + inner;
        modeButton(right - PreviewButton.SIZE - 3, top + 106, true);
        int footer = top + 158;
        button(right - 60, footer, 60, tr(ManagerPanel.COMMON + "close"), Style.NORMAL, this::close);
        boolean apply = upload != null && upload.isAllowed();
        button(
            right - (apply ? 240 : 150),
            footer,
            84,
            tr(KEY + "save"),
            canExport ? Style.PRIMARY : Style.DISABLED,
            () -> { if (editor.canExport()) editor.save(); });
        if (apply) button(
            right - 150,
            footer,
            84,
            tr(KEY + (upload.isOffline() ? "set" : "upload")),
            canExport ? Style.NORMAL : Style.DISABLED,
            () -> { if (editor.canExport()) editor.upload(); });
    }

    private Control format(CapeExport.Format value, int dx) {
        Control tab = new Control(
            left + dx,
            top + 5 * STEP,
            40,
            16,
            value.name(),
            editor.saveFormat == value ? Style.SELECTED_TAB : Style.NORMAL,
            () -> {
                editor.saveFormat = value;
                refresh();
            });
        add(tab);
        return tab;
    }

    @Override
    public boolean scrollbar(Scrollbar.Event event, int x, int y) {
        if (event == Scrollbar.Event.PRESS)
            dragging = x >= left + 62 && x < left + 154 && y >= top + 69 && y < top + 85;
        if (!dragging) return false;
        if (event == Scrollbar.Event.RELEASE) dragging = false;
        else editor.scale(x - left);
        return true;
    }

    private void label(Canvas c, String key, int row) {
        c.text(tr(KEY + key), left, top + 4 + STEP * row, 60, TEXT_SECONDARY, false);
    }

    @Override
    protected void content(Canvas c) {
        panel(c, left - PAD, top - 27, left + inner + PAD, top - 27 + HEIGHT);
        c.text(title, left, top - 15, inner, THEME_LIGHTER, false);
        label(c, "image", 0);
        label(c, "background", 1);
        label(c, "color", 2);
        label(c, "scale", 3);
        label(c, "format", 5);
        info(
            creator.hasImage() ? tr(KEY + "image_info", creator.getImageName(), creator.getFrameCount())
                : tr(KEY + "no_image"),
            left + 118,
            top + 5,
            92,
            TEXT_SECONDARY);
        info(
            creator.getBackgroundName() != null ? creator.getBackgroundName() : tr(KEY + "no_background"),
            left + 118,
            top + 28,
            74,
            TEXT_SECONDARY);
        c.text(
            String.format(Locale.ROOT, "#%06X", creator.getColor()),
            left + 98,
            top + 50,
            108,
            TEXT_SECONDARY,
            false);
        c.fill(left + 62, top + 77, left + 154, top + 78, TEXT_PRIMARY);
        int knob = left + 62
            + Math.round(
                88f * (creator.getScale() - CapeCreator.MIN_SCALE) / (CapeCreator.MAX_SCALE - CapeCreator.MIN_SCALE));
        c.fill(knob, top + 71, knob + 4, top + 83, TEXT_PRIMARY);
        info(CapeCreator.sizeLabel(creator.getScale()), left + 160, top + 74, 50, TEXT_SECONDARY);
        info(editor.statusLine(), left, top + 140, inner, TEXT_SECONDARY);
        preview(left + PREVIEW, top, inner - PREVIEW, 132);
    }

    @Override
    public String tooltip(int x, int y) {
        if (artwork.contains(x, y)) return tr("wawelauth.gui.drop.image_hint");
        if (clear != null && clear.contains(x, y)) return tr(KEY + "clear_background");
        if (apng.contains(x, y)) return tr(KEY + "format_apng");
        if (gif.contains(x, y)) return tr(KEY + "format_gif");
        return super.tooltip(x, y);
    }
}

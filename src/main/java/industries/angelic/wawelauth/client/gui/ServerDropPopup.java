package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** A drag hint becomes one immutable confirmation. Only the explicit Add button can save. */
public final class ServerDropPopup extends PopupView {

    public static final String KEY = "wawelauth.gui.drop.";
    private static final float SCALE = .85f;
    private static final int ROW = 12;
    private final Typography host;
    private final ToIntFunction<String> measure;
    private final Predicate<ServerLink> save;
    private final Runnable saved, cancel;
    private boolean closed, failed;
    private long lastPulse;
    private ServerLink pending;
    private List<String> lines, error;

    public ServerDropPopup(Typography host, ToIntFunction<String> measure, Predicate<ServerLink> save, Runnable saved,
        Runnable cancel) {
        super(KEY + "confirm_title");
        this.host = host;
        this.cancel = cancel;
        this.measure = measure;
        this.save = save;
        this.saved = saved;
        pulse();
    }

    public void pulse() {
        lastPulse = System.nanoTime();
    }

    public boolean hint() {
        return pending == null && !closed;
    }

    @Override
    public void tick() {
        if (hint() && System.nanoTime() - lastPulse > 8_000_000_000L) close();
    }

    public void offer(ServerLink link) {
        if (!hint()) return;
        if (link == null) {
            close();
            return;
        }
        pending = link;
        refresh();
    }

    @Override
    protected void layout() {
        if (closed) return;
        int w = Math.min(hint() ? 200 : 240, width - 2 * FORM_PADDING - 10);
        lines = host.wrap(hint() ? tr(KEY + "hint_subtitle") : pending.address, (int) (w / SCALE));
        int content = hint() ? 30 : 14 + 2 * (ROW + 4) + FORM_GAP + CONTROL_HEIGHT;
        content += ROW * (lines.size() - 1);
        if (failed) {
            error = host.wrap(tr("wawelauth.gui.server_login.failed"), w);
            content += FORM_GAP + ROW * error.size();
        }
        frame(w, content);
        if (hint()) return;
        int y = bottom - CONTROL_HEIGHT;
        int half = (inner - FORM_GAP) / 2;
        button(left, y, half, tr(ManagerPanel.COMMON + "cancel"), Style.NORMAL, this::close);
        // Never offer acceptance if any part of the address could be off screen.
        button(
            left + half + FORM_GAP,
            y,
            inner - half - FORM_GAP,
            tr(KEY + "add_server"),
            top >= FORM_PADDING ? Style.PRIMARY : Style.DISABLED,
            this::accept);
    }

    private void accept() {
        if (closed || pending == null || top < FORM_PADDING) return;
        if (save.test(pending)) {
            closed = true;
            saved.run();
        } else {
            failed = true;
            refresh();
        }
    }

    @Override
    public void draw(Canvas canvas) {
        if (closed) return;
        if (hint()) {
            panel(canvas, left - FORM_PADDING, top - FORM_PADDING, left + inner + FORM_PADDING, bottom + FORM_PADDING);
            canvas.text(tr(KEY + "hint_title"), left, top + 5, inner, THEME_LIGHTER, true);
            float y = top + 18.5f;
            for (String line : lines) {
                host.scaled(
                    line,
                    left + (int) ((inner - measure.applyAsInt(line) * SCALE) / 2),
                    y,
                    SCALE,
                    TEXT_SECONDARY);
                y += ROW;
            }
            return;
        }
        super.draw(canvas);
        canvas.text(pending.name, left, top + 18, inner, TEXT_PRIMARY, false);
        int y = top + 14 + ROW + 6;
        for (String line : lines) {
            host.scaled(line, left, y + 2.5f, SCALE, TEXT_SECONDARY);
            y += ROW;
        }
        if (failed) {
            y += FORM_GAP;
            for (String line : error) {
                canvas.text(line, left, y, inner, DANGER, false);
                y += ROW;
            }
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        cancel.run();
    }
}

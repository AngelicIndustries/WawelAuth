package industries.angelic.wawelauth.client.gui;

import java.util.Collections;
import java.util.List;

/** Common header, destination and play-connection boundary for in-game plugin dialogs. */
public abstract class PluginPopup<S extends PluginPopup.Surface> extends FormPopup {

    public interface Surface extends Host {

        boolean current();

        long now();

        boolean send(String command);
    }

    static final int HEADER = 30, ROW = 9;
    final S surface;
    private final String subject;
    private String subtitle;

    PluginPopup(String title, S surface, String subject, Runnable cancel) {
        super(title, surface, cancel);
        this.surface = surface;
        this.subject = subject;
    }

    @Override
    protected final void layout() {
        resetFields();
        int w = Math.min(240, width - 32);
        subtitle = host.fit(subject, w);
        layoutBody(w);
    }

    abstract void layoutBody(int w);

    final List<String> lines(String text, int w) {
        return text.isEmpty() ? Collections.emptyList() : host.wrap(text, w);
    }

    final int block(List<String> lines) {
        return lines.isEmpty() ? 0 : lines.size() * ROW + FORM_GAP;
    }

    final void drawLines(Canvas canvas, List<String> lines, int x, int y, int w, int color) {
        for (String line : lines) {
            canvas.text(line, x, y, w, color, false);
            y += ROW;
        }
    }

    @Override
    public void draw(Canvas canvas) {
        super.draw(canvas);
        canvas.text(subtitle, left, top + 15, inner, TEXT_SECONDARY, false);
    }

    @Override
    public String tooltip(int x, int y) {
        return !subtitle.equals(subject) && x >= left && x < left + inner && y >= top + 15 && y < top + 25 ? subject
            : null;
    }
}

package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.List;
import java.util.UUID;
import java.util.function.IntConsumer;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;

/** A confirmation owns its original subject, even when the registry changes while the dialog is open. */
public final class ConfirmPopup extends PopupView {

    public interface Surface extends Typography {

        void face(Portrait portrait, int x, int y, int size);
    }

    public static final class Portrait {

        public final String name;
        public final UUID profile;
        public final ClientProvider provider;

        public Portrait(String name, UUID profile, ClientProvider provider) {
            this.name = name;
            this.profile = profile;
            this.provider = provider;
        }
    }

    public static final class Prompt {

        public final String heading;
        private final String body, note, cancel, confirm, alternative;
        private final Portrait portrait;

        public Prompt(String heading, String body, String note, Portrait portrait, String cancelKey, String confirmKey,
            String alternativeKey) {
            this.heading = heading;
            this.body = body;
            this.note = note;
            this.portrait = portrait;
            this.cancel = cancelKey;
            this.confirm = confirmKey;
            this.alternative = alternativeKey;
        }
    }

    public static Prompt removeProvider(String providerName) {
        String prefix = "wawelauth.gui.multiplayer.remove_provider.";
        return new Prompt(
            tr(prefix + "title", providerName),
            tr(prefix + "subtitle"),
            tr(prefix + "hint"),
            null,
            "wawelauth.gui.common.cancel",
            "wawelauth.gui.common.remove",
            null);
    }

    private static final int TITLE_HEIGHT = 14;
    private static final int LINE = 12;
    private static final int HINT_COLOR = 0xFFD84444;
    private static final int FACE = 18;
    private static final int ALTERNATIVE_WIDTH = 110;
    private final Surface host;
    private final Prompt prompt;
    private final IntConsumer answer;
    private List<String> heading, detail, hint;
    private boolean answered;

    public ConfirmPopup(Surface host, Prompt prompt, IntConsumer answer) {
        super(() -> prompt.heading);
        this.host = host;
        this.prompt = prompt;
        this.answer = answer;
    }

    @Override
    protected void layout() {
        boolean three = prompt.alternative != null;
        inner = Math.min(three ? 260 : 296, width - 2 * FORM_PADDING);
        heading = host.wrap(title, inner);
        int bodyWidth = inner - (prompt.portrait == null ? 0 : FACE + 4);
        detail = host.wrap(prompt.body, three ? (int) (bodyWidth / .9f) : bodyWidth);
        hint = host.wrap(prompt.note, inner);
        int content = TITLE_HEIGHT * heading.size() + FORM_GAP + CONTROL_HEIGHT;
        if (three) content += 8 + portraitRowHeight() + 4 + LINE * hint.size();
        else content += 3 + LINE * detail.size() + FORM_GAP + 11 * hint.size();
        left = (width - inner) / 2;
        top = (height - content) / 2;
        bottom = top + content;
        int row = bottom - CONTROL_HEIGHT;
        if (three) {
            int split = (inner - ALTERNATIVE_WIDTH - 2 * FORM_GAP) / 2;
            button(left, row, split, tr(prompt.confirm), Style.PRIMARY, () -> finish(1));
            button(left + split + FORM_GAP, row, split, tr(prompt.cancel), Style.NORMAL, this::close);
            button(
                left + inner - ALTERNATIVE_WIDTH,
                row,
                ALTERNATIVE_WIDTH,
                tr(prompt.alternative),
                Style.NORMAL,
                () -> finish(2));
        } else {
            int split = (inner - FORM_GAP) / 2;
            button(left, row, split, tr(prompt.cancel), Style.NORMAL, this::close);
            button(
                left + split + FORM_GAP,
                row,
                inner - split - FORM_GAP,
                tr(prompt.confirm),
                Style.DANGER,
                () -> finish(1));
        }
    }

    private int portraitRowHeight() {
        return Math.max(24, LINE * detail.size());
    }

    @Override
    public void draw(Canvas canvas) {
        panel(canvas, left - FORM_PADDING, top - FORM_PADDING, left + inner + FORM_PADDING, bottom + FORM_PADDING);
        lines(heading, left, top + 3, TITLE_HEIGHT, 1f, THEME_LIGHTER);
        int y = top + TITLE_HEIGHT * heading.size();
        if (prompt.alternative != null) {
            y += 4;
            int rowHeight = portraitRowHeight();
            Portrait portrait = prompt.portrait;
            if (portrait != null) host.face(portrait, left, y + (rowHeight - FACE) / 2, FACE);
            lines(
                detail,
                left + (portrait == null ? 0 : FACE + 4),
                y + (rowHeight - detail.size() * LINE) / 2 + 1,
                LINE,
                .9f,
                TEXT_SECONDARY);
            lines(hint, left, y + rowHeight + 8, LINE, 1f, TEXT_PRIMARY);
        } else {
            y += 3;
            lines(detail, left, y + 2, LINE, 1f, TEXT_SECONDARY);
            lines(hint, left, y + LINE * detail.size() + FORM_GAP + 2.5f, 11, .85f, HINT_COLOR);
        }
    }

    private void lines(List<String> lines, int x, float y, int step, float scale, int color) {
        for (String line : lines) {
            host.scaled(line, x, y, scale, color);
            y += step;
        }
    }

    @Override
    public void close() {
        finish(0);
    }

    private void finish(int choice) {
        if (answered) return;
        answered = true;
        answer.accept(choice);
    }
}

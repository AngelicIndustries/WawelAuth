package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.ProviderDiscovery;

/** Only the review's Trust button may save a discovered provider. */
public final class AddProviderPopup extends AccountFormPopup {

    public static final String TITLE = "wawelauth.gui.add_provider.title";
    private static final String KEY = "wawelauth.gui.add_provider.";
    private static final int MAX_ROOT_ROWS = 5;
    private final ProviderDiscovery discovery;
    private final Consumer<String> result;
    private final Field name, address;
    private final Scrollbar scrollbar = new Scrollbar();
    private ProviderDiscovery.Review review;
    private List<String> root, fingerprint;
    private int offset, rows;
    private boolean consumed;

    public AddProviderPopup(Host host, ProviderDiscovery.Service service, Executor ui, Consumer<String> result) {
        super(TITLE, host, () -> result.accept(null));
        this.result = result;
        name = host.editor(KEY + "hint.display_name", 128, Kind.TEXT);
        address = host.editor(KEY + "hint.url", 2048, Kind.TEXT);
        discovery = new ProviderDiscovery(service, ui, this, this::review);
    }

    private void review(ProviderDiscovery.Review found) {
        review = found;
        update();
    }

    @Override
    public boolean editing() {
        return !disposed && review == null && discovery.ready();
    }

    @Override
    protected void layout() {
        if (review == null) {
            form(null, null, 2, 220, 1);
            place(name, 0, inner);
            place(address, 1, inner);
            action(0, 2, COMMON + "cancel", Style.NORMAL, this::close);
            action(1, 2, KEY + "discover", Style.PRIMARY, editing() ? this::submit : null);
            return;
        }
        int w = Math.min(260, width - 32);
        String key = review.fingerprint == null ? tr(KEY + "no_public_key") : review.fingerprint;
        if (key.length() == 64) key = key.substring(0, 32) + "\n" + key.substring(32);
        fingerprint = host.wrap(key, (int) (w / .7f));
        root = host.wrap(tr(COMMON + "api_root", review.root), (int) ((w - Scrollbar.WIDTH - 1) / .8f));
        rows = Math.min(MAX_ROOT_ROWS, root.size());
        int extra = (rows - 1) * LINE + Math.max(0, fingerprint.size() - 2) * 7;
        panelLayout(tr(KEY + "confirm_title", review.name), w, 36 + extra, 1, false);
        offset = Math.min(offset, root.size() - rows);
        scrollbar.layout(left + inner - Scrollbar.WIDTH, bodyY - 4, rows * LINE, rows, root.size());
        action(0, 2, KEY + "reject", Style.NORMAL, this::close);
        action(1, 2, KEY + "trust", Style.PRIMARY, consumed ? null : this::trust);
    }

    @Override
    void drawBody(Canvas canvas) {
        if (review == null) return;
        int y = bodyY - 4;
        for (int i = 0; i < rows; i++) host.small(root.get(offset + i), left, y + 1.5f + i * LINE);
        scrollbar.draw(canvas, offset);
        int label = y + rows * LINE + 4;
        canvas.text(tr(COMMON + "fingerprint"), left, label, inner, TEXT_SECONDARY, false);
        for (int i = 0; i < fingerprint.size(); i++)
            host.scaled(fingerprint.get(i), left, label + 12.5f + 6.3f * i, .7f, THEME_LIGHTER);
    }

    @Override
    public boolean scroll(int amount) {
        if (review == null || rows == root.size()) return false;
        offset = Math.max(0, Math.min(root.size() - rows, offset + amount));
        return true;
    }

    @Override
    public boolean scrollbar(Scrollbar.Event event, int x, int y) {
        return review != null && scrollbar.handle(event, x, y, offset, next -> offset = next);
    }

    @Override
    public void submit() {
        if (editing()) discovery.submit(name.value(), address.value());
    }

    private void trust() {
        if (disposed || consumed) return;
        consumed = true;
        try {
            review.trust();
        } catch (RuntimeException error) {
            text(error.getMessage(), Tone.ERROR);
            return;
        }
        dispose();
        result.accept(review.name);
    }

    @Override
    void detach() {
        discovery.close();
        if (review != null) review.reject();
    }
}

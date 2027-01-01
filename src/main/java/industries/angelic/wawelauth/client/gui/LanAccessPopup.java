package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.io.File;
import java.io.IOException;
import java.util.List;

import industries.angelic.wawelauth.wawelclient.ProviderRegistry;
import industries.angelic.wawelauth.wawelclient.WorldAuthSettings;
import industries.angelic.wawelauth.wawelclient.lan.LanProviders;

/** Same provider choices in the world picker, before publishing, and while hosting. */
public final class LanAccessPopup extends PopupView {

    public static final String KEY = "wawelauth.gui.lan_providers.";
    private static final int ROW = TOGGLE_HEIGHT;
    private static final int HEADER = 18;
    private static final int FOOTER = 4 + ROW + FORM_GAP + CONTROL_HEIGHT;

    @FunctionalInterface
    public interface Apply {

        void update() throws IOException;
    }

    private final File world;
    private final ProviderRegistry registry;
    private final Runnable back, invalid;
    private final Apply live;
    private final Scrollbar bar = new Scrollbar();
    private List<LanProviders.Row> providers;
    private int rows, first;
    private boolean offline;

    public LanAccessPopup(File world, ProviderRegistry registry, Runnable back, Apply live, Runnable invalid) {
        super(KEY + "title");
        this.world = world;
        this.registry = registry;
        this.back = back;
        this.live = live;
        this.invalid = invalid;
    }

    @Override
    protected void resize() {
        providers = LanProviders.rows(world, registry);
        offline = LanProviders.letsOthersIn(world);
        int space = (height - HEADER - FOOTER - 2 * FORM_PADDING - 10) / ROW;
        rows = Math.max(1, Math.min(8, Math.min(space, providers.size())));
        first = Math.max(0, Math.min(first, providers.size() - rows));
        frame(180, HEADER + rows * ROW + FOOTER);
        bar.layout(left + inner - Scrollbar.WIDTH, top + HEADER, rows * ROW, rows, providers.size());
    }

    @Override
    protected void layout() {
        int w = inner - (providers.size() > rows ? Scrollbar.WIDTH : 0);
        for (int i = first; i < Math.min(first + rows, providers.size()); i++) {
            LanProviders.Row row = providers.get(i);
            String label = ProviderDisplayName.displayName(row.provider.getName());
            toggle(
                top + HEADER + ROW * (i - first),
                w,
                label,
                row.accepted,
                () -> change(() -> LanProviders.setAccepted(world, row.provider, !row.accepted)));
        }
        toggle(
            top + HEADER + rows * ROW + 4,
            inner,
            tr(KEY + "offline_players"),
            offline,
            () -> change(() -> LanProviders.setLetsOthersIn(world, !offline)));
        button(left, bottom - CONTROL_HEIGHT, inner, tr("gui.done"), Style.PRIMARY, back);
    }

    private void change(Runnable edit) {
        WorldAuthSettings.Data previous = WorldAuthSettings.load(world);
        try {
            edit.run();
            if (live != null) live.update();
        } catch (IOException | IllegalArgumentException failure) {
            WorldAuthSettings.save(world, previous);
            invalid.run();
            return;
        }
        resize();
        refresh();
    }

    @Override
    public boolean scroll(int delta) {
        if (providers.size() <= rows) return false;
        int next = Math.max(0, Math.min(first + delta, providers.size() - rows));
        if (first != next) {
            first = next;
            refresh();
        }
        return true;
    }

    @Override
    public boolean scrollbar(Scrollbar.Event event, int x, int y) {
        return bar.handle(event, x, y, first, next -> scroll(next - first));
    }

    @Override
    public void draw(Canvas canvas) {
        super.draw(canvas);
        bar.draw(canvas, first);
    }

    @Override
    public String tooltip(int x, int y) {
        if (x < left || x >= left + inner) return null;
        if (y >= top && y < top + 14) return tr(KEY + "title_tooltip");
        int offlineY = top + HEADER + rows * ROW + 4;
        return y >= offlineY && y < offlineY + ROW ? tr(KEY + "offline_players_tooltip") : null;
    }

    @Override
    public void close() {
        back.run();
    }
}

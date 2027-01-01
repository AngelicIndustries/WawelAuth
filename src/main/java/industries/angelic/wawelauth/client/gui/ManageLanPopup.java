package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.List;
import java.util.Objects;

/** The host supplies its native game modes and a connection-specific handle for an optional relay. */
public final class ManageLanPopup<M, A> extends PopupView {

    public static final String KEY = "wawelauth.gui.lan.";

    private static final int ROW = CONTROL_HEIGHT + FORM_GAP;
    private static final int CHEATS_AND_FOOTER = 2 * CONTROL_HEIGHT + 8;

    public interface Host<M, A> {

        boolean current();

        String port();

        A relay();

        String display(A address);

        void copy(A address);

        String modeLabel(M mode);

        void setMode(M mode);

        void setCheats(boolean enabled);

        void access();

        void stop();

        void done();
    }

    private final Host<M, A> host;
    private final List<M> modes;
    private final boolean immediateCheats;
    private M mode;
    private boolean cheats, stopping;
    private A address;
    private int copiedTicks;
    private int modeY;

    public ManageLanPopup(Host<M, A> host, List<M> modes, M mode, boolean cheats, boolean immediateCheats) {
        super(KEY + "manage_title");
        this.host = host;
        this.modes = modes;
        this.mode = mode;
        this.cheats = cheats;
        this.immediateCheats = immediateCheats;
    }

    @Override
    protected void resize() {
        address = host.relay();
        copiedTicks = 0;
    }

    @Override
    protected void layout() {
        int header = 46 + (address == null ? 0 : ROW);
        frame(240, header + 2 * ROW + (immediateCheats ? 14 : 0) + CHEATS_AND_FOOTER);
        modeY = top + header;
        if (stopping) return;
        int half = (inner - FORM_GAP) / 2;
        if (address != null) {
            button(
                left + inner - half,
                top + 27,
                half,
                tr(KEY + (copiedTicks > 0 ? "copied" : "copy_e4mc")),
                Style.NORMAL,
                this::copy);
        }
        button(left, modeY, inner, tr("selectWorld.gameMode") + " " + host.modeLabel(mode), Style.NORMAL, () -> {
            mode = modes.get((modes.indexOf(mode) + 1) % modes.size());
            host.setMode(mode);
            refresh();
        });
        button(left, modeY + ROW, inner, tr(LanAccessPopup.KEY + "button"), Style.NORMAL, host::access);
        button(
            left,
            bottom - CHEATS_AND_FOOTER,
            inner,
            tr("selectWorld.allowCommands") + " " + tr(cheats ? "options.on" : "options.off"),
            cheats ? Style.PRIMARY : Style.NORMAL,
            () -> {
                cheats = !cheats;
                host.setCheats(cheats);
                refresh();
            });
        button(left, bottom - CONTROL_HEIGHT, half, tr(KEY + "stop"), Style.DANGER, () -> {
            stopping = true;
            refresh();
            host.stop();
        });
        button(left + inner - half, bottom - CONTROL_HEIGHT, half, tr("gui.done"), Style.PRIMARY, this::close);
    }

    private void copy() {
        if (address == null || !host.current() || !address.equals(host.relay())) return;
        host.copy(address);
        copiedTicks = 30;
        refresh();
    }

    @Override
    public void tick() {
        if (stopping) return;
        if (!host.current()) {
            close();
            return;
        }
        A next = host.relay();
        if (!Objects.equals(address, next)) {
            address = next;
            copiedTicks = 0;
            refresh();
        } else if (copiedTicks > 0 && --copiedTicks == 0) refresh();
    }

    @Override
    public void draw(Canvas canvas) {
        super.draw(canvas);
        String port = host.port();
        if (port != null) canvas.text(tr(KEY + "port", port), left, top + 16, inner, TEXT_SECONDARY, false);
        if (address != null) {
            canvas.text(
                tr(KEY + "e4mc", host.display(address)),
                left,
                top + 32,
                (inner - FORM_GAP) / 2,
                TEXT_SECONDARY,
                false);
        }
        canvas.text(tr(KEY + "new_players"), left, modeY - 13, inner, TEXT_SECONDARY, false);
        if (immediateCheats)
            canvas.text(tr(KEY + "everyone"), left, bottom - CHEATS_AND_FOOTER - 12, inner, TEXT_SECONDARY, false);
    }

    @Override
    public void close() {
        if (!stopping) host.done();
    }
}

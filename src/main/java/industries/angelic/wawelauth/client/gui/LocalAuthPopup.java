package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.COMMON;
import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import industries.angelic.wawelauth.wawelclient.LocalProviderTrust;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

/** The same explicit review and verification step precedes first-use login and registration on both clients. */
public final class LocalAuthPopup extends PopupView {

    public enum Action {
        REVIEW,
        LOGIN,
        REGISTER
    }

    public interface Host extends Typography, Executor {

        void copy(String fingerprint);

        boolean active();

        CompletableFuture<LocalProviderTrust.Verified> verify();

        TrustedProvider accept(LocalProviderTrust.Verified verified);

        void open(Action action, TrustedProvider provider, AccountActions actions);

        void cancel();
    }

    private static final String KEY = "wawelauth.gui.local_auth.";
    private static final int LINE = 9;
    private final LocalProviderTrust offer;
    private final Host host;
    private final Action action;
    private final List<String> details = new ArrayList<>();
    private TrustedProvider target;
    private AccountActions actions;
    private boolean checking, failed, fits;
    private int fingerprintTop, copied;

    public LocalAuthPopup(String address, LocalProviderTrust offer, Action action, Host host) {
        super(KEY + "title", address);
        this.offer = offer;
        this.action = action;
        this.host = host;
    }

    @Override
    protected void resize() {
        frame(240, 120);
        details.clear();
        details.addAll(host.wrap(offer.root, inner));
        details.add("");
        fingerprintTop = details.size();
        details.add("SHA-256");
        details.addAll(host.wrap(offer.fingerprint.substring(0, 32), inner));
        details.addAll(host.wrap(offer.fingerprint.substring(32), inner));
        int required = 75 + details.size() * LINE;
        fits = required <= height - 2 * FORM_PADDING;
        if (fits) frame(240, required);
    }

    @Override
    protected void layout() {
        boolean register = target != null && actions.canRegister();
        int w = register ? (inner - 2 * FORM_GAP) / 3 : (inner - FORM_GAP) / 2;
        int y = bottom - CONTROL_HEIGHT;
        boolean blocked = !fits || offer.conflict || failed;
        button(left, y, blocked ? inner : w, tr(COMMON + "cancel"), Style.NORMAL, this::close);
        if (blocked) return;
        if (target == null) {
            if (offer.known == null) button(
                left + w + FORM_GAP,
                y,
                w,
                tr("wawelauth.gui.add_provider.trust"),
                checking ? Style.DISABLED : Style.PRIMARY,
                this::verify);
            return;
        }
        if (register)
            button(left + w + FORM_GAP, y, w, tr(COMMON + "register"), Style.NORMAL, () -> open(Action.REGISTER));
        button(left + inner - w, y, w, tr(COMMON + "login"), Style.PRIMARY, () -> open(Action.LOGIN));
    }

    private void open(Action intent) {
        if (!host.active()) close();
        else if (intent == Action.LOGIN || intent == Action.REGISTER && actions.canRegister())
            host.open(intent, target, actions);
    }

    private void verify() {
        if (checking || target != null || failed || offer.conflict || !fits || !host.active()) return;
        checking = true;
        refresh();
        host.verify()
            .whenCompleteAsync((verified, error) -> {
                if (!host.active()) return;
                checking = false;
                failed = error != null;
                if (!failed) {
                    try {
                        target = host.accept(verified);
                        actions = verified.actions;
                    } catch (RuntimeException changed) {
                        failed = true;
                    }
                }
                if (!failed && (action == Action.LOGIN || action == Action.REGISTER && actions.canRegister()))
                    open(action);
                else refresh();
            }, host);
    }

    private boolean overFingerprint(int x, int y) {
        return fits && x >= left
            && x < left + inner
            && y < top + 18 + details.size() * LINE
            && y >= top + 18 + fingerprintTop * LINE;
    }

    public boolean copy(int x, int y) {
        if (!overFingerprint(x, y)) return false;
        host.copy(offer.fingerprint);
        copied = 30;
        return true;
    }

    @Override
    public void tick() {
        // Forge can attach a popup before it becomes the active layer. Start once the review is visible.
        if (offer.known != null && target == null && !checking && !failed) verify();
        if (copied > 0) copied--;
    }

    @Override
    public String tooltip(int x, int y) {
        return overFingerprint(x, y) ? tr(COMMON + (copied > 0 ? "copied" : "click_to_copy")) : null;
    }

    @Override
    public void draw(Canvas canvas) {
        super.draw(canvas);
        if (fits) {
            int y = top + 18;
            for (String line : details) {
                canvas.text(line, left, y, inner, TEXT_PRIMARY, false);
                y += LINE;
            }
        }
        String message = offer.conflict ? "conflict"
            : failed ? "failed"
                : checking ? "status.resolving"
                    : target == null ? "review" : !actions.canRegister() ? "closed" : "trusted";
        String text = fits ? tr(KEY + message, target == null ? "" : target.name())
            : tr("wawelauth.gui.add_provider.too_long");
        int color = !fits || failed || offer.conflict ? DANGER : TEXT_SECONDARY;
        List<String> lines = host.wrap(text, inner);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            canvas.text(lines.get(i), left, bottom - 44 + LINE * i, inner, color, false);
        }
    }

    @Override
    public void close() {
        host.cancel();
    }
}

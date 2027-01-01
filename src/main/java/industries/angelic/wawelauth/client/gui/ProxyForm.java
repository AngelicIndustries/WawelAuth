package industries.angelic.wawelauth.client.gui;

import java.util.concurrent.CompletableFuture;

import industries.angelic.wawelauth.wawelclient.ProviderRegistry.ProbeOutcome;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;

/** Both renderers poll on the game thread. Editing while a test runs invalidates its result. */
public final class ProxyForm {

    private static final String KEY = ProxyEditorTarget.MANAGER;
    private final ProxyEditorTarget target;
    private ProxyEditor saved;
    private ProxyEditorTarget.Result result;
    private CompletableFuture<ProxyEditorTarget.Result> pending;
    private boolean obsolete;

    public ProxyForm(ProxyEditorTarget target) {
        this.target = target;
        saved = target.initial;
        changed();
    }

    public ProxyEditor saved() {
        return saved;
    }

    public boolean dirty(ProxyEditor draft) {
        return draft.differsFrom(saved);
    }

    public boolean busy() {
        return pending != null;
    }

    public int header() {
        return 14 + target.subjectLines.length * 10 + PopupPalette.FORM_GAP;
    }

    public int body() {
        return 4 * PopupPalette.CONTROL_HEIGHT + 3 * PopupPalette.FORM_GAP
            + (target.provider ? 16 : PopupPalette.FORM_GAP);
    }

    public int height() {
        return header() + body() + 27 + PopupPalette.FORM_GAP + PopupPalette.CONTROL_HEIGHT;
    }

    public String status(boolean secondary) {
        return ClientPlatform.tr(
            secondary ? target.secondaryStatusKey : KEY + "proxy_status_proxy",
            secondary ? result.secondaryText : result.proxyText);
    }

    public int color(boolean secondary) {
        ProbeOutcome outcome = secondary ? result.secondaryOutcome : result.proxyOutcome;
        if (outcome == ProbeOutcome.ERROR) return PopupPalette.DANGER;
        if (outcome == ProbeOutcome.SUCCESS) return 0xFF55FF55;
        return PopupPalette.TEXT_SECONDARY;
    }

    public void changed() {
        obsolete = pending != null;
        result = new ProxyEditorTarget.Result();
        result.secondaryText = target.secondaryIdle;
    }

    public boolean apply(ProxyEditor draft) {
        if (busy()) return false;
        try {
            ProviderProxySettings settings = target.settings(draft, false);
            target.save(settings);
            saved = ProxyEditor.from(settings);
            changed();
            return true;
        } catch (RuntimeException e) {
            error(e);
            return false;
        }
    }

    public void test(ProxyEditor draft) {
        if (busy()) return;
        changed();
        try {
            ProviderProxySettings settings = target.settings(draft, true);
            result.proxyText = ClientPlatform.tr(KEY + "proxy_testing_proxy");
            result.secondaryText = target.testing;
            pending = CompletableFuture.supplyAsync(() -> target.probe(settings));
        } catch (RuntimeException e) {
            error(e);
        }
    }

    public boolean tick() {
        if (pending == null || !pending.isDone()) return false;
        try {
            if (!obsolete) result = pending.join();
        } catch (RuntimeException e) {
            error(e);
        }
        pending = null;
        return true;
    }

    private void error(RuntimeException e) {
        result = new ProxyEditorTarget.Result();
        result.proxyOutcome = ProbeOutcome.ERROR;
        result.proxyText = ProxyEditorTarget.message(e);
    }
}

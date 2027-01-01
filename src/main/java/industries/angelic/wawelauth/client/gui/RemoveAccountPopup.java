package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.MANAGER;
import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.LongFunction;

import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

/** Forget one saved login. Deleting the provider's account is a separate credentials action. */
public final class RemoveAccountPopup extends AccountFormPopup {

    public static final String TITLE = MANAGER + "remove_title";
    private final ClientAccount selected;
    private final Executor ui;
    private final LongFunction<ClientAccount> lookup;
    private final LongFunction<CompletableFuture<Void>> remove;
    private final Runnable removed;
    private final boolean invalidate;
    private List<String> lines;
    private boolean pending, failed;

    public RemoveAccountPopup(Host host, ClientAccount account, Executor ui, LongFunction<ClientAccount> lookup,
        LongFunction<CompletableFuture<Void>> remove, Runnable back, Runnable removed) {
        super(TITLE, host, back, StandaloneManagerSelection.name(account));
        selected = account;
        this.ui = ui;
        this.lookup = lookup;
        this.remove = remove;
        this.removed = removed;
        invalidate = account.invalidateOnRemoval();
    }

    @Override
    protected void layout() {
        String note = tr(MANAGER + "remove_from_store");
        if (invalidate) note += " " + tr(MANAGER + "remove_warning");
        lines = host.wrap(failed ? tr(MANAGER + "change_failed") : note, Math.min(240, width - 32));
        panelLayout(title, 240, lines.size() * LINE + 8, 1, false);
        action(0, 2, COMMON + "cancel", Style.NORMAL, pending ? null : this::close);
        action(1, 2, COMMON + (pending ? "working" : "remove"), Style.DANGER, pending || failed ? null : this::confirm);
    }

    @Override
    void drawBody(Canvas canvas) {
        for (int i = 0; i < lines.size(); i++)
            canvas.text(lines.get(i), left, bodyY + i * LINE, inner, failed ? DANGER : TEXT_SECONDARY, false);
    }

    private void confirm() {
        if (disposed || pending || failed) return;
        pending = true;
        update();
        CompletableFuture<Void> operation;
        try {
            long id = selected.getId();
            ClientAccount live = lookup.apply(id);
            if (!ManagerPanel.sameAccount(selected, live) || invalidate != live.invalidateOnRemoval()) {
                failure();
                return;
            }
            operation = remove.apply(id);
        } catch (RuntimeException error) {
            failure();
            return;
        }
        operation.whenComplete((ignored, error) -> ui.execute(() -> {
            if (disposed) return;
            if (error != null) failure();
            else {
                dispose();
                removed.run();
            }
        }));
    }

    private void failure() {
        pending = false;
        failed = true;
        update();
    }

    @Override
    public void close() {
        if (!pending) super.close();
    }

    @Override
    public boolean editing() {
        return false;
    }

    @Override
    public void submit() {}

    @Override
    void detach() {}
}

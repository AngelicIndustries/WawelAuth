package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class ManagerConfirm extends AccountPopup {
    private final String note, action;
    private final Supplier<CompletableFuture<Void>> operation;
    private final Runnable success;
    private boolean busy, failed;

    ManagerConfirm(Screen parent, String title, String note, String action,
                   Supplier<CompletableFuture<Void>> operation, Runnable success) {
        super(parent, title);
        this.note = note;
        this.action = action;
        this.operation = operation;
        this.success = success;
    }

    static ManagerConfirm account(ManagerScreen owner, AccountStore store, ManagerPanel panel) {
        String provider = panel.providerName();
        long id = panel.accountId();
        String warning = get(MANAGER + "remove_from_store");
        if (panel.account().ownsSession() && !panel.offline()) warning += " " + get(MANAGER + "remove_warning");
        return new ManagerConfirm(owner, get(MANAGER + "remove_title", panel.name()), warning, get(COMMON + "remove"),
            () -> {
                if (store != ClientAccounts.store() || !panel.current(store.registry.getProvider(provider))
                    || !panel.currentAccount(store.manager.getAccount(id))) throw new IllegalStateException();
                return store.manager.removeAccount(id);
            }, () -> owner.reopen(provider, -1));
    }

    @Override protected void init() {
        frame(74);
        int half = (inner - FORM_GAP) / 2;
        button(left, bottom - CONTROL_HEIGHT, half, get(COMMON + "cancel"), false, this::onClose).active = !busy;
        button(left + half + FORM_GAP, bottom - CONTROL_HEIGHT, half,
            busy ? get(COMMON + "working") : "§c" + action, false, this::submit).active = !busy && !failed;
    }

    private void submit() {
        if (busy || failed) return;
        busy = true;
        rebuildWidgets();
        try {
            operation.get().whenComplete((ignored, error) -> minecraft.execute(() -> {
                if (minecraft.screen != this) return;
                if (error == null) success.run();
                else failure();
            }));
        } catch (RuntimeException e) {
            failure();
        }
    }

    private void failure() {
        busy = false;
        failed = true;
        rebuildWidgets();
    }

    @Override public void onClose() {
        if (!busy) super.onClose();
    }

    @Override protected void content(GuiGraphics g) {
        g.drawWordWrap(font, Component.literal(failed ? get(MANAGER + "change_failed") : note),
            left, top + 18, inner, failed ? DANGER : TEXT_SECONDARY);
    }
}

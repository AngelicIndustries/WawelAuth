package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.COMMON;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import industries.angelic.wawelauth.wawelclient.LocalProviderTrust;
import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.http.YggdrasilRequestException;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

final class LocalAuthScreen extends AccountPopup {
    private static final String KEY = "wawelauth.gui.local_auth.";
    enum Action { REVIEW, LOGIN, REGISTER }

    private final Action action;
    private final PickerScreen picker;
    private final ServerData server;
    private final String address;
    private final LocalProviderTrust offer;
    private TrustedProvider target;
    private AccountActions actions;
    private List<FormattedCharSequence> details;
    private boolean checking, failed, fits;
    private long copiedUntil;

    LocalAuthScreen(PickerScreen picker, ServerData server, LocalProviderTrust offer, Action action) {
        super(picker, get(KEY + "title", server.ip));
        this.action = action;
        this.picker = picker;
        this.server = server;
        this.address = server.ip;
        this.offer = offer;
    }

    @Override protected void init() {
        frame(120);
        details = font.split(Component.literal(offer.root + "\n\nSHA-256\n"
            + offer.fingerprint.substring(0, 32) + "\n" + offer.fingerprint.substring(32)), inner);
        int required = 75 + details.size() * font.lineHeight;
        fits = required <= height - 2 * FORM_PADDING;
        if (fits) frame(required);
        boolean register = target != null && actions.canRegister();
        int w = register ? (inner - 2 * FORM_GAP) / 3 : (inner - FORM_GAP) / 2;
        int y = bottom - CONTROL_HEIGHT;
        boolean blocked = !fits || offer.conflict || failed;
        button(left, y, blocked ? inner : w, get(COMMON + "cancel"), false, this::onClose);
        if (blocked) return;
        if (target == null) {
            if (offer.known != null && !checking) verify();
            if (offer.known == null) button(left + w + FORM_GAP, y, w, get("wawelauth.gui.add_provider.trust"),
                true, this::verify).active = !checking;
            return;
        }
        if (register) button(left + w + FORM_GAP, y, w, get(COMMON + "register"), false, () -> open(Action.REGISTER));
        button(left + inner - w, y, w, get(COMMON + "login"), true, () -> open(Action.LOGIN));
    }

    private void open(Action intent) {
        if (!current()) onClose();
        else if (intent == Action.REGISTER) {
            if (actions.canRegister())
                minecraft.setScreen(new RegistrationScreen(picker, target, actions, this::current, picker::loginFinished));
        } else if (intent == Action.LOGIN) ClientAccounts.openLogin(picker, target, "", picker::loginFinished);
    }

    private boolean current() {
        return address.equals(server.ip) && offer.current(ClientAccounts.store(), target);
    }

    private void verify() {
        if (checking || !address.equals(server.ip)) return;
        checking = true;
        var route = ServerProxy.settings(server);
        var store = ClientAccounts.store();
        CompletableFuture.supplyAsync(() -> {
            try {
                return offer.verify(store, Discovery.query(address, route).providers());
            } catch (IOException | YggdrasilRequestException e) {
                throw new CompletionException(e);
            }
        }, Util.ioPool()).whenCompleteAsync((verified, error) -> {
            if (minecraft.screen != this || !address.equals(server.ip)) return;
            checking = false;
            failed = error != null;
            if (!failed) {
                try {
                    target = verified.accept();
                    actions = verified.actions;
                } catch (RuntimeException changed) {
                    failed = true;
                }
            }
            if (!failed && (action == Action.LOGIN || action == Action.REGISTER && actions.canRegister())) open(action);
            else rebuildWidgets();
        }, minecraft);
        if (offer.known == null) rebuildWidgets();
    }

    private boolean overFingerprint(double x, double y) {
        int end = top + 18 + details.size() * font.lineHeight;
        return fits && x >= left && x < left + inner && y < end && y >= end - 3 * font.lineHeight;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && overFingerprint(x, y)) {
            minecraft.keyboardHandler.setClipboard(offer.fingerprint);
            copiedUntil = Util.getMillis() + 1500;
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override protected void content(GuiGraphics g) {
        if (!fits) {
            feedback(g, get("wawelauth.gui.add_provider.too_long"), top + 20, DANGER);
            return;
        }
        int y = top + 18;
        for (var line : details) {
            g.drawString(font, line, left, y, TEXT_PRIMARY);
            y += font.lineHeight;
        }
        if (overFingerprint(mouseX, mouseY)) {
            setTooltipForNextRenderPass(Component.translatable(COMMON + (Util.getMillis() < copiedUntil ? "copied" : "click_to_copy")));
        }
        String message = offer.conflict ? "conflict" : failed ? "failed" : checking ? "status.resolving"
            : target == null ? "review" : !actions.canRegister() ? "closed" : "trusted";
        feedback(g, get(KEY + message, target == null ? "" : target.name()), bottom - 44,
            failed || offer.conflict ? DANGER : TEXT_SECONDARY);
    }
}

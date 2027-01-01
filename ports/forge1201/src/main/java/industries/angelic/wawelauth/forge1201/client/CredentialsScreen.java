package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;
import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import industries.angelic.wawelauth.client.auth.PasswordChange;
import industries.angelic.wawelauth.client.gui.ManagerPanel;
import industries.angelic.wawelauth.client.gui.ProviderDisplayName;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

final class CredentialsScreen extends AccountPopup {
    private static final String KEY = "wawelauth.gui.credentials.";
    private final ManagerScreen owner;
    private final ManagerPanel panel;
    private final AccountActions actions;
    private EditBox current, next, confirmation, proof;
    private boolean deleting, busy;
    private String status = "";
    private int color;

    static void open(ManagerScreen owner, ManagerPanel panel, AccountActions actions) {
        if (actions.canChangePassword() || actions.canDeleteAccount())
            Minecraft.getInstance().setScreen(new CredentialsScreen(owner, panel, actions));
        else if (actions.canManageFactors()) factors(owner, panel);
    }

    private static void factors(ManagerScreen owner, ManagerPanel panel) {
        if (!owner.current(panel)) owner.reopen(panel.providerName(), -1);
        else Minecraft.getInstance().setScreen(new FactorScreen(owner, panel.account(),
            ClientAccounts.store().manager.factors(panel.account())));
    }

    private CredentialsScreen(ManagerScreen owner, ManagerPanel panel, AccountActions actions) {
        super(owner, get(MANAGER + "credentials"));
        this.owner = owner;
        this.panel = panel;
        this.actions = actions;
    }

    @Override protected String heading() {
        return deleting ? get(KEY + "delete_title", panel.name()) : super.heading();
    }

    @Override protected void init() {
        int count = 1 + (actions.canChangePassword() ? 2 : 0) + (actions.canManageFactors() ? 1 : 0);
        frame(deleting ? 74 : 94 + count * 24);
        int half = (inner - FORM_GAP) / 2, right = left + half + FORM_GAP;
        if (deleting) {
            button(left, bottom - 18, half, get(COMMON + "cancel"), false, this::onClose).active = !busy;
            button(right, bottom - 18, half, "§c" + get(COMMON + "delete"), false, () -> submit(true)).active = !busy;
            return;
        }
        int y = top + 32;
        current = passwordField(y, KEY + "current_password", value(current));
        if (actions.canChangePassword()) {
            next = passwordField(y += 24, KEY + "new_password", value(next));
            confirmation = passwordField(y += 24, KEY + "confirm_new_password", value(confirmation));
        }
        if (actions.canManageFactors()) {
            proof = inputField(y + 24, "wawelauth.gui.factor.optional", value(proof), 22, true);
            button(left, bottom - 18, half, get("wawelauth.gui.factor.title"), false, () -> factors(owner, panel));
        }
        boolean both = actions.canChangePassword() && actions.canDeleteAccount();
        if (actions.canChangePassword())
            button(left, bottom - 42, both ? half : inner, get(KEY + "change_password"), true, () -> submit(false));
        if (actions.canDeleteAccount())
            button(both ? right : left, bottom - 42, both ? half : inner, "§c" + get(KEY + "delete_account"), false, () -> {
                if (value(current).isEmpty()) error(get(KEY + "error.delete_requires_password"));
                else {
                    status = "";
                    deleting = true;
                    rebuildWidgets();
                }
            });
        boolean split = actions.canManageFactors();
        button(split ? right : left, bottom - 18, split ? half : inner, get(COMMON + "close"), false, this::onClose);
        if (busy) {
            for (var child : children()) if (child instanceof net.minecraft.client.gui.components.AbstractWidget widget)
                widget.active = false;
        } else setInitialFocus(current);
    }

    private void error(String text) {
        status = text;
        color = DANGER;
    }

    private void submit(boolean remove) {
        if (busy || deleting != remove) return;
        if (!owner.current(panel)) {
            owner.reopen(panel.providerName(), -1);
            return;
        }
        if (!remove) {
            String error = PasswordChange.error(value(current), value(next), value(confirmation));
            if (error != null) { error(get(error)); return; }
        }
        busy = true;
        color = TEXT_SECONDARY;
        status = get(KEY + (remove ? "status.deleting" : "status.updating"));
        var manager = ClientAccounts.store().manager;
        var result = remove ? manager.deleteWawelAuthAccount(panel.accountId(), value(current), value(proof))
            : manager.changePassword(panel.accountId(), value(current), value(next), value(proof));
        clearSecrets();
        rebuildWidgets();
        result.whenCompleteAsync((ignored, failure) -> {
            if (minecraft.screen != this) return;
            busy = deleting = false;
            if (failure != null) {
                var cause = failure.getCause() == null ? failure : failure.getCause();
                error(cause.getMessage() == null ? get(MANAGER + "change_failed") : cause.getMessage());
            } else if (remove) {
                owner.reopen(panel.providerName(), -1);
                return;
            } else {
                status = get(KEY + "status.changed");
                color = THEME_LIGHTER;
            }
            rebuildWidgets();
        }, minecraft);
    }

    private void clearSecrets() {
        for (var box : new EditBox[]{current, next, confirmation, proof}) if (box != null) box.setValue("");
    }

    @Override public void onClose() {
        if (busy) return;
        if (deleting) {
            deleting = false;
            rebuildWidgets();
        } else super.onClose();
    }

    @Override public void removed() { clearSecrets(); }

    @Override protected void content(GuiGraphics g) {
        if (deleting) {
            g.drawWordWrap(font, Component.translatable(KEY + "delete_warning"), left, top + 18, inner, TEXT_SECONDARY);
            small(g, status, left, bottom - 32, inner, color);
            return;
        }
        small(g, get(KEY + "selected", panel.name(), ProviderDisplayName.displayName(panel.providerName())),
            left, top + 16, inner, TEXT_SECONDARY);
        for (var box : new EditBox[]{current, next, confirmation, proof}) if (box != null) field(g, box, inner);
        feedback(g, status, bottom - 63, color);
    }
}

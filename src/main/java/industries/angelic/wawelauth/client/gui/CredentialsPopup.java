package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.CredentialFlow;
import industries.angelic.wawelauth.client.auth.PasswordChange;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

public final class CredentialsPopup extends AccountFormPopup {

    private static final String KEY = "wawelauth.gui.credentials.";
    private final List<Field> editors = new ArrayList<>();
    private final Field current, next, confirm, proof;
    private final CredentialFlow flow;
    private final AccountActions actions;
    private final String name, detail;
    private final Runnable factors;
    private boolean deleting;

    public CredentialsPopup(Host host, String provider, String name, AccountActions actions, Executor ui,
        BooleanSupplier currentAccount, CredentialFlow.Change change, CredentialFlow.Delete delete, Runnable factors,
        Runnable back, Runnable deleted) {
        super(ManagerPanel.MANAGER + "credentials", provider, host, currentAccount, back);
        this.actions = actions;
        this.name = name;
        this.factors = factors;
        detail = tr(KEY + "selected", name, ProviderDisplayName.displayName(provider));
        current = field(KEY + "current_password", 256);
        next = actions.canChangePassword() ? field(KEY + "new_password", 256) : null;
        confirm = actions.canChangePassword() ? field(KEY + "confirm_new_password", 256) : null;
        proof = actions.canManageFactors() ? field("wawelauth.gui.factor.optional", 22) : null;
        flow = new CredentialFlow(provider, ui, this, change, delete, deleted);
    }

    private Field field(String key, int limit) {
        Field field = host.editor(key, limit, Kind.PASSWORD);
        editors.add(field);
        return field;
    }

    @Override
    void detach() {
        flow.close();
        clearSecrets();
    }

    @Override
    public boolean editing() {
        return flow.ready() && !deleting;
    }

    private void clearSecrets() {
        editors.forEach(Field::clear);
    }

    @Override
    protected void layout() {
        form(detail, null, editors.size(), 260, 2);
        for (int i = 0; i < editors.size(); i++) place(editors.get(i), i, inner);
        int count = actions.canChangePassword() && actions.canDeleteAccount() ? 2 : 1;
        if (actions.canChangePassword())
            action(0, count, KEY + "change_password", Style.PRIMARY, flow.ready() ? this::change : null);
        if (actions.canDeleteAccount())
            action(count - 1, count, KEY + "delete_account", Style.DANGER, flow.ready() ? this::ask : null);
        int y = bottom - CONTROL_HEIGHT;
        int columns = actions.canManageFactors() ? 2 : 1;
        if (actions.canManageFactors()) actionAt(
            y,
            0,
            columns,
            "wawelauth.gui.factor.title",
            Style.NORMAL,
            flow.ready() ? this::openFactors : null);
        actionAt(y, columns - 1, columns, COMMON + "close", Style.NORMAL, flow.busy() ? null : this::close);
        if (deleting) confirmation(tr(KEY + "delete_title", name), tr(KEY + "delete_warning"), this::delete);
    }

    // No default action. Changing or deleting an account requires an explicit button press.
    @Override
    public void submit() {}

    private boolean available() {
        if (!editing()) return false;
        editors.forEach(Field::mask);
        return check(KEY + "error.changed");
    }

    private void openFactors() {
        if (available()) {
            dispose();
            factors.run();
        }
    }

    private void change() {
        if (!available()) return;
        String password = current.value(), replacement = next.value();
        String error = PasswordChange.error(password, replacement, confirm.value());
        if (error != null) {
            message(error, Tone.ERROR);
            return;
        }
        String code = proof == null ? "" : proof.value();
        clearSecrets();
        flow.change(password, replacement, code);
    }

    private void ask() {
        if (!available()) return;
        if (current.value()
            .isEmpty()) {
            message(KEY + "error.delete_requires_password", Tone.ERROR);
            return;
        }
        deleting = true;
        text("", Tone.PROGRESS);
    }

    private void delete() {
        if (!deleting || !flow.ready()) return;
        deleting = false;
        if (!check(KEY + "error.changed")) return;
        String password = current.value(), code = proof == null ? "" : proof.value();
        clearSecrets();
        flow.delete(password, code);
    }

    @Override
    public void close() {
        if (flow.busy()) return;
        if (deleting) {
            deleting = false;
            update();
        } else super.close();
    }
}

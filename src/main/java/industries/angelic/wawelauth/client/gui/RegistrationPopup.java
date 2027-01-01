package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.wawelclient.platform.ClientPlatform.tr;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import industries.angelic.wawelauth.client.auth.RegistrationFlow;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

public final class RegistrationPopup extends AccountFormPopup {

    private static final String KEY = "wawelauth.gui.register.";
    private final RegistrationFlow flow;
    private final String root;
    private final Field username, password, confirm, invite;

    public RegistrationPopup(Host host, String provider, String root, AccountActions actions,
        RegistrationFlow.Service service, Executor ui, BooleanSupplier current, Consumer<String> result) {
        super(KEY + "title", provider, host, current, () -> result.accept(null));
        this.root = root;
        username = host.editor(COMMON + "username", 64, Kind.TEXT);
        password = host.editor(COMMON + "password", 256, Kind.PASSWORD);
        confirm = host.editor(KEY + "hint.confirm_password", 256, Kind.PASSWORD);
        invite = host
            .editor(KEY + (actions.requiresInvite() ? "hint.invite_required" : "hint.invite_token"), 128, Kind.MASKED);
        flow = new RegistrationFlow(provider, actions, service, ui, this, ignored -> {
            clearSecrets();
            result.accept(
                current.getAsBoolean() ? username.value()
                    .trim() : null);
        });
        focus(username);
    }

    @Override
    void detach() {
        flow.close();
        clearSecrets();
    }

    @Override
    public boolean editing() {
        return flow.ready();
    }

    @Override
    protected void layout() {
        form(root, null, 4);
        place(username, 0, inner);
        place(password, 1, inner);
        place(confirm, 2, inner);
        place(invite, 3, inner - STEP);
        add(
            new Control(
                left + inner - CONTROL_HEIGHT,
                invite.y,
                CONTROL_HEIGHT,
                CONTROL_HEIGHT,
                tr(COMMON + "paste_clipboard"),
                editing() ? Style.NORMAL : Style.DISABLED,
                editing() ? this::paste : null) {

                @Override
                public void draw(Canvas c, boolean hover) {
                    c.fill(
                        x,
                        y,
                        x + width,
                        y + height,
                        press == null ? BUTTON_DISABLED : hover ? BUTTON_HOVER : BUTTON_IDLE);
                    host.pasteIcon(x + 3, y + 3, hover);
                }
            });
        action(0, 2, "gui.cancel", Style.NORMAL, this::close);
        action(1, 2, COMMON + "register", Style.PRIMARY, editing() ? this::submit : null);
    }

    private void paste() {
        if (!editing()) return;
        invite.set(RegistrationFlow.inviteFromClipboard(host.clipboard(), true));
        focus(invite);
        update();
    }

    @Override
    public void submit() {
        if (!editing() || !check(KEY + "error.changed")) return;
        password.mask();
        confirm.mask();
        flow.submit(username.value(), password.value(), confirm.value(), invite.value());
    }

    private void clearSecrets() {
        password.clear();
        confirm.clear();
        invite.clear();
    }

    @Override
    public String tooltip(int x, int y) {
        if (x >= left + inner - CONTROL_HEIGHT && x < left + inner && y >= invite.y && y < invite.y + CONTROL_HEIGHT)
            return tr(COMMON + "paste_clipboard");
        return super.tooltip(x, y);
    }
}

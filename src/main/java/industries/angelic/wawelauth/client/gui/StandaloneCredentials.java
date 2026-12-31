package industries.angelic.wawelauth.client.gui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;

import org.lwjgl.input.Keyboard;

import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.PasswordChange;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

final class StandaloneCredentials extends VanillaFormScreen {

    private static final String PREFIX = "wawelauth.gui.credentials.";
    private static final int CLOSE = 0, CHANGE = 1, DELETE = 2, FACTORS = 3, CONFIRM = 4;
    private final ClientAccount account;
    private final AccountActions actions;
    private final Runnable back;
    private final List<VanillaSecretField> fields = new ArrayList<>();
    private VanillaSecretField current, next, confirmation, proof;
    private boolean deleting, busy;
    private String detail;

    static void open(ClientAccount account, AccountActions actions, Runnable back) {
        if (!actions.canManageCredentials()) return;
        if (!actions.canChangePassword() && !actions.canDeleteAccount()) {
            Minecraft.getMinecraft()
                .displayGuiScreen(
                    new FactorScreen(
                        account,
                        WawelClient.instance()
                            .getAccountManager()
                            .factors(account),
                        back));
            return;
        }
        Minecraft.getMinecraft()
            .displayGuiScreen(new StandaloneCredentials(account, actions, back));
    }

    private StandaloneCredentials(ClientAccount account, AccountActions actions, Runnable back) {
        super(account.getProviderName());
        this.account = account;
        this.actions = actions;
        this.back = back;
    }

    private VanillaSecretField field(String key) {
        VanillaSecretField field = new VanillaSecretField(fontRendererObj, GuiText.tr(key));
        fields.add(field);
        return field;
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        if (fields.isEmpty()) {
            current = field(PREFIX + "current_password");
            if (actions.canChangePassword()) {
                next = field(PREFIX + "new_password");
                confirmation = field(PREFIX + "confirm_new_password");
            }
            if (actions.canManageFactors()) proof = field("wawelauth.gui.factor.optional");
            current.setFocused(true);
        }
        arrange();
    }

    @Override
    void arrange() {
        String name = account.getProfileName();
        detail = GuiText.tr(PREFIX + "selected", name, ProviderDisplayName.displayName(account.getProviderName()));
        int caption = smallHeight(detail, 260);
        form(
            GuiText.tr("wawelauth.gui.account_manager.credentials"),
            260,
            caption + fields.size() * STEP - GAP,
            2,
            true);
        for (int i = 0; i < fields.size(); ++i) fields.get(i)
            .place(left, bodyY + caption + STEP * i, formWidth);
        int count = actions.canChangePassword() && actions.canDeleteAccount() ? 2 : 1;
        if (actions.canChangePassword()) action(CHANGE, 0, count, 0, PREFIX + "change_password", ButtonStyle.PRIMARY);
        if (actions.canDeleteAccount())
            action(DELETE, count - 1, count, 0, PREFIX + "delete_account", ButtonStyle.DANGER);
        if (actions.canManageFactors()) action(FACTORS, 0, 2, 1, "wawelauth.gui.factor.title", ButtonStyle.NORMAL);
        int bottom = actions.canManageFactors() ? 2 : 1;
        action(CLOSE, bottom - 1, bottom, 1, "wawelauth.gui.common.close", ButtonStyle.NORMAL);
        if (deleting) {
            int y = bodyY;
            String selected = detail;
            detail = GuiText.tr(PREFIX + "delete_warning");
            confirmation(GuiText.tr(PREFIX + "delete_title", name), 260, detail, () -> {
                smallText(selected, y - 4.5f);
                for (VanillaSecretField field : fields) field.draw(-1, -1);
            });
            action(CLOSE, 0, 2, 0, "wawelauth.gui.common.cancel", ButtonStyle.NORMAL);
            action(CONFIRM, 1, 2, 0, "wawelauth.gui.common.delete", ButtonStyle.DANGER);
        }
    }

    @Override
    public void updateScreen() {
        if (!deleting && !busy) fields.forEach(VanillaSecretField::updateCursorCounter);
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        background();
        smallText(detail, deleting ? bodyY + 1.5f : bodyY - 4.5f);
        if (!deleting) for (VanillaSecretField field : fields) field.draw(x, y);
        for (Object button : buttonList) ((GuiButton) button).enabled = !busy;
        super.drawScreen(x, y, ticks);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (busy) return;
        if (!deleting) for (VanillaSecretField field : fields) field.mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (busy) return;
        if (key == Keyboard.KEY_ESCAPE) close();
        else if (!deleting) {
            for (int i = 0; i < fields.size(); ++i) {
                VanillaSecretField field = fields.get(i);
                if (!field.isFocused()) continue;
                if (key == Keyboard.KEY_TAB) {
                    field.setFocused(false);
                    fields.get(Math.floorMod(i + (isShiftKeyDown() ? -1 : 1), fields.size()))
                        .setFocused(true);
                } else field.textboxKeyTyped(character, key);
                return;
            }
        }
    }

    private void close() {
        if (!deleting) back.run();
        else {
            deleting = false;
            text("", Tone.PROGRESS);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (busy || !button.enabled) return;
        for (VanillaSecretField field : fields) field.reveal(false);
        var manager = WawelClient.instance()
            .getAccountManager();
        switch (button.id) {
            case CLOSE -> close();
            case FACTORS -> mc.displayGuiScreen(new FactorScreen(account, manager.factors(account), back));
            case DELETE -> {
                if (current.value()
                    .isEmpty()) message(PREFIX + "error.delete_requires_password", Tone.ERROR);
                else {
                    deleting = true;
                    text("", Tone.PROGRESS);
                }
            }
            case CHANGE, CONFIRM -> {
                boolean remove = button.id == CONFIRM;
                if (!remove) {
                    String error = PasswordChange.error(current.value(), next.value(), confirmation.value());
                    if (error != null) {
                        message(error, Tone.ERROR);
                        return;
                    }
                }
                busy = true;
                message(PREFIX + (remove ? "status.deleting" : "status.updating"), Tone.PROGRESS);
                String code = proof == null ? "" : proof.value();
                if (proof != null) proof.clear();
                var result = remove ? manager.deleteWawelAuthAccount(account.getId(), current.value(), code)
                    : manager.changePassword(account.getId(), current.value(), next.value(), code);
                result.whenComplete((ignored, error) -> mc.func_152344_a(() -> {
                    if (remove && error == null) ServerBindingPersistence.clearMissingAccountBindings(manager);
                    if (mc.currentScreen != this) return;
                    busy = deleting = false;
                    if (error != null) {
                        Throwable cause = error.getCause() == null ? error : error.getCause();
                        text(
                            cause.getMessage() == null ? cause.getClass()
                                .getSimpleName() : cause.getMessage(),
                            Tone.ERROR);
                    } else if (remove) back.run();
                    else {
                        fields.forEach(VanillaSecretField::clear);
                        message(PREFIX + "status.changed", Tone.SUCCESS);
                    }
                }));
            }
        }
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        fields.forEach(VanillaSecretField::clear);
    }
}

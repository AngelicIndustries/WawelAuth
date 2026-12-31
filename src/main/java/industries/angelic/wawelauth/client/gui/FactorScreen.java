package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiButton;

import org.lwjgl.input.Keyboard;

import com.google.zxing.common.BitMatrix;

import industries.angelic.wawelauth.client.ClipboardHelper;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.wawelclient.FactorClient;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;

/** One opening, including resizes. Only an explicit copy click exports enrollment material. */
final class FactorScreen extends VanillaFormScreen {

    private enum Stage {
        CHECK,
        OFF,
        ON,
        VERIFY,
        RECOVERY,
        REMOVED
    }

    private static final int CODE_ROW = LINE + 2;
    private final FactorClient service;
    private final String profile;
    private final Runnable back;
    private Stage stage = Stage.CHECK;
    private VanillaSecretField password, code;
    private GuiButton submit, close, copy;
    private int copyFeedbackTicks, contentY, qrSize;
    private String explanation;
    private boolean busy, closed;
    private String key;
    private BitMatrix qr;
    private String[] recovery;

    FactorScreen(ClientAccount account, FactorClient service, Runnable back) {
        super(account.getProviderName());
        this.back = back;
        this.profile = account.getProfileName();
        this.service = service;
    }

    private static String label(String suffix) {
        return GuiText.tr("wawelauth.gui.factor." + suffix);
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        if (password == null) {
            password = new VanillaSecretField(
                fontRendererObj,
                GuiText.tr("wawelauth.gui.credentials.current_password"));
            code = new VanillaSecretField(fontRendererObj);
            run(service.enabled(), on -> show(on ? Stage.ON : Stage.OFF));
        }
        arrange();
    }

    @Override
    void arrange() {
        explanation = switch (stage) {
            case CHECK -> "";
            case OFF -> label("off");
            case ON -> label("on");
            case VERIFY -> label("scan");
            case RECOVERY -> label("recovery");
            case REMOVED -> label("removed");
        };
        int header = explanation.isEmpty() ? 0 : textHeight(explanation);
        int body = header + switch (stage) {
            case CHECK, REMOVED -> 0;
            case OFF -> STEP;
            case ON -> STEP * 2;
            case VERIFY -> GAP + LINE + STEP;
            case RECOVERY -> GAP + recovery.length * CODE_ROW;
        };
        qrSize = 0;
        if (stage == Stage.VERIFY && qr != null) {
            // Keep whole QR modules, even at the smallest GUI scale. Always show the manual key.
            int room = Math.min(112, maxBodyHeight(label("title"), 1) - body - GAP);
            if (room >= qr.getWidth()) {
                qrSize = room / qr.getWidth() * qr.getWidth();
                body += qrSize + GAP;
            }
        }
        popup(label("title"), profile + " @ " + service.issuer(), body, 1);
        contentY = bodyY + header + GAP;
        submit = close = copy = null;
        if (stage == Stage.RECOVERY) {
            copy = action(2, 0, 2, 0, "wawelauth.gui.factor.copy_codes", ButtonStyle.NORMAL);
            submit = action(0, 1, 2, 0, "wawelauth.gui.factor.save", ButtonStyle.PRIMARY);
        } else {
            int count = usesPassword() || usesCode() ? 2 : 1;
            close = action(1, 0, count, 0, "wawelauth.gui.common.close", ButtonStyle.NORMAL);
            if (usesPassword()) {
                password.place(left, contentY, formWidth);
                if (stage == Stage.ON) {
                    code.hint(label("code"));
                    code.place(left, contentY + STEP, formWidth);
                    submit = action(0, 1, 2, 0, "wawelauth.gui.factor.disable", ButtonStyle.DANGER);
                } else submit = action(0, 1, 2, 0, "wawelauth.gui.factor.enable", ButtonStyle.PRIMARY);
            } else if (stage == Stage.VERIFY) {
                int half = (formWidth - GAP) / 2;
                int y = keyY() + LINE + GAP;
                code.hint(GuiText.tr("wawelauth.gui.plugin_login.code"));
                code.place(left, y, half);
                copy = button(2, left + half + GAP, y, formWidth - half - GAP, label("copy_key"));
                submit = action(0, 1, 2, 0, "wawelauth.gui.factor.confirm", ButtonStyle.PRIMARY);
            }
        }
        buttons();
    }

    private int keyY() {
        return qrSize == 0 ? contentY : contentY + qrSize + GAP;
    }

    private void buttons() {
        if (submit != null) submit.enabled = !busy && (!usesPassword() || !password.value()
            .isEmpty())
            && (!usesCode() || !code.value()
                .trim()
                .isEmpty());
        if (close != null) close.enabled = !busy || stage == Stage.CHECK;
        if (copy != null) {
            copy.enabled = !busy;
            if (copyFeedbackTicks == 0) copy.displayString = label(stage == Stage.VERIFY ? "copy_key" : "copy_codes");
        }
    }

    private boolean usesPassword() {
        return stage == Stage.OFF || stage == Stage.ON;
    }

    private boolean usesCode() {
        return stage == Stage.ON || stage == Stage.VERIFY;
    }

    private void show(Stage next) {
        stage = next;
        copyFeedbackTicks = 0;
        password.setFocused(usesPassword());
        code.setFocused(stage == Stage.VERIFY);
        code.setMaxStringLength(stage == Stage.VERIFY ? 6 : 22);
        arrange();
    }

    private <T> void run(CompletableFuture<T> future, Consumer<T> success) {
        busy = true;
        password.clear();
        code.clear();
        text(label("wait"), Tone.PROGRESS);
        future.whenComplete((value, error) -> mc.func_152344_a(() -> {
            if (closed) return;
            busy = false;
            text("", Tone.PROGRESS);
            if (error == null) success.accept(value);
            else text(error.getMessage(), Tone.ERROR);
        }));
    }

    private void setup(FactorClient.Setup setup) {
        key = setup.key;
        try {
            qr = AuthenticatorQr.create(service.issuer(), setup.username, key);
        } catch (java.io.UnsupportedEncodingException | com.google.zxing.WriterException ignored) {
            // Long issuer names can exceed QR capacity. The manual key is always available.
        }
        show(Stage.VERIFY);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (closed || !button.visible || !button.enabled || (busy && stage != Stage.CHECK)) return;
        if (button == copy) {
            boolean copied = ClipboardHelper
                .tryCopyToClipboard(stage == Stage.VERIFY ? key : String.join("\n", recovery));
            copy.displayString = copied ? GuiText.tr("wawelauth.gui.common.copied") : label("copy_failed");
            copyFeedbackTicks = 40;
            if (stage == Stage.VERIFY) code.setFocused(true);
        } else if (button == close || (button == submit && stage == Stage.RECOVERY)) {
            back.run();
        } else if (stage == Stage.OFF) run(service.enroll(password.value()), this::setup);
        else if (stage == Stage.ON)
            run(service.disable(password.value(), code.value()), ignored -> show(Stage.REMOVED));
        else if (stage == Stage.VERIFY) run(service.confirm(code.value()), codes -> {
            qr = null;
            key = null;
            recovery = codes;
            show(Stage.RECOVERY);
        });
    }

    @Override
    protected void keyTyped(char character, int keyCode) {
        buttons();
        if (keyCode == Keyboard.KEY_ESCAPE && close != null && close.enabled) actionPerformed(close);
        else if (busy || stage == Stage.RECOVERY) return;
        else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            if (submit != null && submit.enabled) actionPerformed(submit);
        } else if (keyCode == Keyboard.KEY_TAB && stage == Stage.ON) {
            code.setFocused(password.isFocused());
            password.setFocused(!code.isFocused());
        } else if (usesPassword() && password.isFocused()) password.textboxKeyTyped(character, keyCode);
        else if (usesCode()) code.textboxKeyTyped(character, keyCode);
    }

    @Override
    protected void mouseClicked(int x, int y, int mouseButton) {
        buttons();
        if (!busy) {
            if (usesPassword()) password.mouseClicked(x, y, mouseButton);
            if (usesCode()) code.mouseClicked(x, y, mouseButton);
        }
        super.mouseClicked(x, y, mouseButton);
    }

    @Override
    public void updateScreen() {
        if (copyFeedbackTicks > 0) copyFeedbackTicks--;
        password.updateCursorCounter();
        code.updateCursorCounter();
    }

    private void centered(String text, int y) {
        int x = (width - fontRendererObj.getStringWidth(text)) / 2;
        fontRendererObj.drawString(text, x, y, PopupFrame.TEXT_PRIMARY);
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        background();
        if (!explanation.isEmpty()) paragraph(explanation, bodyY, PopupFrame.TEXT_PRIMARY);
        if (usesPassword()) password.draw(x, y);
        if (usesCode()) code.draw(x, y);
        if (stage == Stage.VERIFY) {
            if (qrSize > 0) AuthenticatorQr.drawQr(qr, width / 2, contentY + qrSize / 2, qrSize);
            centered(key, keyY());
        } else if (stage == Stage.RECOVERY) {
            for (int i = 0; i < recovery.length; i++) centered(recovery[i], contentY + i * CODE_ROW);
        }
        buttons();
        super.drawScreen(x, y, ticks);
    }

    @Override
    public void onGuiClosed() {
        closed = true;
        Keyboard.enableRepeatEvents(false);
        password.clear();
        code.clear();
        qr = null;
        key = null;
        if (recovery != null) Arrays.fill(recovery, null);
        recovery = null;
        service.close();
    }
}

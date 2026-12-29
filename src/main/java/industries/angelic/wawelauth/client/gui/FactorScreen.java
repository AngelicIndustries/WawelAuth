package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiButton;

import org.lwjgl.input.Keyboard;

import com.google.zxing.common.BitMatrix;

import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.ClipboardHelper;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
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

    private final FactorClient service;
    private final String profile;
    private final Runnable back;
    private Stage stage = Stage.CHECK;
    private VanillaSecretField password, code;
    private GuiButton submit, close, copy;
    private int copyFeedbackTicks;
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
        layout(230);
        if (password == null) {
            Keyboard.enableRepeatEvents(true);
            password = new VanillaSecretField(fontRendererObj);
            code = new VanillaSecretField(fontRendererObj);
            code.setMaxStringLength(22);
            run(service.enabled(), on -> show(on ? Stage.ON : Stage.OFF));
        }
        position(password, top + 91, formWidth);
        int half = formWidth / 2 - 3;
        int right = left + half + 6;
        submit = button(0, left, top + 207, half, "");
        close = button(1, right, top + 207, half, GuiText.tr("wawelauth.gui.common.close"));
        copy = button(2, right, top + 151, half, "");
        positionCode();
        buttons();
    }

    private void positionCode() {
        copyFeedbackTicks = 0;
        position(code, top + 151, stage == Stage.VERIFY ? copy.width : formWidth);
        copy.yPosition = stage == Stage.RECOVERY ? close.yPosition : code.yPosition;
    }

    private void buttons() {
        submit.visible = stage != Stage.CHECK && stage != Stage.REMOVED;
        submit.displayString = label(
            stage == Stage.RECOVERY ? "save"
                : stage == Stage.ON ? "disable" : stage == Stage.VERIFY ? "confirm" : "enable");
        submit.enabled = !busy && (stage == Stage.RECOVERY || ((!usesPassword() || !password.value()
            .isEmpty()) && (!usesCode()
                || !code.value()
                    .trim()
                    .isEmpty())));
        close.visible = stage != Stage.RECOVERY;
        close.enabled = !busy || stage == Stage.CHECK;
        copy.visible = stage == Stage.VERIFY || stage == Stage.RECOVERY;
        copy.enabled = !busy;
        if (copy.visible && copyFeedbackTicks == 0)
            copy.displayString = label(stage == Stage.RECOVERY ? "copy_codes" : "copy_key");
    }

    private boolean usesPassword() {
        return stage == Stage.OFF || stage == Stage.ON;
    }

    private boolean usesCode() {
        return stage == Stage.ON || stage == Stage.VERIFY;
    }

    private void show(Stage next) {
        stage = next;
        positionCode();
        password.setFocused(usesPassword());
        code.setFocused(stage == Stage.VERIFY);
        code.setMaxStringLength(stage == Stage.VERIFY ? 6 : 22);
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
        show(Stage.VERIFY);
        try {
            qr = AuthenticatorQr.create(service.issuer(), setup.username, key);
        } catch (java.io.UnsupportedEncodingException | com.google.zxing.WriterException ignored) {
            // Long issuer names can exceed QR capacity. The manual key is always available.
        }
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
        if (keyCode == Keyboard.KEY_ESCAPE && close.visible && close.enabled) actionPerformed(close);
        else if (busy || stage == Stage.RECOVERY) return;
        else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            if (submit.enabled && submit.visible) actionPerformed(submit);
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

    private void line(String text, int y, int color) {
        drawCenteredString(fontRendererObj, GuiText.ellipsizeToPixelWidth(text, width - 8), width / 2, top + y, color);
    }

    private void drawQr() {
        if (qr == null || qr.getWidth() > 96) return;
        int n = qr.getWidth(), scale = 96 / n;
        int x0 = (width - n * scale) / 2, y0 = top + 31 + (96 - n * scale) / 2;
        drawRect(x0, y0, x0 + n * scale, y0 + n * scale, 0xffffffff);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            if (!qr.get(x, y)) continue;
            int start = x;
            while (x + 1 < n && qr.get(x + 1, y)) x++;
            drawRect(x0 + start * scale, y0 + y * scale, x0 + (x + 1) * scale, y0 + (y + 1) * scale, 0xff000000);
        }
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        heading("wawelauth.gui.factor.title");
        line(profile + " @ " + service.issuer(), 11, 0xaaaaaa);
        if (usesPassword()) {
            fontRendererObj
                .drawSplitString(label(stage == Stage.ON ? "on" : "off"), left, top + 35, formWidth, 0xffffff);
            line(GuiText.tr("wawelauth.gui.credentials.current_password"), 78, 0xaaaaaa);
            password.drawTextBox();
            if (usesCode()) line(label("code"), 137, 0xaaaaaa);
        } else if (stage == Stage.VERIFY) {
            line(label("scan"), 21, 0xffffff);
            drawQr();
            line(key, 133, 0xffffff);
        } else if (stage == Stage.RECOVERY) {
            fontRendererObj.drawSplitString(label("recovery"), left, top + 32, formWidth, 0xFFFFFF);
            for (int i = 0; i < recovery.length; i++) line(recovery[i], 78 + i * 14, 0xffffff);
        } else if (stage == Stage.REMOVED) line(label("removed"), 84, 0xffffff);
        if (usesCode()) code.drawTextBox();
        buttons();
        super.drawScreen(x, y, ticks);
        drawStatus(180, 2, false, x, y);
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

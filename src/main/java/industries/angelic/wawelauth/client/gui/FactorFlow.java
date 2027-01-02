package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.PopupPalette.CONTROL_HEIGHT;
import static industries.angelic.wawelauth.client.gui.PopupPalette.FORM_GAP;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.google.zxing.common.BitMatrix;

import industries.angelic.wawelauth.wawelclient.FactorClient;

/** One opening of the two-step settings. Only tick advances the form on the client thread. */
public final class FactorFlow {

    public enum Stage {

        CHECK("", null),
        OFF("off", "enable"),
        MANAGE("remaining", null),
        REPLACE("replace_info", "continue"),
        REGENERATE("regenerate_info", "regenerate_short"),
        ON("on", "disable"),
        VERIFY("scan", "confirm"),
        RECOVERY("recovery", null),
        REMOVED("removed", null);

        public final String explanation, action;

        Stage(String explanation, String action) {
            this.explanation = explanation;
            this.action = action;
        }
    }

    public static final int LINE_HEIGHT = 11;
    public static final int CODE_ROW = LINE_HEIGHT + 2;
    public static final int STEP = FORM_GAP + CONTROL_HEIGHT;

    private final FactorClient service;
    private Stage stage = Stage.CHECK;
    private CompletableFuture<Runnable> pending;
    private boolean closed;
    private String error = "";
    private String key;
    private BitMatrix qr;
    private String[] recovery;

    public FactorFlow(FactorClient service) {
        this.service = service;
    }

    /** Start the status request when the form first attaches to its screen. */
    public void open() {
        if (closed || stage != Stage.CHECK || busy() || !error.isEmpty()) return;
        run(service::enabled, enabled -> {
            if (!enabled) stage = Stage.OFF;
            else stage = service.remaining() < 0 ? Stage.ON : Stage.MANAGE;
        });
    }

    public int remaining() {
        return service.remaining();
    }

    public void choose(Stage action) {
        if (closed || busy() || stage != Stage.MANAGE) return;
        if (action == Stage.REPLACE || action == Stage.REGENERATE || action == Stage.ON) stage = action;
    }

    public String issuer() {
        return service.issuer();
    }

    public Stage stage() {
        return stage;
    }

    public String error() {
        return error;
    }

    public boolean busy() {
        return pending != null;
    }

    public boolean canClose() {
        return !closed && stage != Stage.RECOVERY && (!busy() || stage == Stage.CHECK);
    }

    public boolean usesPassword() {
        return stage == Stage.OFF || stage == Stage.ON || stage == Stage.REPLACE || stage == Stage.REGENERATE;
    }

    public boolean usesCode() {
        return stage == Stage.ON || stage == Stage.VERIFY
            || stage == Stage.REGENERATE
            || stage == Stage.REPLACE && !service.recentRecovery();
    }

    public boolean canSubmit(String password, String code) {
        return !closed && !busy()
            && (usesPassword() || usesCode())
            && (!usesPassword() || !password.isEmpty())
            && (!usesCode() || !code.trim()
                .isEmpty());
    }

    public void submit(String password, String code) {
        if (!canSubmit(password, code)) return;
        if (stage == Stage.OFF) run(() -> service.enroll(password), this::setup);
        else if (stage == Stage.ON) run(() -> service.disable(password, code), ignored -> stage = Stage.REMOVED);
        else if (stage == Stage.REPLACE) run(() -> service.replace(password, usesCode() ? code : null), this::setup);
        else if (stage == Stage.REGENERATE) run(() -> service.regenerate(password, code), this::showCodes);
        else run(() -> service.confirm(code), this::showCodes);
    }

    private void showCodes(String[] codes) {
        qr = null;
        key = null;
        recovery = codes;
        stage = Stage.RECOVERY;
    }

    private <T> void run(Supplier<CompletableFuture<T>> request, Consumer<T> success) {
        error = "";
        try {
            pending = request.get()
                .thenApply(value -> () -> success.accept(value));
        } catch (RuntimeException failure) {
            failed(failure);
        }
    }

    private void failed(Throwable failure) {
        if (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
        error = failure.getMessage() == null ? failure.getClass()
            .getSimpleName() : failure.getMessage();
    }

    public boolean tick() {
        if (pending == null || !pending.isDone()) return false;
        CompletableFuture<Runnable> result = pending;
        pending = null;
        try {
            result.join()
                .run();
        } catch (CompletionException failure) {
            failed(failure);
        }
        return true;
    }

    private void setup(FactorClient.Setup setup) {
        key = setup.key;
        try {
            qr = AuthenticatorQr.create(issuer(), setup.username, key);
        } catch (java.io.UnsupportedEncodingException | com.google.zxing.WriterException ignored) {
            // Long issuer names can exceed QR capacity. The manual key is always available.
        }
        stage = Stage.VERIFY;
    }

    /** Height below the explanatory text, excluding the optional QR and the footer. */
    public int fieldHeight() {
        switch (stage) {
            case MANAGE:
                return 2 * STEP;
            case REGENERATE:
            case REPLACE:
            case OFF:
            case ON:
                return usesCode() ? 2 * STEP : STEP;
            case VERIFY:
                return FORM_GAP + LINE_HEIGHT + STEP;
            case RECOVERY:
                return FORM_GAP + codeCount() * CODE_ROW;
            default:
                return 0;
        }
    }

    /** Draw whole QR modules, or keep the manual key alone at small resolutions. */
    public int qrSize(int room) {
        if (qr == null || room < qr.getWidth()) return 0;
        return Math.min(room, 112) / qr.getWidth() * qr.getWidth();
    }

    public void drawQr(GuiFill fill, int centerX, int centerY, int size) {
        AuthenticatorQr.drawQr(fill, qr, centerX, centerY, size);
    }

    public String key() {
        return key;
    }

    public int codeCount() {
        return recovery == null ? 0 : recovery.length;
    }

    public String recoveryCode(int index) {
        return recovery[index];
    }

    /** Only call on an explicit copy action. */
    public String copyValue() {
        if (closed || busy()) return null;
        if (stage == Stage.VERIFY) return key;
        return stage == Stage.RECOVERY ? String.join("\n", recovery) : null;
    }

    public void close() {
        if (closed) return;
        closed = true;
        pending = null;
        qr = null;
        key = null;
        if (recovery != null) Arrays.fill(recovery, null);
        recovery = null;
        service.close();
    }
}

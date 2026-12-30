package industries.angelic.wawelauth.client.auth;

import java.util.Arrays;
import java.util.regex.Pattern;

/** One explicitly opened LimboAuth dialog. The plugin activates 2FA before sending the setup material. */
public final class LimboAuthSetup {

    public enum Action {

        ENABLE("/2fa enable"),
        DISABLE("/2fa disable"),
        LOGOUT("/destroysession");

        private final String command;

        Action(String command) {
            this.command = command;
        }

        public boolean requiresInput() {
            return this == ENABLE || this == DISABLE;
        }

        public String error(String value) {
            if (!requiresInput()) return null;
            if (this == DISABLE) return PluginAction.CODE.error(value, "");
            if (command.length() + 1 + value.length() > 100) return "wawelauth.gui.plugin_login.long";
            return PluginAction.LOGIN.error(value, "");
        }

        public String message(String value) {
            if (error(value) != null) throw new IllegalArgumentException("Invalid LimboAuth input");
            return requiresInput() ? command + " " + value : command;
        }
    }

    private static final String PREFIX = "LimboAuth >> ";
    private static final String KEY = "Your 2FA token (Click to copy): ";
    private static final String CODES = "Your recovery codes (Click to copy): ";
    private static final Pattern TOKEN = Pattern.compile("[A-Z2-7]{32}");
    private static final Pattern CODE = Pattern.compile("[a-z0-9]{4}(?:-[a-z0-9]{4}){3}");
    private Action pending;
    private long deadline;
    private boolean enabled;
    private String key;
    private String[] recovery;
    private String result;

    public void submitted(Action action, long now) {
        clear();
        pending = action;
        deadline = now + 10000;
    }

    public boolean waiting() {
        return pending != null;
    }

    public String key() {
        return key;
    }

    public String[] recovery() {
        return recovery;
    }

    public String result() {
        return result;
    }

    public void expire(long now) {
        if (waiting() && now >= deadline) {
            pending = null;
            if (key == null) result = enabled ? "incomplete" : "timeout";
        }
    }

    /** Consume only a stock reply for the outstanding action. Never follow the server's QR URL. */
    public boolean receive(String text, long now) {
        expire(now);
        if (!waiting() || text == null || text.length() > 1500 || !text.startsWith(PREFIX)) return false;
        String body = text.substring(PREFIX.length());
        if (enabled) {
            if (body.equals("Click here to open 2FA QR code in browser.")) return true;
            if (key == null && body.startsWith(KEY)) {
                String value = body.substring(KEY.length());
                if (!TOKEN.matcher(value)
                    .matches()) return false;
                key = value;
                return true;
            }
            if (key != null && body.startsWith(CODES)) {
                String[] codes = body.substring(CODES.length())
                    .split(", ?", -1);
                if (codes.length > 64) return false;
                for (String code : codes) if (!CODE.matcher(code)
                    .matches()) return false;
                recovery = codes;
                pending = null;
                return true;
            }
            return false;
        }
        switch (body) {
            case "Please wait before next usage!":
                return finish("wait_retry");
            case "An internal error has occurred!":
            case "You are not registered or your account is PREMIUM!":
                return finish("unavailable");
            case "Password is wrong!":
                return pending == Action.ENABLE && finish("wrong_password");
            case "2FA is already enabled. Disable it using /2fa disable <key>.":
                return pending == Action.ENABLE && finish("already");
            case "Successfully enabled 2FA!":
                if (pending != Action.ENABLE) return false;
                enabled = true;
                return true;
            case "Wrong 2FA key!":
                return pending == Action.DISABLE && finish("wrong_code");
            case "Successfully disabled 2FA!":
                return pending == Action.DISABLE && finish("disabled");
            case "Your session is now destroyed, you'll need to log in again after reconnecting.":
                // LimboAuth drops the remembered session but leaves the live player connected.
                return pending == Action.LOGOUT && finish("logged_out");
            default:
                return false;
        }
    }

    private boolean finish(String message) {
        pending = null;
        result = message;
        return true;
    }

    public void clear() {
        pending = null;
        result = null;
        enabled = false;
        key = null;
        if (recovery != null) Arrays.fill(recovery, null);
        recovery = null;
    }
}

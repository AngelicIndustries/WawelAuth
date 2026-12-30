package industries.angelic.wawelauth.client.auth;

import java.util.regex.Pattern;

import industries.angelic.wawelauth.client.auth.LoginPlugin.Notice;

/** Stock English LimboAuth 1.1.14 chat. Only the remaining attempt count varies. */
final class LimboAuthMessages {

    private static final String CODE = "LimboAuth >> Please, enter your 2FA key using /2fa <key>";
    private static final Pattern LOGIN = Pattern
        .compile("LimboAuth >> Please, login using /login <password>, you have [1-9][0-9]* attempts\\.");
    private static final Pattern WRONG_PASSWORD = Pattern
        .compile("LimboAuth >> You've entered the wrong password, you have [1-9][0-9]* attempts left\\.");

    private LimboAuthMessages() {}

    static Notice match(String text) {
        switch (text) {
            case "LimboAuth >> Please, register using /register <password> <repeat password>":
                return Notice.REGISTER;
            case CODE:
                return Notice.CODE;
            case "LimboAuth >> Successfully registered!":
                return Notice.REGISTERED;
            case "LimboAuth >> Successfully logged in!":
                return Notice.SIGNED_IN;
            default:
                return LOGIN.matcher(text)
                    .matches() ? Notice.LOGIN : null;
        }
    }

    static String rejection(PluginAction action, String text) {
        if (text.equals("LimboAuth >> Please wait before next usage!")) return "wawelauth.gui.plugin_login.wait_retry";
        if (action == PluginAction.CODE) {
            // LimboAuth repeats the challenge after a rejected code.
            return CODE.equals(text) || text.equals("LimboAuth >> Wrong 2FA key!")
                ? "wawelauth.gui.plugin_login.wrong_code"
                : null;
        }
        if (action == PluginAction.LOGIN) return WRONG_PASSWORD.matcher(text)
            .matches() ? "wawelauth.gui.plugin_login.wrong_password" : null;
        switch (text) {
            case "LimboAuth >> The entered passwords differ from each other!":
                return "wawelauth.gui.plugin_login.mismatch";
            case "LimboAuth >> You entered a too short password, use a different one!":
            case "LimboAuth >> You entered a too long password, use a different one!":
                return "wawelauth.gui.plugin_login.password_length";
            case "LimboAuth >> Your password is unsafe, use a different one!":
                return "wawelauth.gui.plugin_login.password_unsafe";
            default:
                return null;
        }
    }
}

package industries.angelic.wawelauth.client.auth;

/** Exact stock AuthMe rejections for a locally submitted command. Only local UI strings are displayed. */
final class AuthMeRejection {

    private AuthMeRejection() {}

    static String match(PluginAction submitted, String text) {
        if (submitted == PluginAction.CODE) {
            switch (text) {
                case "Invalid code!":
                case "Code secret invalide !":
                case "Ungültiger Code!":
                case "Wpisany kod jest nieprawidłowy, spróbuj jeszcze raz.":
                case "[玩家系统] 无效的验证码":
                    return "wawelauth.gui.plugin_login.wrong_code";
                default:
                    return null;
            }
        }
        if (submitted == PluginAction.LOGIN) {
            switch (text) {
                case "Wrong password!":
                case "Mauvais mot de passe !":
                case "Falsches Passwort":
                case "Niepoprawne hasło.":
                case "[玩家系统] 错误的密码":
                    return "wawelauth.gui.plugin_login.wrong_password";
                case "This user isn't registered!":
                case "Utilisateur non-inscrit.":
                case "Benutzername nicht registriert!":
                case "Gracz nie jest zarejestrowany.":
                case "[玩家系统] 此用户名还未注册过":
                    return "wawelauth.gui.plugin_login.not_registered";
            }
        }
        if (submitted != PluginAction.REGISTER) return null;
        switch (text) {
            case "Your password is too short or too long! Please try with another one!":
            case "Votre mot de passe est trop court ou trop long !":
            case "Dein Passwort ist zu kurz oder zu lang!":
            case "Twoje hasło jest za krótkie lub za długie! Spróbuj ponownie...":
            case "[玩家系统] &你的密码没有达到要求！":
            case "[玩家系统] 你的密码没有达到要求！":
                return "wawelauth.gui.plugin_login.password_length";
            case "You can't use your name as password, please choose another one...":
            case "Vous ne pouvez pas utiliser votre pseudo comme mot de passe.":
            case "Du kannst deinen Namen nicht als Passwort verwenden!":
            case "Nie możesz używać nicku jako hasła, wybierz inne...":
            case "[玩家系统] 你不能使用你的名字作为密码。 ":
            case "[玩家系统] 你不能使用你的名字作为密码。":
                return "wawelauth.gui.plugin_login.password_name";
            case "The chosen password isn't safe, please choose another one...":
            case "Ce mot de passe n'est pas accepté, choisissez-en un autre.":
            case "Passwort unsicher! Bitte wähle ein anderes.":
            case "Twoje hasło nie jest bezpieczne, wybierz inne...":
            case "[玩家系统] 你不能使用安全性过低的密码。 ":
            case "[玩家系统] 你不能使用安全性过低的密码。":
                return "wawelauth.gui.plugin_login.password_unsafe";
            case "Passwords didn't match, check them again!":
            case "Le mot de passe de confirmation ne correspond pas.":
            case "Passwörter stimmen nicht überein!":
            case "Hasło niepoprawne!":
            case "[玩家系统] 密码不相同":
                return "wawelauth.gui.plugin_login.mismatch";
            case "You already have registered this username!":
            case "Utilisateur déjà inscrit.":
            case "Dieser Benutzername ist schon vergeben":
            case "Gracz już jest zarejestrowany.":
            case "[玩家系统] 此用户已经在此服务器注册过":
                return "wawelauth.gui.plugin_login.already_registered";
            case "In-game registration is disabled!":
            case "L'inscription est désactivé.":
            case "Registrierungen sind deaktiviert":
            case "Rejestracja jest wyłączona.":
            case "[玩家系统] 目前服务器暂时禁止注册，请到服务器论坛以得到更多资讯":
                return "wawelauth.gui.plugin_login.disabled";
            default:
                return null;
        }
    }
}

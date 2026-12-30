package industries.angelic.wawelauth.client.auth;

import industries.angelic.wawelauth.client.auth.LoginPlugin.Notice;

/** Stock messages after Minecraft formatting is removed, independent of the client locale. */
final class AuthMeMessages {

    private AuthMeMessages() {}

    static Notice match(String text) {
        switch (text) {
            case "Successfully registered!":
            case "Inscription effectué !":
            case "[玩家系统] 已成功注册！":
            case "Pomyślnie zarejestrowany!":
            case "Erfolgreich registriert!":
                return Notice.REGISTERED;
            case "Logged-in due to Session Reconnection.":
            case "Vous avez été automatiquement connecté !":
            case "[玩家系统] 欢迎回来，已帮你自动登录到此服务器":
            case "Zalogowano automatycznie z powodu sesji logowania.":
                return Notice.RESTORED;
            case "Successful login!":
            case "You're already logged in!":
            case "Vous êtes déjà connecté.":
            case "Bereits eingeloggt!":
            case "Jesteś już zalogowany!":
            case "[玩家系统] 你已经登陆过了！":
            case "Connexion effectuée !":
            case "[玩家系统] 已成功登录！":
            case "Hasło zaakceptowane!":
            case "Erfolgreich eingeloggt!":
                return Notice.SIGNED_IN;
            case "Logged out successfully!":
            case "Vous avez été déconnecté !":
            case "[玩家系统] 已成功登出！":
            case "Pomyślnie wylogowany":
            case "Erfolgreich ausgeloggt":
            case "You're not logged in!":
            case "Utilisateur non connecté !":
            case "Nicht eingeloggt!":
            case "Nie jesteś zalogowany!":
            case "[玩家系统] 你还未登录！":
                return Notice.SIGNED_OUT;
            case "Please, register to the server with the command: /register <password> <ConfirmPassword>":
            case "Pour vous inscrire, utilisez \"/register <MotDePasse> <ConfirmerMotDePasse>\"":
            case "[玩家系统] 请输入“/register <密码> <再输入一次以确定密码>”以注册":
            case "Proszę się zarejestrować przy użyciu /register <hasło> <powtórz_hasło>":
            case "Bitte registriere dich mit \"/register <passwort> <passwortBestätigen>\"":
                return Notice.REGISTER;
            case "Please, login with the command: /login <password>":
            case "Pour vous identifier, utilisez \"/login <MotDePasse>\"":
            case "Pour vous connecter, utilisez \"/login <MotDePasse>\"":
            case "[玩家系统] 请输入“/login <密码>”以登录":
            case "Proszę się zalogować przy użyciu /login <hasło>":
            case "Bitte logge dich ein mit \"/login <passwort>\"":
                return Notice.LOGIN;
            default:
                return codeRequested(text) ? Notice.CODE : null;
        }
    }

    // AuthMe 6.1 calls the command /2fa in its messages. Only a reply to our own login can select CODE.
    private static boolean codeRequested(String text) {
        switch (text) {
            case "Please submit your two-factor authentication code with /2fa code <code>":
            case "Veuillez indiquer votre code secret en écrivant \"/2fa code <Code>\"":
            case "Bitte übermittle deinen Zwei-Faktor-Authentifizierungscode mit /2fa code <code>":
            case "Wpisz swój kod weryfikacji dwuetapowej przy pomocy komendy /2fa code <kod>":
            case "[玩家系统] 请输入 /2fa code <验证码> 来提交双重认证验证码":
                return true;
            default:
                return false;
        }
    }
}

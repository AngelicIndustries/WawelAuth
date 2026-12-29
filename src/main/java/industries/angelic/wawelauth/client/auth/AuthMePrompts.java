package industries.angelic.wawelauth.client.auth;

/**
 * One connection's AuthMe hints. Minecraft 1.7 chat does not authenticate the sender. Only a whole,
 * known prompt can suggest a tab, never a command, destination, or automatic response.
 */
public final class AuthMePrompts {

    private static final long JOIN_WINDOW_MS = 30000;
    private static final long DISPLAY_WINDOW_MS = 5000;

    private final boolean manual;
    private long listenUntil;
    private long displayUntil;
    private AuthMeAction suggested;
    private boolean pending;

    // Presentation hints only. Registration can be followed by a separate login request.
    private enum Session {
        UNKNOWN,
        REGISTERED,
        SIGNED_IN
    }

    private Session session = Session.UNKNOWN;

    // The form owns one short reply window. Never keep the command, input or arbitrary chat text.
    private AuthMeAction submitted;
    private long replyUntil;
    private String errorKey;

    public AuthMePrompts(long now) {
        this(now, false);
    }

    public AuthMePrompts(long now, boolean manual) {
        this.manual = manual;
        listenUntil = now + JOIN_WINDOW_MS;
    }

    public boolean canLogOut() {
        return session != Session.UNKNOWN;
    }

    public void submitted(AuthMeAction action, long now) {
        pending = false;
        errorKey = null;
        submitted = action;
        replyUntil = now + 5000;
    }

    public boolean waiting(long now) {
        return submitted != null && now < replyUntil;
    }

    public String errorKey() {
        return errorKey;
    }

    public void clearSubmission() {
        submitted = null;
        errorKey = null;
    }

    // Stock AuthMe 5.4 messages after Minecraft formatting is removed, independent of the client's locale.
    public void receive(String text, long now) {
        if (text == null || text.length() > 128) return;
        if (waiting(now)) {
            if (submitted == AuthMeAction.LOGIN && codeRequested(text)) {
                clearSubmission();
                suggested = AuthMeAction.CODE;
                pending = false;
                return;
            }
            errorKey = AuthMeRejection.match(submitted, text);
            if (errorKey != null) {
                submitted = null;
                return;
            }
        }
        switch (text) {
            case "Successfully registered!":
            case "Inscription effectué !":
            case "[玩家系统] 已成功注册！":
            case "Pomyślnie zarejestrowany!":
            case "Erfolgreich registriert!":
                if (!manual && suggested != AuthMeAction.REGISTER
                    && !(waiting(now) && submitted == AuthMeAction.REGISTER)) return;
                // Some servers require a separate login even after successful registration.
                if (submitted == AuthMeAction.REGISTER) clearSubmission();
                if (session != Session.SIGNED_IN) session = Session.REGISTERED;
                suggested = null;
                pending = false;
                listenUntil = now + JOIN_WINDOW_MS;
                break;
            case "Logged-in due to Session Reconnection.":
            case "Vous avez été automatiquement connecté !":
            case "[玩家系统] 欢迎回来，已帮你自动登录到此服务器":
            case "Zalogowano automatycznie z powodu sesji logowania.":
                if (manual || now <= listenUntil) signedIn();
                break;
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
                // A generic success message alone says nothing about which plugin is running.
                if (manual || session == Session.REGISTERED
                    || suggested == AuthMeAction.LOGIN
                    || suggested == AuthMeAction.CODE
                    || (waiting(now) && submitted != AuthMeAction.REGISTER)) signedIn();
                break;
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
                if (canLogOut() || suggested != null) {
                    clearSubmission();
                    session = Session.UNKNOWN;
                    pending = false;
                    suggested = null;
                    listenUntil = now + JOIN_WINDOW_MS;
                }
                break;
            case "Please, register to the server with the command: /register <password> <ConfirmPassword>":
            case "Pour vous inscrire, utilisez \"/register <MotDePasse> <ConfirmerMotDePasse>\"":
            case "[玩家系统] 请输入“/register <密码> <再输入一次以确定密码>”以注册":
            case "Proszę się zarejestrować przy użyciu /register <hasło> <powtórz_hasło>":
            case "Bitte registriere dich mit \"/register <passwort> <passwortBestätigen>\"":
                suggest(AuthMeAction.REGISTER, now);
                break;
            case "Please, login with the command: /login <password>":
            case "Pour vous identifier, utilisez \"/login <MotDePasse>\"":
            case "Pour vous connecter, utilisez \"/login <MotDePasse>\"":
            case "[玩家系统] 请输入“/login <密码>”以登录":
            case "Proszę się zalogować przy użyciu /login <hasło>":
            case "Bitte logge dich ein mit \"/login <passwort>\"":
                suggest(AuthMeAction.LOGIN, now);
                break;
        }
    }

    private void signedIn() {
        clearSubmission();
        session = Session.SIGNED_IN;
        pending = false;
        suggested = null;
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

    private void suggest(AuthMeAction action, long now) {
        if (session == Session.SIGNED_IN || (session == Session.REGISTERED && action != AuthMeAction.LOGIN)
            || suggested == AuthMeAction.CODE
            || suggested == action
            || now > listenUntil) return;
        session = Session.UNKNOWN;
        suggested = action;
        pending = true;
        displayUntil = now + DISPLAY_WINDOW_MS;
    }

    public AuthMeAction suggestion() {
        return suggested;
    }

    public AuthMeAction take(long now) {
        if (!pending) return null;
        pending = false;
        return now <= displayUntil ? suggested : null;
    }
}

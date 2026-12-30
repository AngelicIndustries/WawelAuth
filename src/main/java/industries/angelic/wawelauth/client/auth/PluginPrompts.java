package industries.angelic.wawelauth.client.auth;

/**
 * One play context's plugin hints. Minecraft 1.7 chat does not authenticate the sender. Only a whole,
 * known prompt can suggest a tab, never a command, destination, or automatic response.
 */
public final class PluginPrompts {

    private static final long JOIN_WINDOW_MS = 30000;
    private static final long DISPLAY_WINDOW_MS = 5000;

    private final boolean manual;
    private LoginPlugin plugin;
    private long listenUntil;
    private long displayUntil;
    private PluginAction suggested;
    private boolean pending;

    // Presentation hints only. Registration can be followed by a separate login request.
    private enum Session {
        UNKNOWN,
        REGISTERED,
        SIGNED_IN
    }

    private Session session = Session.UNKNOWN;

    // The form owns one short reply window. Never keep the command, input or arbitrary chat text.
    private PluginAction submitted;
    private long replyUntil;
    private String errorKey;

    public PluginPrompts(long now) {
        this(now, false);
    }

    public PluginPrompts(long now, boolean manual) {
        this(now, manual ? LoginPlugin.AUTHME : null);
    }

    public PluginPrompts(long now, LoginPlugin selected) {
        this.manual = selected == LoginPlugin.AUTHME;
        plugin = selected;
        listenUntil = now + JOIN_WINDOW_MS;
    }

    public LoginPlugin plugin() {
        return plugin;
    }

    // LimboAuth selects the only valid command for this step before a backend is available.
    public boolean canSwitchAction() {
        return plugin == LoginPlugin.AUTHME;
    }

    public boolean completedLimboLogin() {
        return plugin == LoginPlugin.LIMBOAUTH && session != Session.UNKNOWN;
    }

    public boolean canLogOut() {
        return plugin == LoginPlugin.AUTHME && session != Session.UNKNOWN;
    }

    public void submitted(PluginAction action, long now) {
        if (plugin == null) throw new IllegalStateException("No active plugin");
        pending = false;
        errorKey = null;
        submitted = action;
        replyUntil = now + DISPLAY_WINDOW_MS;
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

    public void receive(String text, long now) {
        if (text == null || text.length() > 128) return;
        if (plugin == null) {
            if (now > listenUntil) return;
            for (LoginPlugin candidate : LoginPlugin.values()) {
                LoginPlugin.Notice notice = candidate.match(text);
                if (notice == null || !notice.opensFlow()) continue;
                plugin = candidate;
                receive(notice, now);
                return;
            }
            return;
        }

        if (waiting(now)) {
            errorKey = plugin.rejection(submitted, text);
            if (errorKey != null) {
                submitted = null;
                return;
            }
        }
        LoginPlugin.Notice notice = plugin.match(text);
        if (notice != null) receive(notice, now);
    }

    private void receive(LoginPlugin.Notice notice, long now) {
        switch (notice) {
            case CODE:
                if (submitted == PluginAction.LOGIN && waiting(now)) {
                    clearSubmission();
                    suggested = PluginAction.CODE;
                    pending = false;
                }
                break;
            case REGISTERED:
                if (!manual && suggested != PluginAction.REGISTER
                    && !(waiting(now) && submitted == PluginAction.REGISTER)) return;
                // Some servers require a separate login even after successful registration.
                if (submitted == PluginAction.REGISTER) clearSubmission();
                if (session != Session.SIGNED_IN) session = Session.REGISTERED;
                suggested = null;
                pending = false;
                listenUntil = now + JOIN_WINDOW_MS;
                break;
            case RESTORED:
                if (manual || now <= listenUntil) signedIn();
                break;
            case SIGNED_IN:
                // A generic success message alone says nothing about which plugin is running.
                if (manual || session == Session.REGISTERED
                    || suggested == PluginAction.LOGIN
                    || suggested == PluginAction.CODE
                    || (waiting(now) && submitted != PluginAction.REGISTER)) signedIn();
                break;
            case SIGNED_OUT:
                if (canLogOut() || suggested != null) {
                    clearSubmission();
                    session = Session.UNKNOWN;
                    pending = false;
                    suggested = null;
                    listenUntil = now + JOIN_WINDOW_MS;
                }
                break;
            case REGISTER:
                suggest(PluginAction.REGISTER, now);
                break;
            case LOGIN:
                suggest(PluginAction.LOGIN, now);
                break;
        }
    }

    private void signedIn() {
        clearSubmission();
        session = Session.SIGNED_IN;
        pending = false;
        suggested = null;
    }

    private void suggest(PluginAction action, long now) {
        if (session == Session.SIGNED_IN || (session == Session.REGISTERED && action != PluginAction.LOGIN)
            || suggested == PluginAction.CODE
            || suggested == action
            || now > listenUntil) return;
        session = Session.UNKNOWN;
        suggested = action;
        pending = true;
        displayUntil = now + DISPLAY_WINDOW_MS;
    }

    public PluginAction suggestion() {
        return suggested;
    }

    public PluginAction take(long now) {
        if (!pending) return null;
        pending = false;
        return now <= displayUntil ? suggested : null;
    }
}

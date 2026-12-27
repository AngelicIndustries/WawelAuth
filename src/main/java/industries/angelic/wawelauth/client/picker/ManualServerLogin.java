package industries.angelic.wawelauth.client.picker;

/** A local reminder does not establish that a login plugin approved this connection. */
public enum ManualServerLogin {

    OFF("wawelauth.gui.server_login.off"),
    SIGN_IN("wawelauth.gui.server_login.sign_in"),
    REGISTER("wawelauth.gui.server_login.register");

    private static final String REGISTER_HINT = "register";
    public static final ServerLoginBinding.Provider PROVIDER = new ServerLoginBinding.Provider("manual", hint -> {
        if (hint == null) return "wawelauth.server_login.sign_in";
        return REGISTER_HINT.equals(hint) ? "wawelauth.server_login.register" : null;
    });

    public final String labelKey;

    ManualServerLogin(String labelKey) {
        this.labelKey = labelKey;
    }

    public ManualServerLogin next() {
        if (this == OFF) return SIGN_IN;
        return this == SIGN_IN ? REGISTER : OFF;
    }

    public ServerLoginBinding bind(String address) {
        return this == OFF ? null : PROVIDER.bind(address, this == REGISTER ? REGISTER_HINT : null);
    }

    public static ManualServerLogin current(ServerLoginBinding binding, String address) {
        if (!PROVIDER.owns(binding) || !binding.matches(address)) return OFF;
        return REGISTER_HINT.equals(binding.hint) ? REGISTER : SIGN_IN;
    }
}

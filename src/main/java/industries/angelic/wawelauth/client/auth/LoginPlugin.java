package industries.angelic.wawelauth.client.auth;

/** A local command dialect. A server can suggest a form, never supply a command. */
public enum LoginPlugin {

    AUTHME("AuthMe", "/totp code") {

        @Override
        Notice match(String text) {
            return AuthMeMessages.match(text);
        }

        @Override
        String rejection(PluginAction action, String text) {
            return AuthMeRejection.match(action, text);
        }
    },
    LIMBOAUTH("LimboAuth", "/2fa") {

        @Override
        Notice match(String text) {
            return LimboAuthMessages.match(text);
        }

        @Override
        String rejection(PluginAction action, String text) {
            return LimboAuthMessages.rejection(action, text);
        }
    };

    enum Notice {

        LOGIN,
        REGISTER,
        CODE,
        REGISTERED,
        SIGNED_IN,
        RESTORED,
        SIGNED_OUT;

        boolean opensFlow() {
            return this == REGISTER || this == LOGIN || this == RESTORED;
        }
    }

    public final String displayName;
    final String codeCommand;

    LoginPlugin(String displayName, String codeCommand) {
        this.displayName = displayName;
        this.codeCommand = codeCommand;
    }

    abstract Notice match(String text);

    abstract String rejection(PluginAction action, String text);
}

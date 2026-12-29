package industries.angelic.wawelauth.client.auth;

/** The fixed player commands supported by this client. Server text never supplies a command or a parameter. */
public enum AuthMeAction {

    LOGIN("/login", "wawelauth.gui.common.login"),
    REGISTER("/register", "wawelauth.gui.common.register"),
    CODE("/totp code", "wawelauth.gui.authme.code");

    public final String command;
    public final String label;

    AuthMeAction(String command, String label) {
        this.command = command;
        this.label = label;
    }

    public String error(String input, String confirmation) {
        if (this == CODE) return input.matches("[0-9]{6}") ? null : "wawelauth.gui.authme.invalid_code";
        if (input.isEmpty()) return "wawelauth.gui.authme.empty";
        if (this == REGISTER && !input.equals(confirmation)) return "wawelauth.gui.authme.mismatch";
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c) || c == '\u00a7')
                return "wawelauth.gui.authme.invalid";
        }
        // C01PacketChatMessage truncates at 100 UTF-16 units in Minecraft 1.7.10.
        int length = command.length() + (1 + input.length()) * (this == REGISTER ? 2 : 1);
        return length > 100 ? "wawelauth.gui.authme.long" : null;
    }

    public String message(String input, String confirmation) {
        if (error(input, confirmation) != null) throw new IllegalArgumentException("Invalid AuthMe input");
        return command + " " + input + (this == REGISTER ? " " + confirmation : "");
    }
}

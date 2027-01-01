package industries.angelic.wawelauth.client.gui;

import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;

/** Immutable form snapshot shared by both proxy editors. Incomplete drafts are valid until Test or Apply. */
public final class ProxyEditor {

    public final boolean enabled;
    public final ProviderProxyType type;
    public final String host, port, username, password;

    public ProxyEditor(boolean enabled, ProviderProxyType type, String host, String port, String username,
        String password) {
        this.enabled = enabled;
        this.type = type;
        this.host = text(host);
        this.port = text(port);
        this.username = text(username);
        this.password = text(password);
    }

    static ProxyEditor from(ProviderProxySettings source) {
        ProviderProxySettings settings = source == null ? new ProviderProxySettings() : source;
        return new ProxyEditor(
            settings.isEnabled(),
            settings.getType(),
            settings.getHost(),
            settings.getPort() == null ? ""
                : settings.getPort()
                    .toString(),
            settings.getUsername(),
            settings.getPassword());
    }

    boolean differsFrom(ProxyEditor other) {
        return enabled != other.enabled || type != other.type
            || !host.equals(other.host)
            || !port.equals(other.port)
            || !username.equals(other.username)
            || !password.equals(other.password);
    }

    ProviderProxySettings settings(boolean testing, String invalidPortMessage) {
        ProviderProxySettings result = new ProviderProxySettings();
        result.setType(type);
        result.setHost(emptyToNull(host));
        result.setUsername(emptyToNull(username));
        result.setPassword(emptyToNull(password));
        Integer explicit = port.isEmpty() ? null : parsePort(port, invalidPortMessage);
        // Only a bracketed IPv6 address may contain an embedded port.
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            if (end > 0 && end == host.length() - 1) {
                result.setHost(host.substring(1, end));
            } else if (end > 0 && host.charAt(end + 1) == ':') {
                result.setHost(host.substring(1, end));
                result.setPort(parsePort(host.substring(end + 2), invalidPortMessage));
            }
        } else {
            int colon = host.indexOf(':');
            if (colon > 0 && colon == host.lastIndexOf(':') && colon < host.length() - 1) {
                result.setHost(
                    host.substring(0, colon)
                        .trim());
                result.setPort(parsePort(host.substring(colon + 1), invalidPortMessage));
            }
        }
        if (explicit != null) result.setPort(explicit);
        // Testing a disabled configuration should exercise the supplied values without enabling it permanently.
        result.setEnabled(
            testing ? !host.isEmpty() || !port.isEmpty() || !username.isEmpty() || !password.isEmpty() : enabled);
        return result;
    }

    private static Integer parsePort(String text, String invalidPortMessage) {
        try {
            int port = Integer.parseInt(text.trim());
            if (port < 1 || port > 65535) throw new IllegalArgumentException("Proxy port must be between 1 and 65535.");
            return port;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(invalidPortMessage);
        }
    }

    private static String text(String input) {
        return input == null ? "" : input.trim();
    }

    private static String emptyToNull(String text) {
        return text.isEmpty() ? null : text;
    }
}

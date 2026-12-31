package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.multiplayer.ServerAddress;
import net.minecraft.client.multiplayer.ServerData;

import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.ProviderRegistry;
import industries.angelic.wawelauth.wawelclient.ProviderRegistry.ProbeOutcome;
import industries.angelic.wawelauth.wawelclient.ProviderRegistry.ProviderProbeResult;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.ServerConnectionProxySupport;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.http.ProviderProxySupport;

/** Keep the two connection tests and persistence rules independent of the screen renderer. */
abstract class ProxyEditorTarget {

    static final String MANAGER = "wawelauth.gui.account_manager.";
    private static final String PICKER = "wawelauth.gui.server_picker.";

    final String[] subjectLines;
    final ProxyEditor initial;
    final boolean provider;
    final String secondaryStatusKey;
    final String testing;
    final String secondaryIdle;

    private ProxyEditorTarget(boolean provider, ProviderProxySettings settings, String idle, String... subjectLines) {
        this.provider = provider;
        this.subjectLines = subjectLines;
        initial = ProxyEditor.from(settings);
        secondaryIdle = idle;
        secondaryStatusKey = provider ? MANAGER + "proxy_status_provider_api" : PICKER + "proxy_status_server";
        testing = GuiText.tr(provider ? MANAGER + "proxy_testing_provider" : PICKER + "proxy_testing_server");
    }

    static ProxyEditorTarget provider(ProviderRegistry registry, ClientProvider subject) {
        String name = subject.getName();
        String idle = BuiltinProviders.isOfflineProvider(name) ? GuiText.tr(MANAGER + "proxy_not_supported_offline")
            : notTested();
        String line = GuiText.tr(MANAGER + "provider_line", ProviderDisplayName.displayName(name));
        return new ProxyEditorTarget(true, subject.getProxySettings(), idle, line) {

            @Override
            Result probe(ProviderProxySettings settings) {
                Result result = new Result();
                try {
                    ProviderProbeResult probe = registry.probeProviderConnection(name, settings);
                    result.proxyOutcome = probe.getProxyStatus()
                        .getOutcome();
                    result.proxyText = probe.getProxyStatus()
                        .getMessage();
                    result.secondaryOutcome = probe.getProviderApiStatus()
                        .getOutcome();
                    result.secondaryText = probe.getProviderApiStatus()
                        .getMessage();
                } catch (Exception e) {
                    result.secondaryOutcome = ProbeOutcome.ERROR;
                    result.secondaryText = message(e);
                }
                return result;
            }

            @Override
            void save(ProviderProxySettings settings) {
                registry.updateProxySettings(name, settings);
            }
        };
    }

    static ProxyEditorTarget server(ServerData server) {
        IServerDataExt ext = (IServerDataExt) server;
        ServerAddress address = ServerAddress.func_78860_a(server.serverIP);
        String host = address == null ? server.serverIP : address.getIP();
        int port = address == null ? 25565 : address.getPort();
        String name = server.serverName == null || server.serverName.trim()
            .isEmpty() ? GuiText.tr("wawelauth.gui.common.server") : server.serverName;
        String target = host + ":" + port;
        return new ProxyEditorTarget(
            false,
            ServerConnectionProxySupport.copySettings(ext.getWawelServerProxySettings()),
            notTested(),
            GuiText.tr(PICKER + "proxy_server_line", name),
            GuiText.tr(PICKER + "proxy_target_line", target)) {

            @Override
            Result probe(ProviderProxySettings settings) {
                Result result = new Result();
                try {
                    ProviderProxySupport.probeEndpoint(settings, 10_000);
                    result.proxyOutcome = ProbeOutcome.SUCCESS;
                    result.proxyText = GuiText.tr(PICKER + "proxy_status_ok");
                } catch (Exception e) {
                    result.proxyOutcome = ProbeOutcome.ERROR;
                    result.proxyText = "Proxy test failed via " + settings
                        .getHost() + ":" + settings.getPort() + ": " + message(e);
                    return result;
                }
                try {
                    ServerConnectionProxySupport.probeGameServerConnection(host, port, settings);
                    result.secondaryOutcome = ProbeOutcome.SUCCESS;
                    result.secondaryText = GuiText.tr(PICKER + "proxy_server_ok", target);
                } catch (Exception e) {
                    result.secondaryOutcome = ProbeOutcome.ERROR;
                    result.secondaryText = "Game server test failed via proxy to " + target + ": " + message(e);
                }
                return result;
            }

            @Override
            void save(ProviderProxySettings settings) {
                ext.setWawelServerProxySettings(settings);
                ServerBindingPersistence.persistServerSelection(server);
            }
        };
    }

    final ProviderProxySettings settings(ProxyEditor draft, boolean testing) {
        ProviderProxySettings settings = draft.settings(testing, GuiText.tr(MANAGER + "proxy_port_invalid"));
        if (!provider) {
            settings = ServerConnectionProxySupport.normalizeSettings(settings);
            ServerConnectionProxySupport.validateSettings(settings);
        }
        return settings;
    }

    abstract Result probe(ProviderProxySettings settings);

    abstract void save(ProviderProxySettings settings);

    static final class Result {

        ProbeOutcome proxyOutcome = ProbeOutcome.NEUTRAL;
        String proxyText = notTested();
        ProbeOutcome secondaryOutcome = ProbeOutcome.NEUTRAL;
        String secondaryText = notTested();
    }

    static String notTested() {
        return GuiText.tr(MANAGER + "proxy_status_not_tested");
    }

    static String message(Throwable throwable) {
        String fallback = null;
        Throwable current = throwable;
        while (current != null) {
            String message = current.getMessage();
            boolean wrapper = current instanceof java.util.concurrent.CompletionException
                || current instanceof java.util.concurrent.ExecutionException
                || current.getClass() == RuntimeException.class;
            if (message != null && !message.trim()
                .isEmpty()) {
                if (!wrapper) return message.trim();
                if (fallback == null) fallback = message.trim();
            }
            if (current.getCause() == current) break;
            current = current.getCause();
        }
        return fallback != null ? fallback : throwable.toString();
    }
}

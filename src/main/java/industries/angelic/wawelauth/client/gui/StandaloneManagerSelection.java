package industries.angelic.wawelauth.client.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;

/** A snapshot of the two sidebars. A name alone cannot identify an account across providers. */
final class StandaloneManagerSelection {

    final List<ClientProvider> providers = new ArrayList<>();
    private final Map<String, List<ClientAccount>> byProvider = new HashMap<>();
    private int firstLocal;
    boolean expanded;
    ClientProvider provider;
    ClientAccount account;

    StandaloneManagerSelection(List<ClientProvider> sources, List<ClientAccount> accounts, String connected,
        String requested, long id, Function<String, String> label) {
        for (ClientAccount row : accounts) {
            byProvider.computeIfAbsent(row.getProviderName(), key -> new ArrayList<>())
                .add(row);
        }
        for (List<ClientAccount> rows : byProvider.values()) {
            rows.sort(
                Comparator.comparing(StandaloneManagerSelection::name, String.CASE_INSENSITIVE_ORDER)
                    .thenComparingLong(ClientAccount::getId));
        }
        providers.addAll(sources);
        providers.sort(
            Comparator.comparingInt(
                (ClientProvider p) -> p.getName()
                    .equals(connected) ? 0 : local(p) ? 2 : 1)
                .thenComparing(p -> label.apply(p.getName()), String.CASE_INSENSITIVE_ORDER));
        firstLocal = providers.size();
        ClientProvider initial = null;
        for (int i = 0; i < providers.size(); i++) {
            ClientProvider row = providers.get(i);
            if (local(row) && !row.getName()
                .equals(connected)) firstLocal = Math.min(firstLocal, i);
            if (row.getName()
                .equals(requested)
                || initial == null && (row.getName()
                    .equals(connected) || byProvider.containsKey(row.getName()))) {
                initial = row;
            }
        }
        if (initial == null && !providers.isEmpty()) initial = providers.get(0);
        if (initial != null) {
            select(initial);
            expanded = providers.indexOf(initial) >= firstLocal;
            for (ClientAccount row : accounts()) {
                if (row.getId() == id) account = row;
            }
        }
    }

    static String name(ClientAccount row) {
        return row.getProfileName() == null ? "?" : row.getProfileName();
    }

    static boolean local(ClientProvider provider) {
        return provider.getType() == ProviderType.CUSTOM && !provider.isManualEntry();
    }

    void select(ClientProvider row) {
        if (provider == row) return;
        provider = row;
        account = accounts().isEmpty() ? null : accounts().get(0);
    }

    List<ClientAccount> accounts() {
        return byProvider.getOrDefault(providerName(), Collections.emptyList());
    }

    String providerName() {
        return provider == null ? null : provider.getName();
    }

    long accountId() {
        return account == null ? -1 : account.getId();
    }

    int firstLocal() {
        return firstLocal;
    }

    boolean hasLocal() {
        return firstLocal > 0 && firstLocal < providers.size();
    }

    int providerCount() {
        return expanded ? providers.size() : firstLocal;
    }

    static int reveal(int offset, int index, int size, int visible) {
        if (index >= 0) offset = Math.min(index, Math.max(offset, index - visible + 1));
        return Math.max(0, Math.min(offset, size - visible));
    }

    static boolean sameProvider(ClientProvider expected, ClientProvider live) {
        return live != null && expected.getName()
            .equals(live.getName())
            && expected.getType() == live.getType()
            && Objects.equals(expected.getApiRoot(), live.getApiRoot())
            && expected.getCreatedAt() == live.getCreatedAt()
            && Objects.equals(expected.getAuthServerUrl(), live.getAuthServerUrl())
            && Objects.equals(expected.getSessionServerUrl(), live.getSessionServerUrl())
            && Objects.equals(expected.getServicesUrl(), live.getServicesUrl())
            && Objects.equals(expected.getPublicKeyFingerprint(), live.getPublicKeyFingerprint());
    }
}

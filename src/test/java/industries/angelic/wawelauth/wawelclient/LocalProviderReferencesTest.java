package industries.angelic.wawelauth.wawelclient;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;

public class LocalProviderReferencesTest {

    private static ClientProvider local(String name, String key) {
        ClientProvider provider = new ClientProvider();
        provider.setName(name);
        provider.setPublicKeyFingerprint(key);
        provider.setType(ProviderType.CUSTOM);
        provider.setManualEntry(false);
        return provider;
    }

    @Test
    public void connectedServerHighlightsOnlyOneUnambiguousManagedProvider() {
        ClientProvider first = local("Realm", "abcd");
        ClientProvider other = local("Other", "ABCD");
        List<ClientProvider> providers = Arrays.asList(first, other);
        Assert.assertNull(LocalProviderReferences.connectedProvider(providers, null));
        Assert.assertNull(LocalProviderReferences.connectedProvider(providers, "abcd"));
        other.setManualEntry(true);
        Assert.assertEquals("Realm", LocalProviderReferences.connectedProvider(providers, " ABCD "));
        first.setType(ProviderType.DEFAULT);
        Assert.assertNull(LocalProviderReferences.connectedProvider(providers, "abcd"));
    }

    @Test
    public void onlyLastReferenceMayOfferRemoval() {
        ClientProvider local = local("Realm", "abcd");
        LocalProviderReferences removed = new LocalProviderReferences();
        removed.add(" REALM ", null);
        LocalProviderReferences other = new LocalProviderReferences();
        Assert.assertSame(local, other.candidate(Collections.singletonList(local), removed));
        other.add("renamed", " ABCD ");
        Assert.assertNull(other.candidate(Collections.singletonList(local), removed));
        other = new LocalProviderReferences();
        other.add("realm", null);
        Assert.assertNull(other.candidate(Collections.singletonList(local), removed));
    }

    @Test
    public void skipsManualBuiltInUnknownAndAmbiguousSubjects() {
        ClientProvider first = local("A", "a");
        ClientProvider second = local("B", "b");
        LocalProviderReferences removed = new LocalProviderReferences();
        LocalProviderReferences live = new LocalProviderReferences();
        Assert.assertNull(live.candidate(Arrays.asList(first, second), removed));
        removed.add(null, "a");
        Assert.assertSame(first, live.candidate(Arrays.asList(first, second), removed));
        removed.add("B", null);
        Assert.assertNull(live.candidate(Arrays.asList(first, second), removed));
        first.setManualEntry(true);
        second.setType(ProviderType.DEFAULT);
        Assert.assertNull(live.candidate(Arrays.asList(first, second), removed));
    }
}

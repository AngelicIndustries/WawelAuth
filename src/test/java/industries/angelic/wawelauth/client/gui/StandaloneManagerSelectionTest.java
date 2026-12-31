package industries.angelic.wawelauth.client.gui;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;

public class StandaloneManagerSelectionTest {

    @Test
    public void explicitSelectionWinsOverConnectedServerAndNameCollisions() {
        ClientProvider connected = local("server");
        ClientProvider chosen = local("other");
        ClientProvider manual = local("manual");
        manual.setManualEntry(true);
        ClientAccount jack = account(chosen, "jack", 18);
        ClientAccount adam = account(chosen, "Adam", 12);
        ClientAccount otherJack = account(connected, "jack", 10);
        StandaloneManagerSelection selection = new StandaloneManagerSelection(
            Arrays.asList(chosen, manual, connected),
            Arrays.asList(jack, adam, otherJack),
            "server",
            "other",
            18,
            name -> name);
        Assert.assertEquals(Arrays.asList(connected, manual, chosen), selection.providers);
        Assert.assertEquals(2, selection.firstLocal());
        Assert.assertTrue(selection.expanded);
        Assert.assertSame(chosen, selection.provider);
        Assert.assertSame(jack, selection.account);
        Assert.assertEquals(Arrays.asList(adam, jack), selection.accounts());
        selection.select(connected);
        Assert.assertSame(otherJack, selection.account);
        selection.select(manual);
        Assert.assertNull(selection.account);
        Assert.assertEquals(-1L, selection.accountId());
    }

    @Test
    public void connectedProviderStaysVisibleAndForeignIdDoesNotChangeSelection() {
        ClientProvider connected = local("server");
        ClientProvider other = local("other");
        StandaloneManagerSelection selection = new StandaloneManagerSelection(
            Arrays.asList(other, connected),
            Collections.singletonList(account(other, "jack", 2)),
            "server",
            null,
            2,
            name -> name);
        Assert.assertSame(connected, selection.provider);
        Assert.assertNull(selection.account);
        Assert.assertTrue(selection.hasLocal());
        Assert.assertFalse(selection.expanded);
        Assert.assertEquals(1, selection.providerCount());
    }

    @Test
    public void emptySelectionAndSingleLocalProviderRemainUsable() {
        StandaloneManagerSelection empty = new StandaloneManagerSelection(
            Collections.emptyList(),
            Collections.emptyList(),
            null,
            "deleted",
            8,
            name -> name);
        Assert.assertNull(empty.providerName());
        Assert.assertTrue(
            empty.accounts()
                .isEmpty());
        Assert.assertEquals(0, empty.providerCount());
        StandaloneManagerSelection only = new StandaloneManagerSelection(
            Collections.singletonList(local("server")),
            Collections.emptyList(),
            null,
            null,
            -1,
            name -> name);
        Assert.assertEquals(1, only.providerCount());
        Assert.assertFalse(only.hasLocal());
    }

    @Test
    public void scrollClampsOffsetsAndRevealsKeyboardSelection() {
        Assert.assertEquals(0, StandaloneManagerSelection.reveal(9, -1, 0, 4));
        Assert.assertEquals(0, StandaloneManagerSelection.reveal(-1, -1, 20, 4));
        Assert.assertEquals(16, StandaloneManagerSelection.reveal(17, -1, 20, 4));
        Assert.assertEquals(8, StandaloneManagerSelection.reveal(16, 8, 20, 4));
        Assert.assertEquals(5, StandaloneManagerSelection.reveal(3, 8, 20, 4));
        Assert.assertEquals(6, StandaloneManagerSelection.reveal(6, 8, 20, 4));
    }

    @Test
    public void loginTargetIncludesEndpointAndPinEvenForSameName() {
        ClientProvider original = local("server");
        ClientProvider changed = local("server");
        Assert.assertTrue(StandaloneManagerSelection.sameProvider(original, changed));
        Assert.assertFalse(StandaloneManagerSelection.sameProvider(original, null));
        changed.setAuthServerUrl("https://other.invalid/");
        Assert.assertFalse(StandaloneManagerSelection.sameProvider(original, changed));
        changed = local("server");
        changed.setPublicKeyFingerprint("different");
        Assert.assertFalse(StandaloneManagerSelection.sameProvider(original, changed));
    }

    private static ClientProvider local(String name) {
        ClientProvider provider = new ClientProvider();
        provider.setName(name);
        provider.setType(ProviderType.CUSTOM);
        provider.setManualEntry(false);
        return provider;
    }

    private static ClientAccount account(ClientProvider provider, String name, long id) {
        ClientAccount account = new ClientAccount();
        account.setId(id);
        account.setProfileName(name);
        account.setProviderName(provider.getName());
        return account;
    }
}

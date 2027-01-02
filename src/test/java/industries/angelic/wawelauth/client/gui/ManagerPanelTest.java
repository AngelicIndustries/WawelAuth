package industries.angelic.wawelauth.client.gui;

import static industries.angelic.wawelauth.client.gui.ManagerPanel.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.wawelclient.TrustedProvider;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;

public class ManagerPanelTest {

    private static ClientProvider provider(String name, ProviderType type) {
        ClientProvider p = new ClientProvider();
        p.setName(name);
        p.setType(type);
        p.setManualEntry(false);
        return p;
    }

    private static ClientAccount row(int id) {
        ClientAccount a = new ClientAccount();
        a.setId(id);
        a.setProfileName("Test" + id);
        a.setProfileUuid(new UUID(0, id));
        a.setProviderName("First");
        return a;
    }

    private static ManagerPanel panel() {
        List<ClientAccount> rows = new ArrayList<>();
        for (int i = 1; i <= 9; i++) rows.add(row(i));
        ManagerPanel panel = new ManagerPanel(
            Arrays.asList(provider("First", ProviderType.DEFAULT), provider("Local", ProviderType.CUSTOM)),
            rows,
            null,
            "First",
            9);
        panel.resize(480, 270);
        return panel;
    }

    @Test
    public void draggingOutsideTheListScrollsWithoutSelectingOrLosingTheGrab() {
        ManagerPanel p = panel();
        int x = p.left + SIDE - 1;
        int[] updates = { 0 };
        Runnable refresh = () -> updates[0]++;
        Assert.assertFalse(p.scrollbar(Scrollbar.Event.PRESS, x, p.providersY, refresh));
        Assert.assertTrue(p.scrollbar(Scrollbar.Event.PRESS, x, p.bottom - 1, refresh));
        Assert.assertEquals(0, updates[0]);
        Assert.assertTrue(p.scrollbar(Scrollbar.Event.DRAG, x + 100, p.accountsY - 20, refresh));
        Assert.assertEquals(0, p.accountOffset);
        Assert.assertTrue(p.scrollbar(Scrollbar.Event.RELEASE, x - 60, p.accountsY, refresh));
        Assert.assertFalse(p.scrollbar(Scrollbar.Event.DRAG, x, p.bottom, refresh));
        Assert.assertEquals(1, updates[0]);
        Assert.assertEquals(
            9,
            p.account()
                .getId());
        Assert.assertTrue(p.scrollbar(Scrollbar.Event.PRESS, x, p.bottom - 1, refresh));
        Assert.assertEquals(2, p.accountOffset);
        p.resize(480, 270);
        Assert.assertFalse(p.scrollbar(Scrollbar.Event.RELEASE, x, p.accountsY, refresh));
    }

    @Test
    public void selectingAndScrollingAccountRowsKeepsTheCorrectId() {
        ManagerPanel p = panel();
        Assert.assertEquals(2, p.accountOffset);
        Assert.assertEquals(
            9,
            p.accountAt(ACCOUNT + 6)
                .getId());
        Assert.assertFalse(p.scroll(p.detailsX, p.accountsY, -1));
        Assert.assertTrue(p.scroll(p.left, p.accountsY, -1));
        Assert.assertEquals(9, p.accountId());
        Assert.assertTrue(p.select(ACCOUNT));
        Assert.assertEquals(2, p.accountId());
        p.move(Move.PREVIOUS);
        Assert.assertEquals(1, p.accountId());
        Assert.assertEquals(0, p.accountOffset);
        p.move(Move.LAST);
        Assert.assertEquals(9, p.accountId());
    }

    @Test
    public void collapsedLocalSectionHasNoHiddenSelection() {
        ManagerPanel p = panel();
        Assert.assertEquals(2, p.providerSlots());
        p.select(LOCAL);
        Assert.assertEquals(3, p.providerSlots());
        Assert.assertSame(p.providerAt(SETTINGS + 2), p.providerAt(PROVIDER + 2));
        p.select(PROVIDER + 2);
        Assert.assertEquals("Local", p.providerName());
        Assert.assertNull(p.account());
        p.select(LOCAL);
        Assert.assertEquals("First", p.providerName());
        Assert.assertFalse(p.focusAccounts);
    }

    @Test
    public void sessionEndpointChangeInvalidatesThePanel() {
        ManagerPanel panel = panel();
        ClientProvider latest = provider("First", ProviderType.DEFAULT);
        Assert.assertTrue(panel.current(latest));
        latest.setSessionServerUrl("https://example.invalid/sessionserver");
        Assert.assertFalse(panel.current(latest));
    }

    @Test
    public void staleAccountCannotConfirmRemoval() {
        ManagerPanel p = panel();
        Assert.assertFalse(p.currentAccount(null));
        Assert.assertTrue(p.currentAccount(row(9)));
        ClientAccount other = row(9);
        other.setProfileUuid(new UUID(1, 9));
        Assert.assertFalse(p.currentAccount(other));
        other = row(9);
        other.setProviderName("Second");
        Assert.assertFalse(p.currentAccount(other));
    }

    @Test
    public void narrowPanelKeepsActionsAndPreviewInBounds() {
        ManagerPanel p = panel();
        p.resize(320, 240);
        for (Control button : p.controls(AccountActions.LEGACY, true, PreviewBackMode.CAPE, 15)) {
            Assert.assertTrue(button.x >= 0 && button.y >= 0);
            Assert.assertTrue(button.x + button.width <= 320 && button.y + button.height <= 240);
        }
        PreviewLayout layout = new PreviewLayout(
            PreviewLayout.View.MANAGER,
            p.detailsX,
            p.providersY,
            p.right - p.detailsX,
            PREVIEW_HEIGHT,
            -1,
            -1);
        Assert.assertEquals(78, layout.rear - layout.front);
        Assert.assertEquals(p.providersY + 84, layout.feet);
        Assert.assertEquals(0, layout.yaw, 0);
        Assert.assertEquals(0, layout.pitch, 0);
    }

    @Test
    public void localProviderShowsItsDestinationAndRefreshNextToFingerprint() {
        ClientProvider provider = provider("Local", ProviderType.CUSTOM);
        provider.setApiRoot("https://example.invalid/auth/");
        provider.setAuthServerUrl("https://example.invalid/auth/authserver");
        provider.setSessionServerUrl("https://example.invalid/auth/sessionserver");
        provider.setPublicKeyFingerprint(String.join("", Collections.nCopies(64, "a")));
        Assert.assertEquals("https://example.invalid/auth", TrustedProvider.displayRoot(provider));
        ManagerPanel panel = new ManagerPanel(
            Collections.singletonList(provider),
            Collections.emptyList(),
            null,
            "Local",
            -1);
        panel.resize(480, 270);
        List<Integer> ids = new ArrayList<>();
        for (Control item : panel.controls(AccountActions.LEGACY, true, PreviewBackMode.CAPE, 0)) ids.add(item.id);
        Assert.assertTrue(ids.contains(TRUST));
        Assert.assertEquals(ids.indexOf(TRUST) + 1, ids.indexOf(FINGERPRINT));
        provider.setApiRoot("https://example.invalid/auth?query=demo");
        Assert.assertNull(TrustedProvider.displayRoot(provider));
    }

    @Test
    public void emptyStoreStillOffersProviderCreation() {
        ManagerPanel p = new ManagerPanel(Collections.emptyList(), Collections.emptyList(), null, null, -1);
        p.resize(480, 270);
        p.move(Move.DOWN);
        Assert.assertNull(p.provider());
        List<Control> controls = p.controls(AccountActions.UNSUPPORTED, false, PreviewBackMode.CAPE, 0);
        Assert.assertEquals(3, controls.size());
        Assert.assertEquals(MENU, controls.get(2).id);
        Assert.assertEquals(ADD, controls.get(0).id);
        Assert.assertEquals(DONE, controls.get(1).id);
    }

    @Test
    public void previewControlsFollowThePanelAndMode() {
        ManagerPanel p = panel();
        for (int width : new int[] { 320, 480, 640 }) {
            p.resize(width, 270);
            for (PreviewBackMode mode : PreviewBackMode.values()) {
                List<Control> items = p.controls(AccountActions.LEGACY, true, mode, 15);
                int toggles = 0, textures = 0;
                for (Control item : items) {
                    if (item.id >= SET_SKIN && item.id <= REMOVE_CAPE) textures++;
                    if (item.id != TOGGLE_CAPE) continue;
                    toggles++;
                    Assert.assertEquals(p.right - 3, item.x + item.width);
                    Assert.assertEquals(p.previewBottom - 3, item.y + item.height);
                    Assert.assertEquals(22, item.width);
                    Assert.assertEquals(22, item.height);
                    Assert.assertEquals(mode.icon(), item.image);
                }
                Assert.assertEquals(1, toggles);
                Assert.assertEquals(4, textures);
            }
        }
    }
}

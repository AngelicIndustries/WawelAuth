package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.data.ProviderType;
import industries.angelic.wawelauth.wawelclient.lan.LanProviders;

public class LanPopupTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void scrollingKeepsTheOfflineSwitchAndDoneInPlace() throws Exception {
        File home = temp.newFolder();
        File world = temp.newFolder();
        try (AccountStore store = new AccountStore(home, home, ignored -> {})) {
            for (int i = 0; i < 12; i++) {
                ClientProvider provider = new ClientProvider();
                provider.setName("Example" + i);
                provider.setType(ProviderType.CUSTOM);
                provider.setApiRoot("https://example.org/" + i);
                provider.setAuthServerUrl("https://example.org/" + i + "/authserver");
                provider.setSessionServerUrl("https://example.org/" + i + "/sessionserver");
                store.registry.persistProvider(provider);
            }
            LanAccessPopup popup = new LanAccessPopup(world, store.registry, () -> {}, null, Assert::fail);
            popup.init(480, 270, () -> {});
            Assert.assertEquals(10, popup.controls.size());
            PopupView.Control first = popup.controls.get(0);
            int offline = popup.controls.get(8).y;
            int done = popup.controls.get(9).y;
            int x = first.x + first.width;
            Assert.assertTrue(popup.scrollbar(Scrollbar.Event.PRESS, x, first.y));
            Assert.assertTrue(popup.scrollbar(Scrollbar.Event.DRAG, x, offline));
            Assert.assertTrue(popup.scrollbar(Scrollbar.Event.RELEASE, x, offline));
            Assert.assertNotEquals(first.label, popup.controls.get(0).label);
            Assert.assertEquals(offline, popup.controls.get(8).y);
            Assert.assertEquals(done, popup.controls.get(9).y);
            Assert.assertNotNull(popup.tooltip(first.x, offline));
            popup.controls.get(8).press.run();
            Assert.assertTrue(LanProviders.letsOthersIn(world));
            popup.scroll(-100);
            Assert.assertEquals(first.label, popup.controls.get(0).label);
        }
    }

    @Test
    public void failedLiveChangeRestoresTheSavedPolicy() throws Exception {
        File world = temp.newFolder();
        boolean[] failed = { false };
        LanAccessPopup popup = new LanAccessPopup(
            world,
            null,
            Assert::fail,
            () -> { throw new IOException("fixture"); },
            () -> failed[0] = true);
        popup.init(320, 200, () -> {});
        popup.controls.get(0).press.run();
        Assert.assertTrue(failed[0]);
        Assert.assertFalse(LanProviders.letsOthersIn(world));
    }

    @Test
    public void versionCapabilitiesAndRelayLifetimeBelongToOneView() {
        Host host = new Host();
        ManageLanPopup<String, Integer> legacy = new ManageLanPopup<>(
            host,
            Arrays.asList("S", "C", "A"),
            "S",
            false,
            false);
        legacy.init(480, 270, () -> {});
        legacy.controls.get(0).press.run();
        Assert.assertEquals("C", host.mode);
        int legacyGap = legacy.controls.get(2).y - legacy.controls.get(1).y;
        Assert.assertEquals(PopupPalette.FORM_GAP, legacyGap - legacy.controls.get(1).height);
        ManageLanPopup<String, Integer> modern = new ManageLanPopup<>(
            host,
            Arrays.asList("S", "P", "C", "A"),
            "S",
            false,
            true);
        modern.init(480, 270, () -> {});
        modern.controls.get(0).press.run();
        Assert.assertEquals("P", host.mode);
        Assert.assertTrue(modern.controls.get(2).y - modern.controls.get(1).y > legacyGap);
        host.address = 1;
        modern.tick();
        Assert.assertEquals(6, modern.controls.size());
        host.address = 2;
        modern.controls.get(0).press.run();
        Assert.assertNull(host.copied);
        modern.tick();
        modern.controls.get(0).press.run();
        Assert.assertEquals(host.address, host.copied);
        host.address = null;
        modern.tick();
        Assert.assertEquals(5, modern.controls.size());
        modern.controls.get(3).press.run();
        Assert.assertTrue(modern.controls.isEmpty());
        modern.close();
        Assert.assertTrue(host.stopped);
    }

    private static final class Host implements ManageLanPopup.Host<String, Integer> {

        private Integer address, copied;
        private String mode;
        private boolean stopped;

        public boolean current() {
            return true;
        }

        public String port() {
            return "25565";
        }

        public Integer relay() {
            return address;
        }

        public String display(Integer value) {
            return "hidden";
        }

        public void copy(Integer value) {
            copied = value;
        }

        public String modeLabel(String value) {
            return value;
        }

        public void setMode(String value) {
            mode = value;
        }

        public void setCheats(boolean enabled) {
            Assert.fail();
        }

        public void access() {
            Assert.fail();
        }

        public void stop() {
            stopped = true;
        }

        public void done() {
            Assert.fail();
        }
    }
}

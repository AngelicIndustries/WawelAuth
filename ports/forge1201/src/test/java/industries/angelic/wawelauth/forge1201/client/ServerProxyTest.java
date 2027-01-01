package industries.angelic.wawelauth.forge1201.client;

import static org.junit.Assert.*;

import industries.angelic.wawelauth.wawelclient.data.ProviderProxySettings;
import industries.angelic.wawelauth.wawelclient.data.ProviderProxyType;
import net.minecraft.nbt.CompoundTag;
import org.junit.Test;

public class ServerProxyTest {
    @Test public void routeSurvivesLauncherSelectionButCannotFollowAnAddressEdit() {
        var draft = new ProviderProxySettings();
        draft.setHost("127.0.0.1");
        draft.setPort(8080);
        draft.setType(ProviderProxyType.SOCKS);
        draft.setEnabled(true);
        var route = new ServerProxy("local", draft);
        draft.setEnabled(false);
        var saved = new CompoundTag();
        route.write(saved, "local");
        assertNull(ServerBinding.read(saved));
        var restored = ServerProxy.read(saved);
        assertNull(restored.forAddress("other"));
        var settings = restored.forAddress("local");
        assertTrue(settings.isEnabled());
        assertEquals(ProviderProxyType.SOCKS, settings.getType());
        assertEquals(Integer.valueOf(8080), settings.getPort());
        settings.setPort(1234);
        assertEquals(Integer.valueOf(8080), restored.forAddress("local").getPort());
        var edited = new CompoundTag();
        restored.write(edited, "other");
        assertNull(ServerProxy.read(edited));
    }
}

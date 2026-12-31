package industries.angelic.wawelauth.client.gui;

import java.io.File;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.wawelclient.BuiltinProviders;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelcore.data.TextureType;

public class StandaloneManagerTextureTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void offlineCapeExportPreservesOriginalBytesAndNeverOverwrites() throws Exception {
        byte[] gif = { 'G', 'I', 'F', '8', '9', 'a', 4, 7, 0, 2 };
        File source = tmp.newFile("cape.gif");
        Files.write(source.toPath(), gif);
        ClientAccount account = new ClientAccount();
        account.setProviderName(BuiltinProviders.OFFLINE_PROVIDER_NAME);
        account.setLocalCapePath(source.getPath());
        Assert.assertNull(StandaloneManagerTexture.capture(null, account, TextureType.SKIN));
        StandaloneManagerTexture cape = StandaloneManagerTexture.capture(null, account, TextureType.CAPE);
        byte[] data = cape.read();
        Assert.assertArrayEquals(gif, data);
        String name = StandaloneManagerTexture.suggestedName("jack", TextureType.CAPE, data);
        Assert.assertEquals("jack-cape.gif", name);
        File destination = new File(tmp.getRoot(), name);
        StandaloneManagerTexture.saveNew(destination, data);
        try {
            StandaloneManagerTexture.saveNew(destination, new byte[] { 5 });
            Assert.fail("An existing file must not be replaced");
        } catch (FileAlreadyExistsException expected) {
            Assert.assertArrayEquals(gif, Files.readAllBytes(destination.toPath()));
        }
    }

    @Test
    public void suggestionsAlwaysStayInTheSelectedFolder() {
        byte[] data = { 0, 1, 2 };
        Assert.assertEquals("player-skin.png", StandaloneManagerTexture.suggestedName(null, TextureType.SKIN, data));
        String name = StandaloneManagerTexture.suggestedName("../other\\player", TextureType.CAPE, data);
        Assert.assertFalse(name.contains("/"));
        Assert.assertFalse(name.contains("\\"));
        Assert.assertTrue(name.endsWith("-cape.png"));
    }

    @Test
    public void missingFilesAreNotOfferedForExport() {
        ClientAccount account = new ClientAccount();
        account.setProviderName(BuiltinProviders.OFFLINE_PROVIDER_NAME);
        account.setLocalSkinPath(new File(tmp.getRoot(), "missing.png").getPath());
        Assert.assertNull(StandaloneManagerTexture.capture(null, account, TextureType.SKIN));
        account.setLocalCapePath(
            tmp.getRoot()
                .getPath());
        Assert.assertNull(StandaloneManagerTexture.capture(null, account, TextureType.CAPE));
    }
}

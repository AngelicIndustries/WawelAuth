package industries.angelic.wawelauth.wawelclient;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import org.junit.Assert;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.wawelclient.ClientSettings.Rule;

public class ClientSettingsTest {

    @org.junit.Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void savedPreferencesApplyWithoutMovingAccounts() throws Exception {
        File instance = temp.newFolder();
        Files.writeString(new File(instance, "local.json").toPath(), "{\"useOsConfigDir\":false}");
        ClientSettings settings = new ClientSettings(instance);
        try (AccountStore store = AccountStore.open(instance, settings.edit(), ignored -> {})) {
            var draft = settings.edit();
            draft.setDebugMode(true);
            draft.setUseOsConfigDir(true);
            Assert.assertTrue(settings.needsRestart(draft));
            Assert.assertFalse(settings.needsRestart(settings.edit()));
            Assert.assertFalse(settings.debug());
            Assert.assertEquals(0, Rule.SKIN.update(draft, "^One$\r\n\nexample\\.net"));
            Assert.assertEquals(0, Rule.CAPE.update(draft, "Two"));
            Assert.assertEquals(0, Rule.RESET.update(draft, "Three"));
            Assert.assertFalse(
                settings.restrictions()
                    .isSkinUploadDisabled("One", null));
            settings.save(draft);
            draft.setDebugMode(false);
            Assert.assertTrue(settings.debug());
            Assert.assertTrue(settings.needsRestart(settings.edit()));
            Assert.assertTrue(
                settings.restrictions()
                    .isSkinUploadDisabled("ONE", null));
            Assert.assertTrue(
                settings.restrictions()
                    .isSkinUploadDisabled(null, "https://example.net/api"));
            Assert.assertTrue(
                settings.restrictions()
                    .isCapeUploadDisabled("Two", null));
            Assert.assertFalse(
                settings.restrictions()
                    .isCapeUploadDisabled("One", null));
            Assert.assertTrue(
                settings.restrictions()
                    .isTextureResetDisabled("Three", null));
            Assert.assertEquals(new File(instance, "client"), store.dataDir);
            Assert.assertTrue(
                store.manager.listAccounts()
                    .isEmpty());
            ClientSettings next = new ClientSettings(instance);
            Assert.assertFalse(next.needsRestart(next.edit()));
            Assert.assertTrue(next.debug());
            Assert.assertEquals("^One$\nexample\\.net", Rule.SKIN.text(next.edit()));
        }
    }

    @Test
    public void invalidLineLeavesDraftAloneAndEmptyOverridesDefaults() throws Exception {
        File instance = temp.newFolder();
        ClientSettings settings = new ClientSettings(instance);
        var draft = settings.edit();
        Assert.assertTrue(
            settings.restrictions()
                .isCredentialsDisabled("Mojang", null));
        Assert.assertEquals(3, Rule.CREDENTIALS.update(draft, "valid\n\n["));
        Assert.assertEquals(Rule.CREDENTIALS.defaultText(), Rule.CREDENTIALS.text(draft));
        Assert.assertEquals(0, Rule.CREDENTIALS.update(draft, "  \n"));
        settings.save(draft);
        ClientSettings next = new ClientSettings(instance);
        Assert.assertFalse(
            next.restrictions()
                .isCredentialsDisabled("Mojang", null));
        var restored = next.edit();
        Assert.assertEquals(0, Rule.CREDENTIALS.update(restored, Rule.CREDENTIALS.defaultText()));
        next.save(restored);
        Assert.assertTrue(
            next.restrictions()
                .isCredentialsDisabled(null, "https://ely.by"));
    }

    @Test
    public void manualTypoRestrictsOnlyItsOperationUntilCorrected() throws Exception {
        File instance = temp.newFolder();
        Files.writeString(
            new File(instance, "local.json").toPath(),
            "{\"providerRules\":{\"disableCapeUpload\":[\"test\",\"[\"]}}");
        ClientSettings settings = new ClientSettings(instance);
        var draft = settings.edit();
        Assert.assertEquals(2, Rule.CAPE.invalidLine(draft));
        Assert.assertTrue(
            settings.restrictions()
                .isCapeUploadDisabled("Other", null));
        Assert.assertFalse(
            settings.restrictions()
                .isSkinUploadDisabled("Other", null));
        Assert.assertEquals(0, Rule.CAPE.update(draft, "test"));
        settings.save(draft);
        Assert.assertFalse(
            settings.restrictions()
                .isCapeUploadDisabled("Other", null));
    }

    @Test
    public void failedSaveDoesNotPublishChanges() throws Exception {
        File instance = temp.newFolder();
        ClientSettings settings = new ClientSettings(instance);
        var draft = settings.edit();
        draft.setDebugMode(true);
        Rule.RESET.update(draft, "example");
        File local = new File(instance, "local.json");
        Files.delete(local.toPath());
        Files.createDirectory(local.toPath());
        Assert.assertThrows(IOException.class, () -> settings.save(draft));
        Assert.assertFalse(settings.debug());
        Assert.assertFalse(
            settings.restrictions()
                .isTextureResetDisabled("example", null));
    }
}

package industries.angelic.wawelauth.forge1201;

import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import industries.angelic.wawelauth.wawelcore.identity.ServerNames;
import industries.angelic.wawelauth.wawelcore.util.ProviderEndpoint;
import org.junit.Test;

import static org.junit.Assert.*;

public class ServerProfileTest {
    private static final String ISSUER = "https://example.org/sessionserver";
    private static final String MICROSOFT = ProviderEndpoint.configuredKey("sessionserver.mojang.com");
    private final UUID id = UUID.randomUUID();

    private GameProfile assign(String original, String name, String issuer) {
        return ServerProfile.assigned(new GameProfile(id, original), new ServerNames.Entry(id, issuer, original, name), issuer);
    }

    @Test
    public void ordinaryProfilesStillNeedAnExactMatchWithoutNegotiation() {
        var profile = assign("Alex", "Alex", ISSUER);
        assertFalse(ServerProfile.renamed(profile));
        assertTrue(ServerProfile.matches(profile, false, id, "Alex", ISSUER));
        assertFalse(ServerProfile.matches(profile, true, id, "Other", ISSUER));
        assertFalse(ServerProfile.matches(profile, false, UUID.randomUUID(), "Alex", ISSUER));
    }

    @Test
    public void assignmentNeedsTheChannelAndSelectedIdentityEvenWithoutTextures() {
        var profile = assign("Alex", "Alex_2", ISSUER);
        assertTrue(ServerProfile.matches(profile, true, id, "Alex", ISSUER));
        assertFalse(ServerProfile.matches(profile, false, id, "Alex", ISSUER));
        assertFalse(ServerProfile.matches(profile, true, id, "Alex_2", ISSUER));
        assertFalse(ServerProfile.matches(profile, true, id, "Alex", MICROSOFT));
        assertFalse(ServerProfile.matches(profile, true, UUID.randomUUID(), "Alex", ISSUER));
        profile.getProperties().removeAll(ServerProfile.ISSUER);
        assertFalse(ServerProfile.matches(profile, true, id, "Alex", ISSUER));
    }

    @Test
    public void launcherKeepsItsWorldNameAfterAProviderRename() {
        var profile = assign("NewName", "Alex_2", MICROSOFT);
        assertTrue(ServerProfile.matches(profile, true, id, "NewName", null));
        assertTrue(ServerProfile.matches(profile, true, id, "NewName", MICROSOFT));
        assertFalse(ServerProfile.matches(profile, true, id, "Alex", null));
        assertFalse(ServerProfile.matches(profile, false, id, "NewName", null));
        assertNull(ServerProfile.issuer(profile));
    }

    @Test
    public void onlyTheExactMicrosoftIssuerCanOmitItsHint() {
        var microsoft = assign("Alex", "Alex_2", MICROSOFT);
        for (String issuer : new String[] { MICROSOFT + "/other", MICROSOFT + ":8443", MICROSOFT + ".example.org" }) {
            var other = assign("Alex", "Alex_2", issuer);
            assertEquals(issuer, ServerProfile.issuer(other));
            assertFalse(ServerProfile.matches(other, true, id, "Alex", MICROSOFT));
            assertFalse(ServerProfile.matches(microsoft, true, id, "Alex", issuer));
        }
    }

    @Test
    public void serverReplacesProviderHintsAndKeepsTheOriginalTextureProperty() {
        var verified = new GameProfile(id, "Alex");
        var texture = new Property("textures", "value", "signature");
        verified.getProperties().put("textures", texture);
        verified.getProperties().put(ServerProfile.ISSUER, new Property(ServerProfile.ISSUER, "wrong"));
        verified.getProperties().put(ServerProfile.ORIGINAL, new Property(ServerProfile.ORIGINAL, "Other"));
        var assigned = ServerProfile.assigned(verified, new ServerNames.Entry(id, ISSUER, "Alex", "Alex_2"), ISSUER);
        assertEquals("Alex", ServerProfile.original(assigned, true));
        assertEquals(ISSUER, ServerProfile.issuer(assigned));
        assertSame(texture, assigned.getProperties().get("textures").iterator().next());
        var plain = ServerProfile.assigned(verified, new ServerNames.Entry(id, MICROSOFT, "Alex", "Alex"), MICROSOFT);
        assertFalse(ServerProfile.renamed(plain));
        assertNull(ServerProfile.issuer(plain));
    }

    @Test
    public void localOwnershipUsesThePublicEndpointForSkinsAndRenamedLogins() {
        var verified = new GameProfile(id, "Alex");
        var texture = new Property("textures", "value", "signature");
        verified.getProperties().put("textures", texture);
        for (String name : new String[]{"Alex", "Alex_2"}) {
            var entry = new ServerNames.Entry(id, "local", "Alex", name);
            var assigned = ServerProfile.assigned(verified, entry, ISSUER);
            assertEquals("local", entry.issuer);
            assertEquals(ISSUER, ServerProfile.issuer(assigned));
            assertTrue(ServerProfile.matches(assigned, true, id, "Alex", ISSUER));
            assertSame(texture, assigned.getProperties().get("textures").iterator().next());
        }
    }

    @Test
    public void malformedOrAmbiguousNamesFailClosed() {
        var profile = assign("Alex", "Alex_2", ISSUER);
        profile.getProperties().put(ServerProfile.ORIGINAL, new Property(ServerProfile.ORIGINAL, "Other"));
        assertNull(ServerProfile.original(profile, true));
        assertNull(ServerProfile.original(assign("Invalid name", "Alex", ISSUER), true));
        assertNull(ServerProfile.original(assign("Alex", "01234567890123456", ISSUER), true));
    }
}

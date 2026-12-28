package industries.angelic.wawelauth.wawelclient;

import java.util.UUID;

import net.minecraft.util.Session;

import org.junit.Assert;
import org.junit.Test;

import com.mojang.authlib.GameProfile;

public class ServerPlayerProfileTest {

    @Test
    public void assignedNameOnlyAppliesToTheSameProfileAndThisConnection() {
        UUID id = UUID.randomUUID();
        Session session = new Session("Jack", id.toString(), "fixture", "mojang");
        Assert.assertSame(session, ServerPlayerProfile.playerSession(session, null));
        Assert.assertSame(
            session,
            ServerPlayerProfile.playerSession(session, new GameProfile(UUID.randomUUID(), "Other")));
        Assert.assertSame(session, ServerPlayerProfile.playerSession(session, new GameProfile(id, "Jack")));
        Session player = ServerPlayerProfile.playerSession(session, new GameProfile(id, "Jack_2"));
        Assert.assertEquals("Jack_2", player.getUsername());
        Assert.assertEquals(
            id,
            player.func_148256_e()
                .getId());
        Assert.assertEquals("Jack", session.getUsername());
    }
}

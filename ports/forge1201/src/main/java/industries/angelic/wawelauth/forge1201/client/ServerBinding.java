package industries.angelic.wawelauth.forge1201.client;

import industries.angelic.wawelauth.wawelclient.AccountSelection;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;

/** Only a reference lives in servers.dat. Changing the address invalidates the choice. */
public record ServerBinding(long id, String address, String profile, String issuer, String auth) {
    public interface Entry {
        ServerBinding wawelauth$getBinding();
        void wawelauth$setBinding(ServerBinding binding);
    }

    static ServerBinding of(ServerData server, AccountSelection choice) {
        return new ServerBinding(choice.id, server.ip, choice.profile.toString(), choice.provider.issuer(),
            choice.provider.auth());
    }

    AccountSelection resolve(AccountStore store, ServerData server) {
        return AccountSelection.restore(store, id, server.ip, address, profile, issuer, auth);
    }

    public void write(CompoundTag tag) {
        tag.putLong("wawelAccountId", id);
        tag.putString("wawelOriginalServerIp", address);
        tag.putString("wawelProfile", profile);
        tag.putString("wawelIssuer", issuer);
        tag.putString("wawelAuthUrl", auth);
    }

    public static ServerBinding read(CompoundTag tag) {
        if (!tag.contains("wawelAccountId")) return null;
        return new ServerBinding(tag.getLong("wawelAccountId"), tag.getString("wawelOriginalServerIp"),
            tag.getString("wawelProfile"), tag.getString("wawelIssuer"), tag.getString("wawelAuthUrl"));
    }
}

package industries.angelic.wawelauth.forge1201.client;

import java.util.Optional;

import industries.angelic.wawelauth.wawelclient.AccountSelection;
import net.minecraft.client.User;

/** Minecraft's connection-local view of a WA selection. */
public final class ClientAccount {
    final AccountSelection selection;
    private final User identity;

    ClientAccount(AccountSelection selection) {
        this.selection = selection;
        identity = new User(selection.name, selection.profile.toString(), "", Optional.empty(),
            Optional.empty(), selection.offline() ? User.Type.LEGACY : User.Type.MOJANG);
    }

    public User identity() {
        return identity;
    }

    public boolean offline() {
        return selection.offline();
    }

    public String issuer() {
        return selection.issuer();
    }
}

package industries.angelic.wawelauth.mc1201.client;

import java.util.Optional;

import industries.angelic.wawelauth.wawelclient.AccountSelection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

/** Minecraft's connection-local view of a WA selection. */
public final class ClientAccount {
    final AccountSelection selection;
    private final User identity;
    private final boolean nativeChat;
    private final boolean nativeSession;

    ClientAccount(AccountSelection selection, User launcher) {
        this(selection, launcher, false);
    }

    ClientAccount(AccountSelection selection, User launcher, boolean nativeSession) {
        this.nativeSession = nativeSession;
        nativeChat = ChatPolicy.nativeProfile(selection, launcher);
        this.selection = selection;
        identity = new User(selection.name, selection.profile.toString(), "", Optional.empty(),
            Optional.empty(), selection.offline() ? User.Type.LEGACY : User.Type.MOJANG);
    }

    public User identity() {
        return identity;
    }

    public boolean nativeSession() {
        return nativeSession;
    }

    public boolean nativeChat() {
        return nativeChat;
    }

    public boolean offline() {
        return selection.offline();
    }

    public String issuer() {
        return selection.issuer();
    }
}

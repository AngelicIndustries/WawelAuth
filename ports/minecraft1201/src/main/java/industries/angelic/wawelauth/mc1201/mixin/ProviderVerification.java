package industries.angelic.wawelauth.mc1201.mixin;

import java.net.InetAddress;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.exceptions.AuthenticationUnavailableException;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import industries.angelic.wawelauth.mc1201.ServerRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The anonymous authenticator runs after Minecraft validates the encrypted challenge. */
@Mixin(targets = "net.minecraft.server.network.ServerLoginPacketListenerImpl$1")
abstract class ProviderVerification {
    @Redirect(method = "run", require = 1, allow = 1, at = @At(value = "INVOKE",
        target = "Lcom/mojang/authlib/minecraft/MinecraftSessionService;hasJoinedServer(Lcom/mojang/authlib/GameProfile;Ljava/lang/String;Ljava/net/InetAddress;)Lcom/mojang/authlib/GameProfile;"))
    private GameProfile wawelauth$verify(MinecraftSessionService vanilla, GameProfile requested, String serverId,
                                         InetAddress address) throws AuthenticationUnavailableException {
        var directory = ServerRuntime.directory();
        return directory == null ? vanilla.hasJoinedServer(requested, serverId, address)
            : directory.verify(requested.getName(), serverId, address);
    }
}

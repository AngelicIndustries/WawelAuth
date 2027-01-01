// Adapted from AngelLib MixinNetworkSystemPortUnification (2157406, LGPL-3.0).
package industries.angelic.wawelauth.mixins.early.network;

import net.minecraft.network.NetworkManager;
import net.minecraft.network.NetworkSystem;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import industries.angelic.wawelauth.wawelcore.config.ServerConfig;
import industries.angelic.wawelauth.wawelnet.GameNetwork;
import industries.angelic.wawelauth.wawelnet.HttpRequestHandler;
import industries.angelic.wawelauth.wawelnet.ProtocolSwitchHandler;
import industries.angelic.wawelauth.wawelserver.WawelServer;
import io.netty.channel.Channel;

/**
 * Targets the anonymous ChannelInitializer inside NetworkSystem.addLanEndpoint
 * so the vanilla and FML pipeline setup runs untouched and we only prepend
 * the protocol switch handler afterwards.
 */
@Mixin(targets = "net.minecraft.network.NetworkSystem$1")
public abstract class MixinGamePort {

    // Synthetic this$0 has no SRG mapping; skip remapping and match by alias.
    @Shadow(remap = false, aliases = { "this$0", "field_151264_a" })
    @Final
    private NetworkSystem networkSystem;

    @Inject(method = "initChannel(Lio/netty/channel/Channel;)V", at = @At("TAIL"), remap = false, require = 1)
    private void wawelauth$addProtocolSwitch(Channel channel, CallbackInfo ci) {
        ServerConfig.Http http = GameNetwork.standaloneHttp();
        if (http == null) {
            return;
        }

        ProtocolSwitchHandler.install(
            channel,
            ((AccessorNetworkSystem) this.networkSystem).wawelauth$getNetworkManagers(),
            NetworkManager.class,
            http,
            false,
            () -> new HttpRequestHandler(WawelServer.instance()));
    }
}

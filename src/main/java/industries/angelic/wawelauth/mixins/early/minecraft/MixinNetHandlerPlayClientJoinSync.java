package industries.angelic.wawelauth.mixins.early.minecraft;

import java.util.Map;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.S01PacketJoinGame;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.network.play.server.S3FPacketCustomPayload;
import net.minecraft.util.ChatComponentTranslation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.google.gson.JsonObject;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import cpw.mods.fml.common.network.handshake.NetworkDispatcher;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.client.gui.PluginLoginControls;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding.Assistance;
import industries.angelic.wawelauth.client.skin.sync.ClientSkinSync;
import industries.angelic.wawelauth.wawelclient.ConnectionProviderCache;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.JoinDimension;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.SessionBridge;
import industries.angelic.wawelauth.wawelclient.WawelClient;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.http.JoinAddressFallback;
import industries.angelic.wawelauth.wawelcore.ping.PlayerProviderSyncPayload;
import industries.angelic.wawelauth.wawelcore.ping.WawelCapabilitySyncPayload;
import industries.angelic.wawelauth.wawelcore.skin.SkinPartFlags;

@Mixin(NetHandlerPlayClient.class)
public class MixinNetHandlerPlayClientJoinSync implements PluginLoginControls.Connection {

    @Unique
    private PluginLoginControls.Hints wawelauth$hints;

    @Override
    public PluginLoginControls.Hints wawelauth$pluginLoginHints() {
        return wawelauth$hints;
    }

    @Inject(method = "handleChat", at = @At("HEAD"), cancellable = true)
    private void wawelauth$checkPrompt(S02PacketChat packet, CallbackInfo ci) {
        if (wawelauth$hints != null && wawelauth$hints.receive(packet.func_148915_c())) ci.cancel();
    }

    @Unique
    private boolean wawelauth$reminderChecked;

    // Forge 1614 uses the full dimension for WorldClient, then assigns the signed S01 byte to the player.
    // Another coremod may already replace the packet read entirely.
    @ModifyExpressionValue(
        method = "handleJoinGame",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/network/play/server/S01PacketJoinGame;func_149194_f()I"),
        require = 0,
        allow = 1)
    private int wawelauth$joinDimension(int current, S01PacketJoinGame packet) {
        NetHandlerPlayClient handler = (NetHandlerPlayClient) (Object) this;
        NetworkDispatcher dispatcher = NetworkDispatcher.get(handler.getNetworkManager());
        return dispatcher == null ? current : JoinDimension.resolve(current, dispatcher.getOverrideDimension(packet));
    }

    @Inject(method = "handleJoinGame", at = @At("RETURN"))
    private void wawelauth$showServerLoginReminder(S01PacketJoinGame packet, CallbackInfo ci) {
        PluginLoginControls.Hints previous = wawelauth$hints;
        wawelauth$hints = null;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.isSingleplayer() || mc.thePlayer == null || mc.getNetHandler() != (Object) this) return;
        ServerData server = mc.func_147104_D();
        if (!(server instanceof IServerDataExt ext)) return;
        ServerLoginBinding login = ext.getWawelServerLogin();
        Assistance mode = Assistance.current(login, server.serverIP);
        if (mode != Assistance.OFF) wawelauth$hints = new PluginLoginControls.Hints(mc, server, mode, previous);
        if (wawelauth$reminderChecked) return;
        wawelauth$reminderChecked = true;
        if (login != null && login.reminderKey != null && login.matches(server.serverIP))
            mc.thePlayer.addChatMessage(new ChatComponentTranslation(login.reminderKey));
    }

    @Inject(method = "handleCustomPayload", at = @At("HEAD"), cancellable = true)
    private void wawelauth$handleJoinCapabilities(S3FPacketCustomPayload packetIn, CallbackInfo ci) {
        String channel = packetIn.func_149169_c();

        if (WawelCapabilitySyncPayload.CHANNEL.equals(channel)) {
            wawelauth$handleCapabilities(packetIn, ci);
            return;
        }

        if (PlayerProviderSyncPayload.CHANNEL.equals(channel)) {
            wawelauth$handlePlayerProviders(packetIn, ci);
            return;
        }

        if (SkinPartFlags.CHANNEL.equals(channel)) {
            ClientSkinSync.onServerProtocol(packetIn.func_149168_d());
            ci.cancel();
        }
    }

    @Unique
    private void wawelauth$handleCapabilities(S3FPacketCustomPayload packetIn, CallbackInfo ci) {
        JsonObject payload = WawelCapabilitySyncPayload.decodePayload(packetIn.func_149168_d());
        if (payload == null) {
            WawelAuth.LOG.warn("[JoinSync] Received invalid {} payload", WawelCapabilitySyncPayload.CHANNEL);
            ci.cancel();
            return;
        }

        ServerCapabilities capabilities = ServerCapabilities.fromPayload(payload, System.currentTimeMillis());
        ServerData serverData = Minecraft.getMinecraft()
            .func_147104_D();
        String serverLabel = serverData != null ? serverData.serverIP : "(unknown)";

        if (serverData instanceof IServerDataExt ext) {
            ext.setWawelCapabilities(capabilities);
            ServerBindingPersistence.persistLocalAuthMetadata(serverData, capabilities);
        }
        if (serverData != null && capabilities.isLocalAuthSupported()) {
            JoinAddressFallback.register(capabilities.getLocalAuthApiRoot(), serverData.serverIP);
        }

        WawelClient client = WawelClient.instance();
        if (client != null) {
            SessionBridge bridge = client.getSessionBridge();
            bridge.applyServerCapabilities(capabilities);
            java.util.List<industries.angelic.wawelauth.wawelclient.data.ClientProvider> trusted = bridge
                .getTrustedProviders();
            client.getConnectionProviderCache()
                .setProviders(trusted);
            client.getConnectionProviderCache()
                .setServerNameLookup(
                    payload.has(WawelCapabilitySyncPayload.KEY_NAME_LOOKUP)
                        && payload.get(WawelCapabilitySyncPayload.KEY_NAME_LOOKUP)
                            .isJsonPrimitive()
                        && payload.get(WawelCapabilitySyncPayload.KEY_NAME_LOOKUP)
                            .getAsBoolean());

            // Log each trusted provider with key availability
            for (industries.angelic.wawelauth.wawelclient.data.ClientProvider tp : trusted) {
                boolean hasKey = tp.getPublicKeyBase64() != null && !tp.getPublicKeyBase64()
                    .trim()
                    .isEmpty();
                WawelAuth.LOG.info(
                    "[JoinSync] Trusted provider: name='{}' session='{}' hasKey={}",
                    tp.getName(),
                    tp.getSessionServerUrl(),
                    hasKey);
            }
        }

        WawelAuth.LOG.info(
            "[JoinSync] Received {} from {} (advertised={}, localAuth={}, authUrls={}, fallbackProviders={}, skinDomains={})",
            WawelCapabilitySyncPayload.CHANNEL,
            serverLabel,
            capabilities.isWawelAuthAdvertised(),
            capabilities.isLocalAuthSupported(),
            capabilities.getAcceptedAuthServerUrls()
                .size(),
            capabilities.getAcceptedProviders()
                .size(),
            capabilities.getLocalAuthSkinDomains()
                .size());
        WawelAuth.debug("[JoinSync] Raw payload: " + capabilities.getRawPayloadJson());
        ci.cancel();
    }

    @Unique
    private void wawelauth$handlePlayerProviders(S3FPacketCustomPayload packetIn, CallbackInfo ci) {
        Map<UUID, String> playerProviders = PlayerProviderSyncPayload.decode(packetIn.func_149168_d());
        if (playerProviders.isEmpty()) {
            ci.cancel();
            return;
        }

        WawelClient client = WawelClient.instance();
        if (client == null) {
            ci.cancel();
            return;
        }

        ConnectionProviderCache cache = client.getConnectionProviderCache();
        int associated = 0;
        for (Map.Entry<UUID, String> entry : playerProviders.entrySet()) {
            ClientProvider provider = cache.findBySessionServerUrl(entry.getValue());
            if (provider != null) {
                cache.associatePlayer(entry.getKey(), provider);
                associated++;
            } else {
                WawelAuth.debug(
                    "[JoinSync] No matching provider for player " + entry.getKey()
                        + " with session URL "
                        + entry.getValue());
            }
        }

        WawelAuth.debug(
            "[JoinSync] Received " + PlayerProviderSyncPayload.CHANNEL
                + " with "
                + playerProviders.size()
                + " entries, associated "
                + associated);
        ci.cancel();
    }
}

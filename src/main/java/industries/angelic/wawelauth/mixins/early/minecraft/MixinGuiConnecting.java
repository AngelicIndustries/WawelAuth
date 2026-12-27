package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerData;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelclient.IServerDataExt;
import industries.angelic.wawelauth.wawelclient.ServerBindingPersistence;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.SessionBridge;
import industries.angelic.wawelauth.wawelclient.WawelClient;

@Mixin(GuiConnecting.class)
public class MixinGuiConnecting {

    /**
     * Swap the Minecraft session to the per-server selected account
     * before the connection thread starts.
     * <p>
     * At this point, Minecraft.func_147104_D() returns the current ServerData
     * (set by the constructor before calling func_146367_a).
     * The session swap is synchronous: Thread.start() at the end of
     * func_146367_a provides happens-before visibility to the new thread.
     */
    @Inject(method = "func_146367_a", at = @At("HEAD")) // GuiConnecting.connect
    private void wawelauth$onConnect(String ip, int port, CallbackInfo ci) {
        WawelClient client = WawelClient.instance();
        if (client == null) return;
        SessionBridge bridge = client.getSessionBridge();

        ServerData serverData = Minecraft.getMinecraft()
            .func_147104_D(); // Minecraft.getCurrentServerData
        if (serverData == null) {
            bridge.clearActiveAccount();
            return;
        }

        IServerDataExt ext = (IServerDataExt) serverData;
        ServerCapabilities capabilities = ext.getWawelCapabilities();
        long boundId = ext.getWawelAccountId();
        // If the binding disappeared after the FML prompt, do not silently substitute a different account.
        if (ServerBindingPersistence.clearMissingBinding(serverData, client.getAccountManager())) {
            bridge.clearActiveAccount();
            WawelAuth.LOG.warn("Cleared stale account binding {} for server '{}'", boundId, serverData.serverIP);
            return;
        }
        long accountId = bridge.chooseAccount(boundId, capabilities).accountId;
        if (accountId < 0) {
            bridge.clearActiveAccount();
            WawelAuth.debug("No bound/auto-selected WawelAuth account for server, restored original session");
            return;
        }
        bridge.activateAccount(accountId);
        bridge.applyServerCapabilities(capabilities);
        if (boundId < 0) {
            WawelAuth.debug(
                "Auto-selected account " + accountId + " for server " + serverData.serverIP + " (non-persistent)");
        }
    }
}

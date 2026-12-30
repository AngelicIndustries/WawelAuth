package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.server.management.ServerConfigurationManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelserver.ProxyBackend;

@Mixin(ServerConfigurationManager.class)
public abstract class MixinBackendAdmission implements ProxyBackend.Guard {

    @Inject(method = "initializeConnectionToPlayer", at = @At("HEAD"), remap = false, cancellable = true, require = 1)
    private void wawelauth$confirmTransfer(NetworkManager connection, EntityPlayerMP player,
        NetHandlerPlayServer handler, CallbackInfo ci) {
        if (!ProxyBackend.admit((ServerConfigurationManager) (Object) this, connection, player, handler)) ci.cancel();
    }

    @Inject(method = "getPlayerNBT", at = @At("HEAD"), remap = false, cancellable = true, require = 1)
    private void wawelauth$dimension(EntityPlayerMP player, CallbackInfoReturnable<NBTTagCompound> ci) {
        if (!ProxyBackend.readDimension(player.getGameProfile())) ci.setReturnValue(null);
    }

    @Inject(method = "readPlayerDataFromFile", at = @At("HEAD"), require = 1)
    private void wawelauth$beforeRead(EntityPlayerMP player, CallbackInfoReturnable<NBTTagCompound> ci) {
        WawelAuth.LOG.info("[Backend] Loading data for {}", player.getCommandSenderName());
    }
}

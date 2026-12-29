package industries.angelic.wawelauth.mixins.late.galacticraft;

import net.minecraft.nbt.NBTTagCompound;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import industries.angelic.wawelauth.compat.GalacticraftSaves;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(targets = "micdoodle8.mods.galacticraft.core.command.GCInvSaveData", remap = false)
public abstract class MixinGCInvSaveData {

    @Unique
    private GalacticraftSaves wawelauth$inventory;

    @Inject(method = { "func_76184_a", "readFromNBT" }, at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void wawelauth$read(NBTTagCompound tag, CallbackInfo ci) {
        if (WawelServer.instance() == null) return;
        wawelauth$inventory = new GalacticraftSaves();
        wawelauth$inventory.read(tag, AccessorCommandGCInv.wawelauth$saves());
        ci.cancel();
    }

    @Inject(method = { "func_76187_b", "writeToNBT" }, at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void wawelauth$write(NBTTagCompound tag, CallbackInfo ci) {
        // MapStorage can flush after the server module has shut down.
        if (wawelauth$inventory == null) {
            if (WawelServer.instance() == null) return;
            wawelauth$inventory = new GalacticraftSaves();
        }
        wawelauth$inventory.write(tag, AccessorCommandGCInv.wawelauth$saves());
        ci.cancel();
    }
}

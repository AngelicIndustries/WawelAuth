package industries.angelic.wawelauth.mixins.late.ftbutilities;

import java.io.File;

import net.minecraft.entity.player.EntityPlayerMP;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelserver.ProviderQualifiedPlayerLookup;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(
    targets = { "ftb.utils.mod.cmd.admin.CmdPlayerLM$CmdSaveInv", "ftb.utils.mod.cmd.admin.CmdPlayerLM$CmdLoadInv" },
    remap = false)
public abstract class MixinInventoryCommand {

    // LMWorld's first matching name can belong to an offline player. Both commands require a live target.
    @ModifyArg(
        method = "onCommand",
        at = @At(
            value = "INVOKE",
            target = "Lftb/utils/world/LMPlayerServer;get(Ljava/lang/Object;)Lftb/utils/world/LMPlayerServer;"),
        index = 0,
        require = 1,
        allow = 1)
    private Object wawelauth$inventoryTarget(Object input) {
        if (WawelServer.instance() == null || !(input instanceof String name)) return input;
        EntityPlayerMP player = ProviderQualifiedPlayerLookup.qualifiedCommandPlayer(name);
        if (player == null) player = ProviderQualifiedPlayerLookup.findOnlinePlayerByName(name);
        return player == null ? input : player.getUniqueID();
    }

    @ModifyExpressionValue(
        method = "onCommand",
        at = @At(value = "NEW", target = "java/io/File"),
        require = 1,
        allow = 1)
    private File wawelauth$inventoryFile(File original, @Local EntityPlayerMP target,
        @Local(argsOnly = true) String[] args) {
        // FTB deliberately shares custom/<label>.dat between players when a label is supplied.
        if (WawelServer.instance() == null || args.length == 2) return original;
        File owned = new File(original.getParentFile(), target.getUniqueID() + ".dat");
        if (!owned.exists() && original.isFile()) {
            WawelAuth.LOG.warn(
                "Unclaimed name-only FTB Utilities inventory {}. File left untouched. Verify the previous owner before migrating to {}.",
                original,
                owned);
        }
        return owned;
    }
}

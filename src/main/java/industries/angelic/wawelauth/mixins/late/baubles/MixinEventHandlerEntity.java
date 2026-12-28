package industries.angelic.wawelauth.mixins.late.baubles;

import java.io.File;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.compat.PlayerStorageKey;
import industries.angelic.wawelauth.wawelserver.WawelServer;

@Pseudo
@Mixin(targets = "baubles.common.event.EventHandlerEntity", remap = false)
public abstract class MixinEventHandlerEntity {

    @Inject(method = "playerLoadDo", at = @At("HEAD"), require = 1)
    private void wawelauth$warnAboutLegacyEquipment(EntityPlayer player, File directory, Boolean creative,
        CallbackInfo ci) {
        if (WawelServer.instance() == null) return;
        String id = player.getUniqueID()
            .toString();
        if (new File(directory, id + ".baub").isFile() || new File(directory, id + ".baubback").isFile()) return;
        String name = player.getCommandSenderName();
        if (!name.equals(new File(name).getName())) return;
        if (new File(directory, name + ".baub").isFile() || new File(directory, name + ".baubback").isFile()) {
            WawelAuth.LOG.warn(
                "Unclaimed name-only Baubles equipment for {} in {}. Files left untouched. Verify the previous owner before migrating to UUID filenames.",
                name,
                directory);
        }
    }

    // Keep primary and backup on the same UUID stem, including Baubles' old UUID migration path.
    @ModifyArg(
        method = { "playerLoadDo", "playerSaveDo" },
        at = @At(
            value = "INVOKE",
            target = "Lbaubles/common/event/EventHandlerEntity;getPlayerFile(Ljava/lang/String;Ljava/io/File;Ljava/lang/String;)Ljava/io/File;"),
        index = 2,
        require = 6)
    private String wawelauth$fileOwner(String name, @Local(argsOnly = true) EntityPlayer player) {
        return PlayerStorageKey.key(player, name);
    }
}

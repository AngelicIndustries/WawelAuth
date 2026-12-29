package industries.angelic.wawelauth.mixins.late.thaumcraft;

import net.minecraftforge.event.entity.player.PlayerEvent.LoadFromFile;
import net.minecraftforge.event.entity.player.PlayerEvent.SaveToFile;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;

import industries.angelic.wawelauth.compat.PlayerStorageKey;

@Pseudo
@Mixin(targets = "thaumcraft.common.lib.events.EventHandlerEntity", remap = false)
public abstract class MixinPlayerFiles {

    // The first file check must see Forge's UUID file before the mod tries to convert and delete it.
    @ModifyArg(
        method = "playerLoad",
        at = @At(
            value = "INVOKE",
            target = "Lthaumcraft/common/lib/events/EventHandlerEntity;getPlayerFile(Ljava/lang/String;Ljava/io/File;Ljava/lang/String;)Ljava/io/File;"),
        index = 2,
        require = 2,
        allow = 2)
    private String wawelauth$loadKey(String name, @Local(argsOnly = true) LoadFromFile event) {
        return PlayerStorageKey.key(event.entityPlayer, name);
    }

    @ModifyArg(
        method = "playerSave",
        at = @At(
            value = "INVOKE",
            target = "Lthaumcraft/common/lib/events/EventHandlerEntity;getPlayerFile(Ljava/lang/String;Ljava/io/File;Ljava/lang/String;)Ljava/io/File;"),
        index = 2,
        require = 2,
        allow = 2)
    private String wawelauth$saveKey(String name, @Local(argsOnly = true) SaveToFile event) {
        return PlayerStorageKey.key(event.entityPlayer, name);
    }

    @ModifyExpressionValue(
        method = "playerLoad",
        slice = @Slice(
            from = @At(
                value = "INVOKE",
                target = "Lthaumcraft/common/lib/events/EventHandlerEntity;getLegacyPlayerFile(Lnet/minecraft/entity/player/EntityPlayer;)Ljava/io/File;")),
        at = @At(value = "INVOKE", target = "Ljava/io/File;exists()Z"),
        require = 1,
        allow = 1)
    private boolean wawelauth$legacyExists(boolean exists, @Local(argsOnly = true) LoadFromFile event) {
        return PlayerStorageKey.allowLegacyImport(exists, event, "Thaumcraft", "thaum");
    }
}

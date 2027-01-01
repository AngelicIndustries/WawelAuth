package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.wawelclient.WorldAuthSettings;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.storage.LevelResource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Let vanilla load playerdata when level.dat belongs to a different host. */
@Mixin(value = PlayerList.class, remap = false)
abstract class WorldHostData {
    @ModifyVariable(method = {"load", "m_11224_"}, at = @At("STORE"), ordinal = 0, allow = 1)
    private CompoundTag wawelauth$host(CompoundTag tag, ServerPlayer player) {
        if (tag == null || !tag.hasUUID("UUID") || !player.server.isSingleplayer()) return tag;
        var world = player.server.getWorldPath(LevelResource.ROOT).toFile();
        return WorldAuthSettings.hasDifferentHost(world, tag.getUUID("UUID"), player.getUUID()) ? null : tag;
    }
}

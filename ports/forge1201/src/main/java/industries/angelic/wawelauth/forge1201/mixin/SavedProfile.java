package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.forge1201.ForgeAdminHost;
import net.minecraft.server.players.StoredUserEntry;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = StoredUserEntry.class, remap = false)
abstract class SavedProfile implements ForgeAdminHost.SavedEntry {
    @Shadow(aliases = "f_11369_") @Final private Object user;

    @Override public Object wawelauth$profile() { return user; }
}

package industries.angelic.wawelauth.mc1201.mixin;

import industries.angelic.wawelauth.mc1201.ServerAdminHost;
import net.minecraft.server.players.StoredUserEntry;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(StoredUserEntry.class)
abstract class SavedProfile implements ServerAdminHost.SavedEntry {
    @Shadow(aliases = "f_11369_") @Final private Object user;

    @Override public Object wawelauth$profile() { return user; }
}

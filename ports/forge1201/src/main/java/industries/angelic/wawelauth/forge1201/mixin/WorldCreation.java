package industries.angelic.wawelauth.forge1201.mixin;

import java.util.Optional;

import industries.angelic.wawelauth.forge1201.client.WorldAccounts;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CreateWorldScreen.class, remap = false)
abstract class WorldCreation implements WorldAccounts.Creation {
    @Unique private final WorldAccounts wawelauth$pending = new WorldAccounts(null);

    public WorldAccounts wawelauth$choice() {
        return wawelauth$pending;
    }

    @Inject(method = {"createNewWorldDirectory", "m_232868_"}, at = @At("RETURN"))
    private void wawelauth$created(CallbackInfoReturnable<Optional<LevelStorageAccess>> ci) {
        ci.getReturnValue().ifPresent(access -> wawelauth$pending.created(access.getLevelPath(LevelResource.ROOT).toFile()));
    }
}

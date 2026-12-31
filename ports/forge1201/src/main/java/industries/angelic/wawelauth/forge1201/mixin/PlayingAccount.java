package industries.angelic.wawelauth.forge1201.mixin;

import com.mojang.authlib.properties.PropertyMap;
import industries.angelic.wawelauth.forge1201.client.ClientAccounts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Follow the live player connection. Disconnecting restores the unmodified launcher immediately. */
@Mixin(value = Minecraft.class, remap = false)
abstract class PlayingAccount {
    @Inject(method = {"getUser", "m_91094_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$user(CallbackInfoReturnable<User> ci) {
        var account = ClientAccounts.playing((Minecraft) (Object) this);
        if (account != null) ci.setReturnValue(account.identity());
    }

    @Inject(method = {"getProfileProperties", "m_91095_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$properties(CallbackInfoReturnable<PropertyMap> ci) {
        var mc = (Minecraft) (Object) this;
        if (ClientAccounts.playing(mc) != null) ci.setReturnValue(mc.getConnection().getLocalGameProfile().getProperties());
    }

    @Inject(method = {"getProfileKeyPairManager", "m_231465_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$keys(CallbackInfoReturnable<ProfileKeyPairManager> ci) {
        // External Yggdrasil accounts have no Microsoft chat key. Never sign as the launcher account.
        if (ClientAccounts.playing((Minecraft) (Object) this) != null) ci.setReturnValue(ProfileKeyPairManager.EMPTY_KEY_MANAGER);
    }
}

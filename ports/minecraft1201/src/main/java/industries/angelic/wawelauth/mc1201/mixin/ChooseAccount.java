package industries.angelic.wawelauth.mc1201.mixin;

import industries.angelic.wawelauth.mc1201.client.ClientAccounts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ConnectScreen.class)
abstract class ChooseAccount {
    // Before the first hello, including direct joins which never opened the picker.
    @Inject(method = {"startConnecting", "m_278792_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private static void wawelauth$choose(Screen parent, Minecraft game, ServerAddress address, ServerData server,
                                           boolean quickPlay, CallbackInfo ci) {
        if (ClientAccounts.promptForAccount(parent, game, address, server, quickPlay)) ci.cancel();
    }
}

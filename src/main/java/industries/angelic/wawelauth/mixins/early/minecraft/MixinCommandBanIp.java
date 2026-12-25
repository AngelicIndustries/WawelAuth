package industries.angelic.wawelauth.mixins.early.minecraft;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.server.CommandBanIp;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import industries.angelic.wawelauth.wawelserver.FallbackWhitelistLookup;
import industries.angelic.wawelauth.wawelserver.ProviderQualifiedPlayerLookup;

/** {@code name@provider} in /ban-ip. Goes first, as AngelLib takes anything with a dot, such as Ely.by, for an IP. */
@Mixin(CommandBanIp.class)
public abstract class MixinCommandBanIp extends CommandBase {

    @Shadow
    protected abstract void func_147210_a(ICommandSender sender, String ip, String reason);

    @Inject(method = "processCommand", at = @At("HEAD"), cancellable = true)
    private void wawelauth$banQualifiedPlayer(ICommandSender sender, String[] args, CallbackInfo ci) {
        if (args.length == 0 || !FallbackWhitelistLookup.isQualifiedProviderUsername(args[0])) return;
        String ip = ProviderQualifiedPlayerLookup.requireQualifiedPlayer(args[0])
            .getPlayerIP();
        String reason = args.length < 2 ? null : func_147178_a(sender, args, 1).getUnformattedText();
        func_147210_a(sender, ip, reason);
        ci.cancel();
    }
}

package industries.angelic.wawelauth.mixins.early.minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.command.CommandHandler;
import net.minecraft.command.ICommandSender;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import industries.angelic.wawelauth.wawelserver.QualifiedNameCompletion;

/** Completes the provider once an op has typed {@code name@}. */
@Mixin(CommandHandler.class)
public abstract class MixinCommandHandler {

    @Shadow
    public abstract Map<?, ?> getCommands();

    @Inject(
        method = "getPossibleCommands(Lnet/minecraft/command/ICommandSender;Ljava/lang/String;)Ljava/util/List;",
        at = @At("RETURN"),
        cancellable = true)
    private void wawelauth$completeProvider(ICommandSender sender, String input,
        CallbackInfoReturnable<List<String>> cir) {
        List<String> qualified = QualifiedNameCompletion.complete(sender, getCommands(), input);
        if (qualified.isEmpty()) return;
        List<String> suggestions = cir.getReturnValue() == null ? new ArrayList<>()
            : new ArrayList<>(cir.getReturnValue());
        for (String value : qualified) if (!suggestions.contains(value)) suggestions.add(value);
        cir.setReturnValue(suggestions);
    }
}

package industries.angelic.wawelauth.forge1201.mixin;

import java.util.List;

import industries.angelic.wawelauth.forge1201.QualifiedCommands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Both entity and player arguments use findPlayers for literal player names. */
@Mixin(value = EntitySelector.class, remap = false)
abstract class QualifiedPlayerTarget {
    @Shadow(aliases = "f_121120_") @Final private String playerName;

    @Inject(method = {"findPlayers", "m_121166_"}, at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$target(CommandSourceStack source, CallbackInfoReturnable<List<ServerPlayer>> ci) {
        if (playerName == null || !QualifiedCommands.suffix(playerName)) return;
        var commands = QualifiedCommands.active();
        if (commands == null) return;
        var match = commands.online(source.getServer().getPlayerList(), playerName);
        ci.setReturnValue(match == null ? List.of() : List.of(match));
    }
}

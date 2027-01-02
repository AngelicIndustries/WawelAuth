package industries.angelic.wawelauth.mc1201.mixin;

import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import industries.angelic.wawelauth.mc1201.QualifiedCommands;
import industries.angelic.wawelauth.mc1201.ServerPlatform;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityArgument.class)
abstract class QualifiedPlayerSuggestions {
    @Inject(method = "listSuggestions", at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$suggest(CommandContext<?> context, SuggestionsBuilder builder,
                                    CallbackInfoReturnable<CompletableFuture<Suggestions>> ci) {
        if (!QualifiedCommands.suffix(builder.getRemaining())) return;
        if (context.getSource() instanceof CommandSourceStack server) {
            var commands = QualifiedCommands.active();
            if (commands != null) ci.setReturnValue(commands.suggestOnline(server.getServer().getPlayerList(), builder));
        } else if (context.getSource() instanceof SharedSuggestionProvider client
            && ServerPlatform.remoteNames()) {
            ci.setReturnValue(client.customSuggestion(context));
        }
    }
}

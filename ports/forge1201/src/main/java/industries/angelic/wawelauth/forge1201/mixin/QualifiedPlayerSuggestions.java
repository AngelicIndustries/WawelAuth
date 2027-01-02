package industries.angelic.wawelauth.forge1201.mixin;

import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import industries.angelic.wawelauth.forge1201.QualifiedCommands;
import industries.angelic.wawelauth.forge1201.client.ClientAccounts;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntityArgument.class, remap = false)
abstract class QualifiedPlayerSuggestions {
    @Inject(method = "listSuggestions", at = @At("HEAD"), cancellable = true, allow = 1)
    private void wawelauth$suggest(CommandContext<?> context, SuggestionsBuilder builder,
                                    CallbackInfoReturnable<CompletableFuture<Suggestions>> ci) {
        if (!QualifiedCommands.suffix(builder.getRemaining())) return;
        if (context.getSource() instanceof CommandSourceStack server) {
            var commands = QualifiedCommands.active();
            if (commands != null) ci.setReturnValue(commands.suggestOnline(server.getServer().getPlayerList(), builder));
        } else if (context.getSource() instanceof SharedSuggestionProvider client
            && FMLEnvironment.dist.isClient() && ClientAccounts.remoteNames()) {
            ci.setReturnValue(client.customSuggestion(context));
        }
    }
}

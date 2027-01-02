package industries.angelic.wawelauth.forge1201.mixin;

import java.util.Collection;
import java.util.List;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import industries.angelic.wawelauth.forge1201.WawelForge;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Resolve literal player arguments at execution time, after vanilla parsing and permission checks. */
@Mixin(value = GameProfileArgument.class, remap = false)
abstract class CommandProfiles {
    @Inject(method = {"getGameProfiles", "m_94590_"}, at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void wawelauth$assigned(CommandContext<CommandSourceStack> context, String argument,
                                            CallbackInfoReturnable<Collection<GameProfile>> cir)
        throws CommandSyntaxException {
        var directory = WawelForge.directory();
        if (directory == null || !context.getSource().getServer().isDedicatedServer()) return;
        if (context.getArgument(argument, GameProfileArgument.Result.class) instanceof GameProfileArgument.SelectorResult) return;
        for (var parsed : context.getNodes()) {
            if (!(parsed.getNode() instanceof ArgumentCommandNode<?, ?> node)
                || !argument.equals(node.getName()) || !(node.getType() instanceof GameProfileArgument)) continue;
            // The profile cache has no issuer and may contain a previous owner's UUID.
            String literal = parsed.getRange().get(context.getInput());
            var profile = directory.assignedProfile(literal);
            if (profile == null) throw GameProfileArgument.ERROR_UNKNOWN_PLAYER.create();
            cir.setReturnValue(List.of(profile));
            return;
        }
    }
}

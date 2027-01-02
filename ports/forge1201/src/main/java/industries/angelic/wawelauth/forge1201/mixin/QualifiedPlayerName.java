package industries.angelic.wawelauth.forge1201.mixin;

import industries.angelic.wawelauth.forge1201.QualifiedCommands;
import industries.angelic.wawelauth.forge1201.client.ClientAccounts;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla already validated the username. Consume the suffix without changing selector or UUID syntax. */
@Mixin(value = EntitySelectorParser.class, remap = false)
abstract class QualifiedPlayerName {
    @Shadow(aliases = "f_121173_") private String playerName;

    @Inject(method = {"parseNameOrUUID", "m_121304_"}, at = @At("RETURN"), allow = 1)
    private void wawelauth$suffix(CallbackInfo ci) {
        var reader = ((EntitySelectorParser) (Object) this).getReader();
        if (playerName == null || !reader.canRead(2) || reader.peek() != '@' || reader.peek(1) == ' ') return;
        if (QualifiedCommands.active() == null && !(FMLEnvironment.dist.isClient() && ClientAccounts.remoteNames())) return;
        int start = reader.getCursor();
        while (reader.canRead() && reader.peek() != ' ') reader.skip();
        playerName += reader.getString().substring(start, reader.getCursor());
    }
}

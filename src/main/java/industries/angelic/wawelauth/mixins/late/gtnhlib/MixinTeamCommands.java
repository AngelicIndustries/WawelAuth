package industries.angelic.wawelauth.mixins.late.gtnhlib;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.gtnewhorizon.gtnhlib.teams.TeamAdminCommand;
import com.gtnewhorizon.gtnhlib.teams.TeamCommand;
import com.mojang.brigadier.arguments.ArgumentType;

import industries.angelic.wawelauth.compat.gtnhlib.PlayerArgument;

/** Lets /gtnhteam and /gtnhteam_admin read {@code name@provider}. */
@Mixin(value = { TeamCommand.class, TeamAdminCommand.class }, remap = false)
public abstract class MixinTeamCommands {

    @ModifyArg(
        method = "register",
        at = @At(
            value = "INVOKE",
            target = "Lcom/gtnewhorizon/gtnhlib/util/CommandUtils;argument(Ljava/lang/String;Lcom/mojang/brigadier/arguments/ArgumentType;)Lcom/mojang/brigadier/builder/RequiredArgumentBuilder;"),
        index = 1)
    private static ArgumentType<?> wawelauth$readQualifiedPlayer(String name, ArgumentType<?> type) {
        return "player".equals(name) ? new PlayerArgument() : type;
    }
}

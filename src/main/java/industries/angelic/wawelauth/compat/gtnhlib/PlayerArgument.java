package industries.angelic.wawelauth.compat.gtnhlib;

import java.util.concurrent.CompletableFuture;

import net.minecraft.command.ICommandSender;

import com.gtnewhorizon.gtnhlib.teams.Team;
import com.gtnewhorizon.gtnhlib.teams.TeamManager;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

/**
 * A player in GTNHLib's commands: everything up to the next space, or a quoted string. Brigadier's own stop at an @.
 */
public final class PlayerArgument implements ArgumentType<String> {

    @Override
    public String parse(StringReader reader) throws CommandSyntaxException {
        if (reader.canRead() && reader.peek() == '"') return reader.readQuotedString();
        int start = reader.getCursor();
        while (reader.canRead() && reader.peek() != ' ') reader.skip();
        return reader.getString()
            .substring(start, reader.getCursor());
    }

    /** For /gtnhteam_admin, whose players GTNHLib doesn't suggest: the members of the team typed before. */
    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        if (context.getSource() instanceof ICommandSender sender) {
            Team team = TeamManager.getTeamByName(context.getArgument("teamName", String.class));
            if (team != null) TeamPlayerSuggestions.suggestMembers(sender, team, builder);
        }
        return builder.buildFuture();
    }
}

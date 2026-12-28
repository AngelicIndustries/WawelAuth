package industries.angelic.wawelauth.compat.gtnhlib;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.common.UsernameCache;

import com.gtnewhorizon.gtnhlib.teams.Team;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import industries.angelic.wawelauth.wawelserver.JoinedPlayerProviders;
import industries.angelic.wawelauth.wawelserver.ProviderQualifiedPlayerLookup;
import industries.angelic.wawelauth.wawelserver.QualifiedNameCompletion;
import industries.angelic.wawelauth.wawelserver.ServerNameLookup;

/** Which players GTNHLib's team commands suggest, and which names several of them share. */
public final class TeamPlayerSuggestions {

    private TeamPlayerSuggestions() {}

    /**
     * Suggests a team's members, offline ones included. Those who share a name get their provider added, or are left
     * out if it isn't known, as the plain name could be the other one. An op who typed {@code name@} gets it for all.
     */
    public static void suggestMembers(ICommandSender sender, Team team, SuggestionsBuilder builder) {
        Map<UUID, String> names = new HashMap<>();
        Map<String, Integer> uses = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (UUID id : team.getMembers()) {
            String name = nameOf(id);
            if (name == null) continue;
            names.put(id, name);
            uses.merge(name, 1, Integer::sum);
        }

        String typed = builder.getRemaining();
        boolean qualifyAll = QualifiedNameCompletion.nameBeforeProvider(typed) != null
            && QualifiedNameCompletion.maySeeProviders(sender);
        Map<UUID, String> remembered = null;
        for (Map.Entry<UUID, String> member : names.entrySet()) {
            String name = member.getValue();
            boolean shared = uses.get(name) > 1;
            if (shared || qualifyAll) {
                if (remembered == null) remembered = JoinedPlayerProviders.all();
                String provider = JoinedPlayerProviders.find(member.getKey(), remembered);
                if (provider != null) suggest(
                    builder,
                    typed,
                    quoteSpaces(ServerNameLookup.original(member.getKey(), name) + "@" + provider));
            }
            if (!shared) suggest(builder, typed, name);
        }
    }

    /** Adds the provider of an online player to what GTNHLib suggests, once an op has typed {@code name@}. */
    public static SuggestionProvider<ICommandSender> withProviders(SuggestionProvider<ICommandSender> original) {
        return (context, builder) -> {
            String typed = builder.getRemaining();
            if (QualifiedNameCompletion.nameBeforeProvider(typed) == null
                || !QualifiedNameCompletion.maySeeProviders(context.getSource())) {
                return original.getSuggestions(context, builder);
            }
            // Asks as if nothing was typed, as Brigadier leaves out a name that is already complete
            String nothingTyped = builder.getInput()
                .substring(0, builder.getStart());
            return original.getSuggestions(context, new SuggestionsBuilder(nothingTyped, builder.getStart()))
                .thenApply(plain -> {
                    List<String> texts = plain.getList()
                        .stream()
                        .map(Suggestion::getText)
                        .collect(Collectors.toList());
                    for (String qualified : QualifiedNameCompletion.completeOnline(typed, texts))
                        builder.suggest(qualified);
                    return builder.build();
                });
        };
    }

    /** Whether several members of the team have this name, so that it doesn't tell which one is meant. */
    public static boolean isShared(Team team, String name) {
        int uses = 0;
        for (UUID id : team.getMembers()) {
            if (name.equalsIgnoreCase(nameOf(id))) uses++;
        }
        return uses > 1;
    }

    private static String nameOf(UUID id) {
        EntityPlayerMP online = ProviderQualifiedPlayerLookup.findOnlinePlayer(id);
        if (online != null) return online.getCommandSenderName();
        return ServerNameLookup.hasDirectory() ? ServerNameLookup.assignedName(id)
            : UsernameCache.getLastKnownUsername(id);
    }

    private static String quoteSpaces(String name) {
        return name.indexOf(' ') < 0 ? name : '"' + name + '"';
    }

    private static void suggest(SuggestionsBuilder builder, String typed, String candidate) {
        if (QualifiedNameCompletion.startsWith(candidate, typed)) builder.suggest(candidate);
    }
}

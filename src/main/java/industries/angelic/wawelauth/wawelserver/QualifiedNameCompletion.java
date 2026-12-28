package industries.angelic.wawelauth.wawelserver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;

/**
 * Completes the provider of an online player once an op has typed {@code name@}. Commands otherwise suggest plain
 * names, as only one player with a name can be online.
 */
public final class QualifiedNameCompletion {

    /** Commands that take a {@code name@provider}. Those with a player list of their own complete it themselves. */
    private static final Set<String> COMMANDS = new HashSet<>(
        Arrays.asList(
            "achievement",
            "ban-ip",
            "clear",
            "effect",
            "enchant",
            "flimflam",
            "gamemode",
            "give",
            "kick",
            "luck",
            "ob_inventory",
            "spawnpoint",
            "tell",
            "tellraw",
            "tp",
            "xp"));

    private QualifiedNameCompletion() {}

    /** The {@code name@provider} to suggest for a command line without its slash, or null. */
    public static List<String> complete(ICommandSender sender, Map<?, ?> commands, String input) {
        String[] words = input.split(" ", -1);
        String typed = words[words.length - 1];
        String name = nameBeforeProvider(typed);
        if (words.length < 2 || name == null || !maySeeProviders(sender)) return Collections.emptyList();

        ICommand command = (ICommand) commands.get(words[0]);
        if (command == null || !COMMANDS.contains(command.getCommandName())
            || !command.canCommandSenderUseCommand(sender)) return Collections.emptyList();

        String[] args = Arrays.copyOfRange(words, 1, words.length);
        args[args.length - 1] = "";
        List<?> plain = command.addTabCompletionOptions(sender, args);
        return plain == null ? Collections.emptyList() : completeOnline(typed, plain);
    }

    /** Several visible names can share one original provider name. Respect the command's own suggestions. */
    public static List<String> completeOnline(String typed, Collection<?> plainSuggestions) {
        String name = nameBeforeProvider(typed);
        if (name == null) return Collections.emptyList();
        List<String> result = new ArrayList<>();
        for (Object suggestion : plainSuggestions) {
            if (!(suggestion instanceof String visible)) continue;
            EntityPlayerMP player = ProviderQualifiedPlayerLookup.findOnlinePlayerByName(visible);
            if (player == null || !name.equalsIgnoreCase(ServerNameLookup.original(player.getUniqueID(), visible)))
                continue;
            String provider = ProviderAwareUserListManager.resolveInferredProviderKey(player.getUniqueID());
            if (provider == null || provider.indexOf(' ') >= 0) continue;
            String qualified = ServerNameLookup.qualifiedName(player.getGameProfile(), provider);
            if (qualified != null && startsWith(qualified, typed)) result.add(qualified);
        }
        return result;
    }

    /** Whether to show the sender which provider others use: ops only. */
    public static boolean maySeeProviders(ICommandSender sender) {
        return sender.canCommandSenderUseCommand(2, "");
    }

    /** The part before the last @, or null if there is none. */
    public static String nameBeforeProvider(String typed) {
        int at = typed.lastIndexOf('@');
        return at <= 0 ? null : typed.substring(0, at);
    }

    public static boolean startsWith(String candidate, String typed) {
        return candidate.regionMatches(true, 0, typed, 0, typed.length());
    }
}

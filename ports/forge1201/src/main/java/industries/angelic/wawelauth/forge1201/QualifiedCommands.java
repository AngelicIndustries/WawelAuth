package industries.angelic.wawelauth.forge1201;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.wawelcore.config.FallbackServer;
import industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType;
import industries.angelic.wawelauth.wawelserver.ProviderLookup;
import industries.angelic.wawelauth.wawelserver.QualifiedName;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraftforge.event.RegisterCommandsEvent;

import static industries.angelic.wawelauth.forge1201.ForgeAdminHost.savedProfiles;
import static industries.angelic.wawelauth.wawelcore.data.ProviderAwareUserListType.*;

/** Keep vanilla's command grammar, permissions, list mutations, kicks and feedback. */
public final class QualifiedCommands implements AutoCloseable {
    private final LoginDirectory directory;
    private final LocalHost host;
    private final QualifiedName.Providers keys;
    private final ThreadPoolExecutor lookups = new ThreadPoolExecutor(1, 2, 30, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(16), task -> {
            var worker = new Thread(task, "WA command lookup");
            worker.setDaemon(true);
            return worker;
        });

    private record Request(ProviderAwareUserListType type, String issuer, String name) {}
    private final Map<Request, CommandContext<CommandSourceStack>> pending = new HashMap<>();

    QualifiedCommands(LoginDirectory directory, List<FallbackServer> providers, LocalHost host) {
        this.directory = directory;
        this.host = host;
        this.keys = new QualifiedName.Providers(providers, host != null);
    }

    static void register(RegisterCommandsEvent event) {
        if (event.getCommandSelection() == Commands.CommandSelection.INTEGRATED) return;
        var root = event.getDispatcher().getRoot();
        wrap(root, OPS, true, "op", "targets");
        wrap(root, OPS, false, "deop", "targets");
        wrap(root, WHITELIST, true, "whitelist", "add", "targets");
        wrap(root, WHITELIST, false, "whitelist", "remove", "targets");
        wrap(root, BANS, true, "ban", "targets");
        wrap(root, BANS, true, "ban", "targets", "reason");
        wrap(root, BANS, false, "pardon", "targets");
    }

    // Brigadier merges executors but ignores a replacement suggestion provider. Rebuild only the
    // six target nodes and keep their requirements, nested arguments and original suggestions.
    private static void wrap(CommandNode<CommandSourceStack> root, ProviderAwareUserListType type, boolean add,
                             String... path) {
        var parent = root;
        for (int i = 0; i < path.length - 1; i++) {
            parent = parent.getChild(path[i]);
            if (parent == null) return;
        }
        var node = parent.getChild(path[path.length - 1]);
        if (node == null || node.getCommand() == null) return;
        var vanilla = node.getCommand();
        Command<CommandSourceStack> execute = context -> {
            var live = active();
            return live == null ? vanilla.run(context) : live.execute(context, vanilla, type, add);
        };
        if (node instanceof ArgumentCommandNode<CommandSourceStack, ?> target
            && target.getType() instanceof GameProfileArgument) {
            var replacement = target.createBuilder().executes(execute).suggests((context, builder) -> {
                var live = active();
                if (live == null || (add && !suffix(builder.getRemaining()))) {
                    return target.listSuggestions(context, builder);
                }
                return live.suggest(context.getSource().getServer().getPlayerList(), builder, type, add);
            }).build();
            target.getChildren().forEach(replacement::addChild);
            parent.getChildren().remove(target);
            parent.addChild(replacement);
        } else {
            parent.addChild(node.createBuilder().executes(execute).build());
        }
    }

    public static QualifiedCommands active() {
        var directory = WawelForge.directory();
        return directory == null ? null : directory.commands;
    }

    public static boolean suffix(String value) {
        int at = value.indexOf('@');
        return at > 0 && LoginDirectory.validName(value.substring(0, at));
    }

    private static void offer(SuggestionsBuilder builder, String option) {
        if (option.regionMatches(true, 0, builder.getRemaining(), 0, builder.getRemaining().length())) builder.suggest(option);
    }

    private CompletableFuture<Suggestions> suggest(PlayerList players, SuggestionsBuilder builder,
                                                    ProviderAwareUserListType type, boolean add) {
        String typed = builder.getRemaining();
        if (add) {
            String prefix = typed.substring(0, typed.indexOf('@') + 1);
            for (var label : keys.labels()) offer(builder, prefix + label);
        } else {
            for (var row : savedProfiles(players, type)) {
                var owner = directory.owner(row.getId());
                String label = keys.label(owner == null ? directory.bindings.issuer(row.getId()) : owner.issuer);
                if (owner != null && !suffix(typed)) offer(builder, owner.name);
                if (label != null && (owner == null || suffix(typed))) {
                    offer(builder, (owner == null ? row.getName() : owner.original) + "@" + label);
                }
                if (label == null && owner == null || typed.length() > 16) offer(builder, row.getId().toString());
            }
        }
        return builder.buildFuture();
    }

    public ServerPlayer online(PlayerList players, String value) {
        var name = QualifiedName.parse(value);
        if (name == null) return null;
        String issuer = keys.issuer(name.providerName);
        if (issuer == null) return null;
        ServerPlayer result = null;
        for (var player : players.getPlayers()) {
            var owner = directory.owner(player.getUUID());
            if (owner == null || !issuer.equals(owner.issuer) || !name.username.equalsIgnoreCase(owner.original)) continue;
            if (result != null) return null;
            result = player;
        }
        return result;
    }

    public CompletableFuture<Suggestions> suggestOnline(PlayerList players, SuggestionsBuilder builder) {
        for (var player : players.getPlayers()) {
            var owner = directory.owner(player.getUUID());
            if (owner == null) continue;
            String label = keys.label(owner.issuer);
            if (label != null) offer(builder, owner.original + "@" + label);
        }
        return builder.buildFuture();
    }

    public static String literal(CommandContext<CommandSourceStack> context, String argument) {
        for (var parsed : context.getNodes()) {
            if (parsed.getNode() instanceof ArgumentCommandNode<?, ?> node && argument.equals(node.getName())
                && node.getType() instanceof GameProfileArgument) {
                String value = parsed.getRange().get(context.getInput());
                return value.startsWith("@") ? null : value;
            }
        }
        return null;
    }

    /** Only this execution sees the verified target. Never reparse or redispatch the command string. */
    public static final class Resolved extends CommandContext<CommandSourceStack> {
        private final CommandContext<CommandSourceStack> original;
        public final GameProfile profile;

        Resolved(CommandContext<CommandSourceStack> context, GameProfile profile) {
            super(context.getSource(), context.getInput(), Map.of(), context.getCommand(), context.getRootNode(),
                context.getNodes(), context.getRange(), context.getChild(), context.getRedirectModifier(), context.isForked());
            original = context;
            this.profile = profile;
        }

        @Override public <T> T getArgument(String name, Class<T> type) {
            return original.getArgument(name, type);
        }
    }

    private int execute(CommandContext<CommandSourceStack> context, Command<CommandSourceStack> vanilla,
                        ProviderAwareUserListType type, boolean add) throws CommandSyntaxException {
        var source = context.getSource();
        var server = source.getServer();
        var players = server.getPlayerList();
        var literal = literal(context, "targets");
        if (!add && literal != null && literal.length() == 36) {
            for (var row : savedProfiles(players, type)) {
                if (row.getId().toString().equalsIgnoreCase(literal)) return remove(context, vanilla, type, row);
            }
            throw error("No matching UUID on this list.");
        }
        var name = QualifiedName.parse(literal);
        if (name == null) {
            int result = vanilla.run(context);
            if (!add) {
                var remaining = savedProfiles(players, type).stream().map(GameProfile::getId).collect(Collectors.toSet());
                directory.bindings.retain(type, remaining);
            }
            return result;
        }
        if (!LoginDirectory.validName(name.username)) throw GameProfileArgument.ERROR_UNKNOWN_PLAYER.create();
        if (keys.ambiguous(name.providerName)) throw error("Ambiguous provider name.");
        String issuer = keys.issuer(name.providerName);
        if (issuer == null) throw error("Unknown provider.");
        var provider = keys.fallback(name.providerName);
        var request = new Request(type, issuer, name.username.toLowerCase(Locale.ROOT));
        if (!add) {
            boolean canceled = pending.remove(request) != null;
            GameProfile target = saved(players, request);
            if (target != null) return remove(context, vanilla, type, target);
            if (!canceled) throw error("No matching entry on this list.");
            source.sendSuccess(() -> Component.literal("Canceled pending lookup."), false);
            return 1;
        }
        if (provider == null) {
            var profile = host.profile(name.username);
            if (profile == null) throw GameProfileArgument.ERROR_UNKNOWN_PLAYER.create();
            return grant(context, vanilla, request, profile.id, profile.name);
        }
        if (pending.putIfAbsent(request, context) != null) throw error("Already looking up this player.");
        try {
            lookups.execute(() -> {
                GameProfile profile = lookup(name.username, provider);
                server.execute(() -> {
                    if (WawelForge.directory() != directory || pending.get(request) != context) return;
                    pending.remove(request);
                    try {
                        if (!stillAllowed(context)) throw error("Command permissions changed.");
                        if (profile == null) throw error("Provider could not confirm this player.");
                        grant(context, vanilla, request, profile.getId(), profile.getName());
                    } catch (CommandSyntaxException failure) {
                        source.sendFailure(Component.literal(failure.getMessage()));
                    } catch (RuntimeException failure) {
                        LogUtils.getLogger().error("Could not apply provider-qualified command", failure);
                        source.sendFailure(Component.literal("Could not update the player list. Check the server log."));
                    }
                });
            });
        } catch (RejectedExecutionException busy) {
            pending.remove(request);
            throw error("Too many pending profile lookups.");
        }
        source.sendSuccess(() -> Component.literal("Checking " + name.username + " with " + name.providerName + "..."), false);
        return 0;
    }

    private int remove(CommandContext<CommandSourceStack> context, Command<CommandSourceStack> vanilla,
                       ProviderAwareUserListType type, GameProfile target) throws CommandSyntaxException {
        int result = vanilla.run(new Resolved(context, target));
        directory.bindings.remove(type, target.getId());
        return result;
    }

    private static boolean stillAllowed(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        if (source.getEntity() instanceof ServerPlayer player) {
            if (source.getServer().getPlayerList().getPlayer(player.getUUID()) != player) return false;
            source = player.createCommandSourceStack();
        }
        for (var node : context.getNodes()) if (!node.getNode().canUse(source)) return false;
        return true;
    }

    private static GameProfile lookup(String name, FallbackServer provider) {
        try {
            var match = ProviderLookup.resolve(name, provider);
            return match == null ? null : new GameProfile(match.getId(), match.getName());
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    private int grant(CommandContext<CommandSourceStack> context, Command<CommandSourceStack> vanilla, Request request,
                      UUID id, String name) throws CommandSyntaxException {
        var target = directory.grantTarget(id, request.issuer, name);
        if (target == null) throw error("UUID already belongs to a different provider.");
        if (directory.owner(id) != null) return vanilla.run(new Resolved(context, target));

        // A pre-admission grant must be pinned before it becomes visible to the vanilla player list.
        var players = context.getSource().getServer().getPlayerList();
        directory.bindings.bind(request.type, id, request.issuer);
        try {
            return vanilla.run(new Resolved(context, target));
        } finally {
            if (savedProfiles(players, request.type).stream().noneMatch(row -> row.getId().equals(id)))
                directory.bindings.remove(request.type, id);
        }
    }

    private GameProfile saved(PlayerList players, Request request) throws CommandSyntaxException {
        GameProfile found = null;
        for (var row : savedProfiles(players, request.type)) {
            var owner = directory.owner(row.getId());
            String issuer = owner == null ? directory.bindings.issuer(row.getId()) : owner.issuer;
            if (!request.issuer.equals(issuer) || !request.name.equalsIgnoreCase(owner == null ? row.getName() : owner.original))
                continue;
            if (found != null) throw error("Multiple matching entries. Use a UUID.");
            found = row;
        }
        return found;
    }

    private static CommandSyntaxException error(String message) {
        return new SimpleCommandExceptionType(Component.literal(message)).create();
    }

    @Override public void close() {
        pending.clear();
        lookups.shutdownNow();
    }
}

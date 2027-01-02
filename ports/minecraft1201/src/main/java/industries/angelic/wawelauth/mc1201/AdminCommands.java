package industries.angelic.wawelauth.mc1201;

import static com.mojang.brigadier.arguments.StringArgumentType.getString;
import static com.mojang.brigadier.arguments.StringArgumentType.greedyString;
import static com.mojang.brigadier.arguments.StringArgumentType.word;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.logging.LogUtils;
import industries.angelic.wawelauth.test.TransactionConcurrencyTest;
import industries.angelic.wawelauth.wawelserver.LocalAdmin;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

/** Bind the operator commands only on dedicated servers. Resolve the active host on every invocation. */
final class AdminCommands implements LocalAdmin.Reply {
    private final CommandSourceStack source;
    private boolean failed;

    private AdminCommands(CommandSourceStack source) {
        this.source = source;
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("wawelauth").requires(s -> s.hasPermission(4) && s.getServer().isDedicatedServer() && ServerRuntime.directory() != null);
        var invite = literal("invite");
        invite.then(literal("create")
            .executes(c -> run(c.getSource(), "invite", "create"))
            .then(argument("uses", word()).executes(c -> run(c.getSource(), "invite", "create", getString(c, "uses")))));
        invite.then(literal("delete").then(argument("code", word())
            .executes(c -> run(c.getSource(), "invite", "delete", getString(c, "code")))));
        invite.then(literal("list").executes(c -> run(c.getSource(), "invite", "list")));
        invite.then(literal("purge").executes(c -> run(c.getSource(), "invite", "purge")));
        root.then(invite);
        root.then(literal("register").then(argument("username", word()).then(argument("password", greedyString())
            .executes(c -> run(c.getSource(), "register", getString(c, "username"), getString(c, "password"))))));
        root.then(literal("https").requires(AdminCommands::console)
            .then(literal("reload").executes(c -> run(c.getSource(), "https", "reload"))));
        root.then(literal("factors").requires(AdminCommands::console)
            .then(literal("status").executes(c -> run(c.getSource(), "factors", "status")))
            .then(literal("reset").then(argument("username", word())
                .executes(c -> run(c.getSource(), "factors", "reset", getString(c, "username")))
                .then(argument("confirmation", word()).executes(c -> run(c.getSource(), "factors", "reset",
                    getString(c, "username"), getString(c, "confirmation"))))))
            .then(literal("rotate").executes(c -> run(c.getSource(), "factors", "rotate"))));
        root.then(literal("names").then(literal("preview").executes(c -> run(c.getSource(), "names", "preview"))));
        root.then(literal("test").executes(c -> {
            var directory = ServerPlatform.configDir().resolve("wawelauth").toFile();
            new Thread(() -> TransactionConcurrencyTest.run(directory), "wawelauth-test").start();
            c.getSource().sendSuccess(() -> Component.literal("Running concurrency tests... check server log for results."), false);
            return 1;
        }));
        dispatcher.register(root);
    }

    private static boolean console(CommandSourceStack source) {
        return source.source == source.getServer() && source.getEntity() == null;
    }

    private static int run(CommandSourceStack source, String... args) {
        var commands = new AdminCommands(source);
        var directory = ServerRuntime.directory();
        try {
            if (directory == null) commands.error("Wawel Auth server module is not running.");
            else if (args[0].equals("names")) commands.success(directory.previewNames());
            else directory.admin(commands, source.getTextName(), console(source), args);
        } catch (RuntimeException failure) {
            // Avoid including registration and invite arguments in diagnostics.
            LogUtils.getLogger().warn("Wawel Auth {} failed ({})", args[0], failure.getClass().getSimpleName());
            commands.error("Command failed. Check the server log.");
        }
        return commands.failed ? 0 : 1;
    }

    @Override public void success(String text) {
        source.sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GREEN), false);
    }

    @Override public void error(String text) {
        failed = true;
        source.sendFailure(Component.literal(text));
    }

    @Override public void copyInvite(String code) {
        if (source.getPlayer() != null) source.sendSuccess(() -> Component.literal("Copy invite code").withStyle(s ->
            s.withColor(ChatFormatting.YELLOW).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, code))), false);
    }
}

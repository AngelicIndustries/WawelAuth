package waforms;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.fml.common.Mod;

/** Disposable loopback server. Accept only the replay's fixed literals, never arbitrary player input. */
@Mod("waforms")
public final class PluginCommands {
    public PluginCommands() {
        MinecraftForge.EVENT_BUS.addListener(this::register);
    }

    private void register(RegisterCommandsEvent event) {
        CommandDispatcher<?> commands = event.getDispatcher();
        expect(commands, "register", "register synthetic synthetic");
        expect(commands, "login", "login synthetic");
        expect(commands, "authme-code", "totp code 007123");
        expect(commands, "limbo-code", "2fa 007123");
        expect(commands, "enable", "2fa enable synthetic");
        expect(commands, "disable", "2fa disable 007123");
        expect(commands, "logout", "logout");
        expect(commands, "destroy", "destroysession");
    }

    private static <T> void expect(CommandDispatcher<T> commands, String label, String pattern) {
        String[] parts = pattern.split(" ");
        var node = LiteralArgumentBuilder.<T>literal(parts[parts.length - 1]).executes(context -> {
            System.out.println("WA forms fixture accepted " + label);
            return 1;
        });
        for (int i = parts.length - 2; i >= 0; i--)
            node = LiteralArgumentBuilder.<T>literal(parts[i]).then(node);
        commands.register(node);
    }
}

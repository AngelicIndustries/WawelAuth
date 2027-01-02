package industries.angelic.wawelauth.wawelserver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;

import industries.angelic.wawelauth.Config;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.packet.ClipboardCopyPacket;
import industries.angelic.wawelauth.packet.PacketHandler;
import industries.angelic.wawelauth.test.TransactionConcurrencyTest;
import industries.angelic.wawelauth.wawelcore.data.WawelInvite;

/**
 * Server command for WawelAuth administration.
 * <p>
 * Usage: /wawelauth &lt;register|invite|names|https|factors|test&gt; ...
 */
public class CommandWawelAuth extends CommandBase {

    private static final List<String> SUBCOMMANDS = Arrays
        .asList("register", "invite", "names", "https", "factors", "test");
    private static final List<String> INVITE_SUBCOMMANDS = Arrays.asList("create", "list", "delete", "purge");

    @Override
    public String getCommandName() {
        return "wawelauth";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/wawelauth <register|invite|names|https|factors|test> ...";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 4;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        // Catch all exceptions here to prevent vanilla CommandHandler from
        // logging the full command string, which contains the plaintext password.
        try {
            if (args.length == 0) {
                sendError(sender, "Usage: " + getCommandUsage(sender));
                return;
            }

            if ("test".equalsIgnoreCase(args[0])) {
                handleTest(sender);
                return;
            }
            WawelServer server = WawelServer.instance();
            if (server == null) {
                sendError(sender, "Wawel Auth server module is not running.");
                return;
            }
            if ("names".equalsIgnoreCase(args[0])) {
                if (args.length == 2 && "preview".equalsIgnoreCase(args[1])) sendSuccess(sender, server.previewNames());
                else sendError(sender, "Usage: /wawelauth names preview");
                return;
            }
            if (!SUBCOMMANDS.contains(args[0].toLowerCase(java.util.Locale.ROOT))) {
                sendError(sender, "Usage: " + getCommandUsage(sender));
                return;
            }
            server.admin()
                .execute(new LocalAdmin.Reply() {

                    @Override
                    public void success(String text) {
                        sendSuccess(sender, text);
                    }

                    @Override
                    public void error(String text) {
                        sendError(sender, text);
                    }

                    @Override
                    public void copyInvite(String code) {
                        sendInviteCopyPrompt(sender, code);
                    }
                }, sender.getCommandSenderName(), sender instanceof MinecraftServer, server.getHttpWorkerPool(), args);
        } catch (java.io.IOException e) {
            sendError(sender, "Name preview failed: " + e.getMessage());
        } catch (Exception e) {
            WawelAuth.LOG.warn(
                "Error executing /wawelauth command: {}",
                e.getClass()
                    .getSimpleName());
            sendError(sender, "Command failed. Check the server log.");
        }
    }

    private void handleTest(ICommandSender sender) {
        sendSuccess(sender, "Running concurrency tests... check server log for results.");
        new Thread(() -> TransactionConcurrencyTest.run(Config.getConfigDir()), "wawelauth-test").start();
    }

    @Override
    @SuppressWarnings("unchecked")
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args, SUBCOMMANDS.toArray(new String[0]));
        }
        if (args.length == 2 && "https".equalsIgnoreCase(args[0])) {
            return getListOfStringsMatchingLastWord(args, "reload");
        }
        if (args.length == 2 && "factors".equalsIgnoreCase(args[0])) {
            return getListOfStringsMatchingLastWord(args, "status", "rotate", "reset");
        }
        if (args.length == 2 && "names".equalsIgnoreCase(args[0])) {
            return getListOfStringsMatchingLastWord(args, "preview");
        }
        if (args.length == 2 && "invite".equalsIgnoreCase(args[0])) {
            return getListOfStringsMatchingLastWord(args, INVITE_SUBCOMMANDS.toArray(new String[0]));
        }
        if (args.length == 3 && "invite".equalsIgnoreCase(args[0]) && "delete".equalsIgnoreCase(args[1])) {
            WawelServer server = WawelServer.instance();
            if (server == null) return new ArrayList<>();
            List<WawelInvite> invites = server.admin()
                .invites();
            List<String> codes = new ArrayList<>();
            for (WawelInvite invite : invites) {
                codes.add(invite.getCode());
            }
            return getListOfStringsMatchingLastWord(args, codes.toArray(new String[0]));
        }
        return new ArrayList<>();
    }

    private static void sendInviteCopyPrompt(ICommandSender sender, String inviteCode) {
        if (!(sender instanceof EntityPlayerMP) || inviteCode == null || inviteCode.isEmpty()) {
            return;
        }

        EntityPlayerMP player = (EntityPlayerMP) sender;
        try {
            PacketHandler
                .sendToPlayer(new ClipboardCopyPacket(inviteCode, EnumChatFormatting.YELLOW + "Invite code:"), player);
        } catch (Exception e) {
            WawelAuth.debug("Failed to send clipboard packet: " + e.getMessage());
        }
    }

    private static void sendError(ICommandSender sender, String message) {
        ChatComponentText text = new ChatComponentText(message);
        text.getChatStyle()
            .setColor(EnumChatFormatting.RED);
        sender.addChatMessage(text);
    }

    private static void sendSuccess(ICommandSender sender, String message) {
        ChatComponentText text = new ChatComponentText(message);
        text.getChatStyle()
            .setColor(EnumChatFormatting.GREEN);
        sender.addChatMessage(text);
    }
}

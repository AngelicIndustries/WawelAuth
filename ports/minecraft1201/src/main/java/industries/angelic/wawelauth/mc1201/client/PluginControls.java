package industries.angelic.wawelauth.mc1201.client;

import static net.minecraft.client.resources.language.I18n.get;

import java.util.function.Consumer;

import industries.angelic.wawelauth.client.auth.LoginPlugin;
import industries.angelic.wawelauth.client.auth.PluginAction;
import industries.angelic.wawelauth.client.gui.AccountActionIcon;
import industries.angelic.wawelauth.client.gui.PluginSession;
import industries.angelic.wawelauth.client.gui.PluginToolsPopup.Tool;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding.Assistance;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.LiteralContents;

public final class PluginControls {
    public interface Entry {
        ServerLoginBinding wawelauth$forms();
        void wawelauth$forms(ServerLoginBinding value);
    }

    static Assistance mode(ServerData server) {
        return Assistance.current(((Entry) server).wawelauth$forms(), server.ip);
    }

    static final class Context extends PluginSession {
        final ClientPacketListener listener;
        final ServerData server;
        final String address, name, subject;

        Context(ClientPacketListener listener, ServerData server, Context previous) {
            super(Util.getMillis(), mode(server), previous != null && previous.listener == listener
                && previous.server == server && previous.address.equals(server.ip) && previous.hasLimboTools());
            this.listener = listener;
            this.server = server;
            address = server.ip;
            name = listener.getLocalGameProfile().getName();
            subject = get("wawelauth.gui.plugin_login.destination", name, address);
        }

        boolean current() {
            var mc = Minecraft.getInstance();
            return this == active && mc.getConnection() == listener && server == mc.getCurrentServer()
                && address.equals(server.ip) && listener.getConnection().isConnected();
        }

        boolean send(String command) {
            // Vanilla's command-only path avoids local command handlers and chat history.
            return current() && listener.sendUnsignedCommand(command.substring(1));
        }
    }

    private static Context active;
    private static PluginForm.Interrupted interrupted;
    private static PluginForm.Retry retry;

    public static void login(ClientPacketListener listener) {
        var server = listener.getServerData();
        active = server == null || server.isLan() || mode(server) == Assistance.OFF ? null
            : new Context(listener, server, active);
        if (retry != null && !retry.joined(active)) retry = null;
    }

    public static void logout(net.minecraft.network.Connection connection) {
        if (active == null || active.listener.getConnection() != connection) return;
        if (Minecraft.getInstance().screen instanceof PluginForm form) interrupted = form.interrupt(active);
        active = null;
        retry = null;
    }

    public static Screen opening(Screen screen) {
        if (screen instanceof DisconnectedScreen reason && interrupted != null) {
            screen = new PluginForm(interrupted, reason);
            interrupted = null;
        }
        if (retry != null && !retry.advance(screen)) retry = null;
        return screen;
    }

    static void reconnect(PluginForm.Retry attempt) {
        var mc = Minecraft.getInstance();
        var server = attempt.server;
        ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), mc,
            ServerAddress.parseString(server.ip), server, false);
        if (mc.screen instanceof ConnectScreen) retry = attempt;
    }

    public static boolean system(Component message, boolean overlay) {
        var context = active;
        if (context == null || overlay || !context.current()) return false;
        if (Minecraft.getInstance().screen instanceof PluginTools tools && tools.receive(context, message)) {
            return true;
        }
        context.prompts.receive(literal(message, false), Util.getMillis());
        return false;
    }

    // Read visible literals only. LimboAuth attaches copy events to its setup material.
    static String literal(Component message, boolean setup) {
        StringBuilder text = new StringBuilder();
        if (!append(text, message, setup)) return null;
        for (var part : message.getSiblings()) {
            if (!part.getSiblings().isEmpty() || !append(text, part, setup)) return null;
        }
        return ChatFormatting.stripFormatting(text.toString());
    }

    private static boolean append(StringBuilder text, Component part, boolean setup) {
        var style = part.getStyle();
        if (!setup && (style.getClickEvent() != null || style.getHoverEvent() != null || style.getInsertion() != null))
            return false;
        if (part.getContents() instanceof LiteralContents value) text.append(value.text());
        else if (part.getContents() != net.minecraft.network.chat.ComponentContents.EMPTY) return false;
        return text.length() <= (setup ? 1600 : 256);
    }

    public static void tick() {
        var mc = Minecraft.getInstance();
        long now = Util.getMillis();
        interrupted = null;
        if (retry != null && now >= retry.until) retry = null;
        var context = active;
        if (mc.screen != null || context == null || !context.current()) return;
        var suggestion = context.prompts.take(now);
        if (suggestion == null) {
            if (context.prompts.canLogOut() || context.prompts.completedLimboLogin()) retry = null;
            return;
        }
        var draft = retry == null ? null : retry.restore(context, suggestion);
        retry = null;
        mc.setScreen(new PluginForm(context, suggestion, true, draft));
    }

    public static void pause(Screen parentScreen, Consumer<Button> add) {
        var context = active;
        if (!(parentScreen instanceof PauseScreen) || context == null || !context.current()) return;
        var prompts = context.prompts;
        var mc = Minecraft.getInstance();
        int slot = 0;
        if (prompts.canLogOut()) {
            icon(add, slot++, AccountActionIcon.REMOVE, get("wawelauth.gui.plugin_login.logout_button", LoginPlugin.AUTHME.displayName),
                () -> { if (context.current() && prompts.canLogOut()) mc.setScreen(new PluginTools(context, Tool.AUTHME_LOGOUT)); });
        } else if (context.hasForm()) {
            icon(add, slot++, AccountActionIcon.LOGIN, prompts.plugin().displayName, () -> {
                if (!context.current() || !context.hasForm() || prompts.canLogOut()) return;
                prompts.take(Util.getMillis());
                mc.setScreen(new PluginForm(context, prompts.suggestion() == null ? PluginAction.LOGIN
                    : prompts.suggestion(), false, null));
            });
        }
        if (context.canManage()) {
            icon(add, slot++, AccountActionIcon.FINGERPRINT, get("wawelauth.gui.limbo.factor_title"),
                () -> { if (context.current() && context.canManage()) mc.setScreen(new PluginTools(context, Tool.FACTOR)); });
            icon(add, slot, AccountActionIcon.REMOVE, get("wawelauth.gui.plugin_login.logout_button", LoginPlugin.LIMBOAUTH.displayName),
                () -> { if (context.current() && context.canManage()) mc.setScreen(new PluginTools(context, Tool.LIMBO_LOGOUT)); });
        }
    }

    private static void icon(Consumer<Button> add, int slot, AccountActionIcon icon, String label, Runnable click) {
        var title = Component.literal(label);
        var button = new Button(6 + slot * 24, 6, 20, 20, title, b -> click.run(), text -> text.get()) {
            @Override public void renderString(GuiGraphics g, net.minecraft.client.gui.Font font, int color) {
                if (icon == AccountActionIcon.REMOVE) g.setColor(1, .32f, .32f, 1);
                g.blit(ManagerScreen.ACTIONS, getX() + 4, getY() + 4, icon.u, 0, AccountActionIcon.SIZE,
                    AccountActionIcon.SIZE, AccountActionIcon.SHEET_WIDTH, AccountActionIcon.SIZE);
                g.setColor(1, 1, 1, 1);
            }
        };
        button.setTooltip(Tooltip.create(title));
        add.accept(button);
    }
}

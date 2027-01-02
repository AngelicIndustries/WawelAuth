package industries.angelic.wawelauth.mc1201.client;

import static net.minecraft.client.resources.language.I18n.get;

import java.util.Objects;
import java.util.UUID;

import industries.angelic.wawelauth.client.auth.LoginPlugin;
import industries.angelic.wawelauth.client.auth.PluginAction;
import industries.angelic.wawelauth.client.gui.PluginLoginPopup;
import industries.angelic.wawelauth.mc1201.client.PluginControls.Context;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;

/** One foreground form. A reconnect never sends a command or restores a login or second factor. */
final class PluginForm extends FormScreen implements PluginLoginPopup.Surface {
    private final Context context;
    private final Destination destination;
    private final DisconnectedScreen reason;
    private final PluginAction initial;
    private final boolean automatic;
    private String restored;
    private PluginLoginPopup.Draft draft;
    private PluginLoginPopup popup;

    private static final class Destination {
        final ServerData server;
        final String address, name;
        final UUID profile;
        final ServerBinding binding;
        final UUID launcher;
        final LoginPlugin plugin;

        Destination(Context context) {
            server = context.server;
            address = context.address;
            name = context.name;
            profile = context.listener.getLocalGameProfile().getId();
            binding = ((ServerBinding.Entry) server).wawelauth$getBinding();
            launcher = binding == null ? net.minecraft.client.Minecraft.getInstance().getUser().getProfileId() : null;
            plugin = context.prompts.plugin();
        }

        boolean unchanged() {
            return address.equals(server.ip) && !ClientAccounts.missing(server)
                && (binding != null || Objects.equals(launcher, net.minecraft.client.Minecraft.getInstance().getUser().getProfileId()))
                && Objects.equals(binding, ((ServerBinding.Entry) server).wawelauth$getBinding());
        }

        boolean matches(Context live) {
            return live != null && live.server == server && unchanged() && name.equals(live.name)
                && profile.equals(live.listener.getLocalGameProfile().getId());
        }
    }

    // No world, listener or player references survive disconnect.
    static final class Interrupted {
        final Destination destination;
        final PluginLoginPopup.Draft draft;

        Interrupted(Destination destination, PluginLoginPopup.Draft draft) {
            this.destination = destination;
            this.draft = draft;
        }
    }

    static final class Retry {
        final long until = Util.getMillis() + 30_000;
        final ServerData server;
        private final Destination destination;
        private final String password;
        private Context connection;
        private boolean terrain;

        Retry(Destination destination, String password) {
            this.destination = destination;
            server = destination.server;
            this.password = password;
        }

        boolean advance(Screen screen) {
            // Minecraft.setLevel opens a progress screen just before Forge fires LoggingIn.
            if (screen instanceof ProgressScreen) return connection == null;
            if (screen == null) return true;
            if (terrain || !(screen instanceof ReceivingLevelScreen)) return false;
            terrain = true;
            return true;
        }

        boolean joined(Context live) {
            if (connection != null || !destination.matches(live)) return false;
            connection = live;
            return true;
        }

        String restore(Context live, PluginAction action) {
            return terrain && connection == live && destination.matches(live) && destination.plugin == live.prompts.plugin()
                && action == PluginAction.REGISTER ? password : null;
        }
    }

    PluginForm(Context context, PluginAction action, boolean automatic, String draft) {
        super(context.prompts.plugin().displayName);
        this.context = context;
        destination = new Destination(context);
        reason = null;
        initial = action;
        this.automatic = automatic;
        restored = draft;
    }

    PluginForm(Interrupted interrupted, DisconnectedScreen reason) {
        super(interrupted.destination.plugin.displayName);
        context = null;
        destination = interrupted.destination;
        this.reason = reason;
        initial = PluginAction.REGISTER;
        automatic = true;
        draft = interrupted.draft;
    }

    @Override protected PluginLoginPopup form() {
        if (context == null) {
            String subject = get("wawelauth.gui.plugin_login.destination", destination.name, destination.address);
            popup = new PluginLoginPopup(this, subject, destination.plugin, draft, this::cancel);
            draft = null;
        } else {
            popup = new PluginLoginPopup(this, context.subject, context.prompts, initial, automatic, this::cancel);
            if (restored != null) popup.restoreRegistration(restored);
            restored = null;
        }
        return popup;
    }

    private void cancel() {
        if (minecraft.screen == this) minecraft.setScreen(reason);
    }

    Interrupted interrupt(Context owner) {
        if (owner != context || popup == null || !destination.unchanged()) return null;
        var interrupted = popup.interrupt();
        return interrupted == null ? null : new Interrupted(destination, interrupted);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public long now() { return Util.getMillis(); }
    @Override public boolean send(String command) { return context.send(command); }

    @Override public boolean current() {
        return minecraft.screen == this && (context == null || context.current() && context.hasForm());
    }

    @Override public void reconnect(String password) {
        if (destination.unchanged()) PluginControls.reconnect(new Retry(destination, password));
        else onClose();
    }

    @Override public void tick() {
        // Keep an interrupted registration available until Forge posts LoggingOut.
        if (context != null && !context.listener.getConnection().isConnected()) return;
        super.tick();
    }
}

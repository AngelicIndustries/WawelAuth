package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiDisconnected;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.Session;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.GuiScreenEvent;

import cpw.mods.fml.client.FMLClientHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.auth.LoginPlugin;
import industries.angelic.wawelauth.client.auth.PluginAction;
import industries.angelic.wawelauth.client.auth.PluginPrompts;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding.Assistance;

/** Keep the hint on the play handler so a reconnect cannot reuse a pending form. */
public final class PluginLoginControls {

    public interface Connection {

        Hints wawelauth$pluginLoginHints();
    }

    public static final class Hints {

        private final ServerData server;
        private final String address;
        private final Session session;
        private final boolean manual;
        private final PluginPrompts prompts;

        private final boolean limboTools;

        public Hints(Minecraft mc, ServerData server, Assistance mode, Hints previous) {
            this.server = server;
            address = server.serverIP;
            session = mc.getSession();
            manual = mode == Assistance.AUTHME;
            LoginPlugin selected = switch (mode) {
                case AUTHME -> LoginPlugin.AUTHME;
                case LIMBOAUTH -> LoginPlugin.LIMBOAUTH;
                default -> null;
            };
            prompts = new PluginPrompts(Minecraft.getSystemTime(), selected);
            // Preserve only the proxy tools shortcut on this handler, never a pending form or signed-in state.
            limboTools = mode == Assistance.LIMBOAUTH || (mode == Assistance.AUTO && previous != null
                && previous.server == server
                && previous.session == session
                && address.equals(previous.address)
                && previous.hasLimboTools());
        }

        boolean hasLimboTools() {
            return limboTools || prompts.completedLimboLogin();
        }

        public boolean receive(IChatComponent message) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.currentScreen instanceof LimboAuthScreen screen && screen.receive(this, message)) return true;
            prompts.receive(promptText(message), Minecraft.getSystemTime());
            return false;
        }
    }

    static String promptText(IChatComponent message) {
        return literal(message, false);
    }

    static String setupText(IChatComponent message) {
        // LimboAuth attaches click events to the visible key and codes. Never execute or parse the events.
        return literal(message, true);
    }

    private static String literal(IChatComponent message, boolean setup) {
        // CraftChatMessage uses an empty translation as a container for literal, styled siblings.
        // Never resolve translation keys or arguments (e.g. chat.type.text) into a request.
        if (message == null || (!setup && interactive(message))) return null;
        StringBuilder text = new StringBuilder();
        if (message instanceof ChatComponentText) text.append(message.getUnformattedTextForChat());
        else if (!(message instanceof ChatComponentTranslation wrapper) || !wrapper.getKey()
            .isEmpty() || wrapper.getFormatArgs().length != 0) return null;
        int limit = setup ? 1600 : 256;
        if (text.length() > limit) return null;
        for (Object sibling : message.getSiblings()) {
            if (!(sibling instanceof ChatComponentText part) || !part.getSiblings()
                .isEmpty() || (!setup && interactive(part))) return null;
            text.append(part.getUnformattedTextForChat());
            if (text.length() > limit) return null;
        }
        return EnumChatFormatting.getTextWithoutFormattingCodes(text.toString());
    }

    private static boolean interactive(IChatComponent component) {
        ChatStyle style = component.getChatStyle();
        return style.getChatClickEvent() != null || style.getChatHoverEvent() != null;
    }

    private enum Control {

        LOGIN(AccountActionIcon.LOGIN),
        AUTHME_LOGOUT(AccountActionIcon.REMOVE),
        LIMBO_FACTOR(AccountActionIcon.FINGERPRINT),
        LIMBO_LOGOUT(AccountActionIcon.REMOVE);

        final AccountActionIcon icon;

        Control(AccountActionIcon icon) {
            this.icon = icon;
        }

        String label(Hints hints) {
            return switch (this) {
                case LOGIN -> hints.prompts.plugin().displayName;
                case AUTHME_LOGOUT -> GuiText
                    .tr("wawelauth.gui.plugin_login.logout_button", LoginPlugin.AUTHME.displayName);
                case LIMBO_LOGOUT -> GuiText
                    .tr("wawelauth.gui.plugin_login.logout_button", LoginPlugin.LIMBOAUTH.displayName);
                case LIMBO_FACTOR -> GuiText.tr("wawelauth.gui.limbo.factor_title");
            };
        }
    }

    private static final class OpenButton extends GuiButton {

        private static final int SIZE = 20;
        private static final int STRIDE = SIZE + 4;
        private final Hints hints;
        private final Control control;
        private final int tooltipX;
        private final String label;

        OpenButton(Hints hints, Control control, int slot, int count) {
            super(456988 + slot, 6 + STRIDE * slot, 6, SIZE, SIZE, "");
            this.hints = hints;
            this.control = control;
            tooltipX = 6 + STRIDE * count;
            label = control.label(hints);
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            if (!visible) return;
            super.drawButton(mc, mouseX, mouseY);
            boolean hovered = func_146115_a();
            int color = control.icon == AccountActionIcon.REMOVE
                ? (hovered ? WawelAuthStyle.TEXT_DANGER_HOVER : WawelAuthStyle.TEXT_DANGER)
                : (hovered ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_BUTTON_IDLE);
            int inset = (SIZE - AccountActionIcon.SIZE) / 2;
            control.icon.drawWithShadow(mc, xPosition + inset, yPosition + inset, color);
            if (!hovered) return;
            int y = yPosition + (SIZE - mc.fontRenderer.FONT_HEIGHT) / 2;
            PopupFrame
                .draw(tooltipX, y - 4, mc.fontRenderer.getStringWidth(label) + 10, mc.fontRenderer.FONT_HEIGHT + 8);
            mc.fontRenderer.drawString(label, tooltipX + 5, y, PopupFrame.TEXT_PRIMARY);
        }
    }

    private static Hints current(Minecraft mc) {
        if (mc.thePlayer == null || mc.isSingleplayer() || !(mc.getNetHandler() instanceof Connection connection))
            return null;
        Hints hints = connection.wawelauth$pluginLoginHints();
        return hints != null && hints.server == mc.func_147104_D()
            && hints.session == mc.getSession()
            && hints.address.equals(hints.server.serverIP) ? hints : null;
    }

    static boolean canManage(Minecraft mc, Hints hints) {
        return hints != null && current(mc) == hints && hints.hasLimboTools() && hints.prompts.suggestion() == null;
    }

    static boolean current(Minecraft mc, PluginPrompts prompts) {
        Hints hints = current(mc);
        return hints != null && hints.prompts == prompts && enabled(hints);
    }

    private static boolean enabled(Hints hints) {
        return hints != null && (hints.manual || hints.prompts.canLogOut() || hints.prompts.suggestion() != null);
    }

    // Only the explicit reconnect button may carry a matching draft across one connection attempt.
    private RegistrationReconnect retry;

    void reconnect(Minecraft mc, RegistrationReconnect registration, String password) {
        retry = registration;
        try {
            FMLClientHandler.instance()
                .connectToServer(new GuiMultiplayer(new GuiMainMenu()), registration.begin(password));
        } finally {
            if (!(mc.currentScreen instanceof GuiConnecting)) retry = null;
        }
    }

    @SubscribeEvent
    public void onOpen(GuiOpenEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (retry != null && !retry.advance(mc, event.gui)) retry = null;
        if (event.gui instanceof GuiDisconnected reason && mc.currentScreen instanceof PluginLoginScreen form
            && form.detach(this, reason)) event.gui = form;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        long now = Minecraft.getSystemTime();
        if (retry != null && !retry.current(mc, now)) retry = null;
        if (mc.currentScreen != null) return;
        Hints hints = current(mc);
        if (hints == null) {
            retry = null;
            return;
        }
        PluginAction action = hints.prompts.take(now);
        if (action == null) {
            if (hints.prompts.canLogOut() || hints.prompts.completedLimboLogin()) retry = null;
            return;
        }
        String restore = retry == null ? null : retry.take(hints.prompts, action);
        retry = null;
        PluginLoginScreen form = new PluginLoginScreen(mc, hints.prompts, action, true);
        mc.displayGuiScreen(form);
        if (restore != null && mc.currentScreen == form) form.restoreRegistration(restore);
    }

    @SubscribeEvent
    public void onInit(GuiScreenEvent.InitGuiEvent.Post event) {
        if (!(event.gui instanceof GuiIngameMenu)) return;
        Minecraft mc = Minecraft.getMinecraft();
        Hints hints = current(mc);
        boolean signIn = enabled(hints);
        boolean limbo = canManage(mc, hints);
        int slot = signIn ? 1 : 0;
        int count = slot + (limbo ? 2 : 0);
        if (signIn) {
            Control control = hints.prompts.canLogOut() ? Control.AUTHME_LOGOUT : Control.LOGIN;
            event.buttonList.add(new OpenButton(hints, control, 0, count));
        }
        if (limbo) {
            event.buttonList.add(new OpenButton(hints, Control.LIMBO_FACTOR, slot, count));
            event.buttonList.add(new OpenButton(hints, Control.LIMBO_LOGOUT, slot + 1, count));
        }
    }

    @SubscribeEvent
    public void onClick(GuiScreenEvent.ActionPerformedEvent.Pre event) {
        if (!(event.button instanceof OpenButton button)) return;
        event.setCanceled(true);
        Minecraft mc = Minecraft.getMinecraft();
        Hints hints = current(mc);
        if (mc.currentScreen != event.gui || hints != button.hints) return;
        switch (button.control) {
            case LIMBO_FACTOR:
            case LIMBO_LOGOUT:
                if (canManage(mc, hints))
                    mc.displayGuiScreen(new LimboAuthScreen(mc, hints, button.control == Control.LIMBO_LOGOUT));
                return;
            case AUTHME_LOGOUT:
                if (hints.prompts.canLogOut()) mc.displayGuiScreen(new Logout(hints));
                return;
            case LOGIN:
                if (!enabled(hints) || hints.prompts.canLogOut()) return;
                break;
        }
        hints.prompts.take(Minecraft.getSystemTime());
        PluginAction action = hints.prompts.suggestion();
        mc.displayGuiScreen(
            new PluginLoginScreen(mc, hints.prompts, action == null ? PluginAction.LOGIN : action, false));
    }

    private static final class Logout extends PluginPromptScreen {

        private final Hints hints;

        Logout(Hints hints) {
            super(
                GuiText.tr("wawelauth.gui.authme.logout_prompt"),
                GuiText.tr("wawelauth.gui.plugin_login.destination", hints.session.getUsername(), hints.address));
            this.hints = hints;
        }

        @Override
        public void initGui() {
            layout(0);
            halfButton(1, false, buttonsY, "gui.cancel", ButtonStyle.NORMAL);
            halfButton(0, true, buttonsY, "wawelauth.gui.plugin_login.logout", ButtonStyle.DANGER);
        }

        @Override
        protected void actionPerformed(GuiButton button) {
            if (mc.currentScreen != this) return;
            mc.displayGuiScreen(null);
            if (button.id == 0 && current(mc) == hints && hints.prompts.canLogOut())
                mc.thePlayer.sendChatMessage("/logout");
        }
    }
}

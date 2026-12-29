package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.Session;
import net.minecraftforge.client.event.GuiScreenEvent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.auth.AuthMeAction;
import industries.angelic.wawelauth.client.auth.AuthMePrompts;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.client.picker.ServerLoginBinding.Assistance;

/** Keep the hint on the play handler so a reconnect cannot reuse a pending form. */
public final class AuthMeControls {

    public interface Connection {

        Hints wawelauth$authMeHints();
    }

    public static final class Hints {

        private final ServerData server;
        private final String address;
        private final Session session;
        private final boolean manual;
        private final AuthMePrompts prompts;

        public Hints(Minecraft mc, ServerData server, Assistance mode) {
            this.server = server;
            address = server.serverIP;
            session = mc.getSession();
            manual = mode == Assistance.AUTHME;
            prompts = new AuthMePrompts(Minecraft.getSystemTime(), manual);
        }

        public void receive(IChatComponent message) {
            prompts.receive(promptText(message), Minecraft.getSystemTime());
        }
    }

    static String promptText(IChatComponent message) {
        // CraftChatMessage uses an empty translation as a container for literal, styled siblings.
        // Never resolve translation keys or arguments (e.g. chat.type.text) into a request.
        if (message == null || interactive(message)) return null;
        StringBuilder text = new StringBuilder();
        if (message instanceof ChatComponentText) text.append(message.getUnformattedTextForChat());
        else if (!(message instanceof ChatComponentTranslation wrapper) || !wrapper.getKey()
            .isEmpty() || wrapper.getFormatArgs().length != 0) return null;
        for (Object sibling : message.getSiblings()) {
            if (!(sibling instanceof ChatComponentText part) || !part.getSiblings()
                .isEmpty() || interactive(part)) return null;
            text.append(part.getUnformattedTextForChat());
            if (text.length() > 256) return null;
        }
        return EnumChatFormatting.getTextWithoutFormattingCodes(text.toString());
    }

    private static boolean interactive(IChatComponent component) {
        ChatStyle style = component.getChatStyle();
        return style.getChatClickEvent() != null || style.getChatHoverEvent() != null;
    }

    private static final class OpenButton extends GuiButton {

        private static final int SIZE = 20;

        private final Hints hints;
        private final boolean logout;

        OpenButton(Hints hints) {
            super(456988, 6, 6, SIZE, SIZE, "");
            this.hints = hints;
            logout = hints.prompts.canLogOut();
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            if (!visible) return;
            super.drawButton(mc, mouseX, mouseY);
            boolean hovered = func_146115_a();
            AccountActionIcon icon = logout ? AccountActionIcon.REMOVE : AccountActionIcon.LOGIN;
            int color = logout ? (hovered ? WawelAuthStyle.TEXT_DANGER_HOVER : WawelAuthStyle.TEXT_DANGER)
                : (hovered ? PopupFrame.TEXT_PRIMARY : PopupFrame.TEXT_BUTTON_IDLE);
            int inset = (SIZE - AccountActionIcon.SIZE) / 2;
            icon.drawWithShadow(mc, xPosition + inset, yPosition + inset, color);
            if (!hovered) return;
            String label = GuiText.tr(logout ? "wawelauth.gui.authme.logout_button" : "wawelauth.gui.authme.button");
            int x = xPosition + SIZE + 4;
            int y = yPosition + (SIZE - mc.fontRenderer.FONT_HEIGHT) / 2;
            PopupFrame.draw(x, y - 4, mc.fontRenderer.getStringWidth(label) + 10, mc.fontRenderer.FONT_HEIGHT + 8);
            mc.fontRenderer.drawString(label, x + 5, y, PopupFrame.TEXT_PRIMARY);
        }
    }

    private static Hints current(Minecraft mc) {
        if (mc.thePlayer == null || mc.isSingleplayer() || !(mc.getNetHandler() instanceof Connection connection))
            return null;
        Hints hints = connection.wawelauth$authMeHints();
        return hints != null && hints.server == mc.func_147104_D()
            && hints.session == mc.getSession()
            && hints.address.equals(hints.server.serverIP) ? hints : null;
    }

    static boolean enabled(Minecraft mc) {
        Hints hints = current(mc);
        return hints != null && (hints.manual || hints.prompts.canLogOut() || hints.prompts.suggestion() != null);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null) return;
        Hints hints = current(mc);
        if (hints == null) return;
        AuthMeAction action = hints.prompts.take(Minecraft.getSystemTime());
        if (action != null) mc.displayGuiScreen(new AuthMeScreen(mc, hints.prompts, action, true));
    }

    @SubscribeEvent
    public void onInit(GuiScreenEvent.InitGuiEvent.Post event) {
        if (!(event.gui instanceof GuiIngameMenu)) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (enabled(mc)) event.buttonList.add(new OpenButton(current(mc)));
    }

    @SubscribeEvent
    public void onClick(GuiScreenEvent.ActionPerformedEvent.Pre event) {
        if (!(event.button instanceof OpenButton button)) return;
        event.setCanceled(true);
        Minecraft mc = Minecraft.getMinecraft();
        Hints hints = current(mc);
        if (mc.currentScreen != event.gui || hints != button.hints || button.logout != hints.prompts.canLogOut())
            return;
        if (button.logout) {
            mc.displayGuiScreen(new Logout(hints));
            return;
        }
        hints.prompts.take(Minecraft.getSystemTime());
        AuthMeAction action = hints.prompts.suggestion();
        mc.displayGuiScreen(new AuthMeScreen(mc, hints.prompts, action == null ? AuthMeAction.LOGIN : action, false));
    }

    private static final class Logout extends PluginPromptScreen {

        private final Hints hints;

        Logout(Hints hints) {
            super(
                GuiText.tr("wawelauth.gui.authme.logout_prompt"),
                GuiText.tr("wawelauth.gui.authme.destination", hints.session.getUsername(), hints.address));
            this.hints = hints;
        }

        @Override
        public void initGui() {
            layout(0);
            halfButton(1, false, buttonsY, "gui.cancel", ButtonStyle.NORMAL);
            halfButton(0, true, buttonsY, "wawelauth.gui.authme.logout", ButtonStyle.DANGER);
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

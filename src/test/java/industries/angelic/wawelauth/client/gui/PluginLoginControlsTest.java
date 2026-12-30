package industries.angelic.wawelauth.client.gui;

import net.minecraft.event.ClickEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;

import org.junit.Assert;
import org.junit.Test;

public class PluginLoginControlsTest {

    private static final String LOGIN = "Please, login with the command: /login <password>";

    @Test
    public void acceptsTheEmptyWrapperFromCraftChatMessage() {
        IChatComponent wrapper = new ChatComponentTranslation("");
        wrapper.appendText("Please, login with the command: ");
        wrapper.appendText("/login <password>");
        Assert.assertEquals(LOGIN, PluginLoginControls.promptText(wrapper));
        Assert.assertEquals(LOGIN, PluginLoginControls.promptText(new ChatComponentText("\u00a7c" + LOGIN)));
    }

    @Test
    public void ignoresTranslatedAndInteractiveMessages() {
        Assert
            .assertNull(PluginLoginControls.promptText(new ChatComponentTranslation("chat.type.text", "Other", LOGIN)));
        Assert.assertNull(PluginLoginControls.promptText(new ChatComponentTranslation("", LOGIN)));
        Assert.assertNull(
            PluginLoginControls
                .promptText(new ChatComponentText("").appendSibling(new ChatComponentTranslation(LOGIN))));
        IChatComponent link = new ChatComponentText(LOGIN);
        link.getChatStyle()
            .setChatClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/login"));
        Assert.assertNull(PluginLoginControls.promptText(link));
        Assert.assertEquals(LOGIN, PluginLoginControls.setupText(link));
        Assert.assertNull(PluginLoginControls.promptText(new ChatComponentTranslation("").appendSibling(link)));
    }
}

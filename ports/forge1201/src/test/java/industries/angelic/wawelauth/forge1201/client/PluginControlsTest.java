package industries.angelic.wawelauth.forge1201.client;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import org.junit.Test;
import static org.junit.Assert.*;

public class PluginControlsTest {
    @Test public void readOnlyFlatVisibleLiterals() {
        var text = Component.empty().append(Component.literal("Hello ").withStyle(ChatFormatting.GREEN))
            .append("§aworld");
        assertEquals("Hello world", PluginControls.literal(text, false));
        assertNull(PluginControls.literal(Component.translatable("chat.type.text", "Hello", "world"), false));
        assertNull(PluginControls.literal(Component.literal("x".repeat(257)), false));
        var click = Component.literal("visible").withStyle(s -> s.withClickEvent(
            new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, "unrelated")));
        assertNull(PluginControls.literal(click, false));
        assertEquals("visible", PluginControls.literal(click, true));
        assertNull(PluginControls.literal(Component.literal("x".repeat(1601)), true));
    }
}

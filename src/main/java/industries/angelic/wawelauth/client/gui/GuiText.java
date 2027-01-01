package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.StatCollector;

/** Translation and pixel fitting for screens that can load before any widget library. */
public final class GuiText {

    private GuiText() {}

    public static String tr(String key) {
        return StatCollector.translateToLocal(key);
    }

    public static String tr(String key, Object... args) {
        return StatCollector.translateToLocalFormatted(key, args);
    }

    public static String ellipsizeToPixelWidth(String text, int width) {
        if (text == null || width <= 0) return "";
        Minecraft mc = Minecraft.getMinecraft();
        FontRenderer font = mc == null ? null : mc.fontRenderer;
        if (font == null || font.getStringWidth(text) <= width) return text;
        String suffix = "...";
        int space = width - font.getStringWidth(suffix);
        if (space <= 0) return font.trimStringToWidth(suffix, width);
        String prefix = font.trimStringToWidth(text, space);
        // A cut between a formatting marker and its color would consume the first dot.
        if (prefix.endsWith("\u00a7")) prefix = prefix.substring(0, prefix.length() - 1);
        return prefix + suffix;
    }
}

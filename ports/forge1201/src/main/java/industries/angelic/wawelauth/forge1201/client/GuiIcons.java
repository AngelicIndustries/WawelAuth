package industries.angelic.wawelauth.forge1201.client;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Tinted WA icons and sprite sheets in scaled GUI coordinates. */
final class GuiIcons {
    private final Map<String, ResourceLocation> icons = new HashMap<>();

    void draw(GuiGraphics g, String path, int x, int y, int w, int h, int color) {
        blit(g, icons.computeIfAbsent(path, ManagerScreen::icon), x, y, w, h, 0, w, color);
    }

    static void blit(GuiGraphics g, ResourceLocation image, int x, int y, int w, int h, int u, int sheet, int color) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            g.setColor((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, (color >>> 24) / 255f);
            g.blit(image, x, y, u, 0, w, h, sheet, h);
        } finally {
            g.setColor(1, 1, 1, 1);
            RenderSystem.disableBlend();
        }
    }
}

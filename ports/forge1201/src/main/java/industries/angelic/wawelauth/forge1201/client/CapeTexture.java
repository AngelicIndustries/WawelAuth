package industries.angelic.wawelauth.forge1201.client;

import industries.angelic.wawelauth.client.capecreator.CapeCreator.PreviewFrames;
import industries.angelic.wawelauth.client.render.animatedcape.CapeAnimation.DecodedGif;
import net.minecraft.Util;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.Tickable;

/** One GL texture per cape. TextureManager stops ticking it when the owning screen or connection releases it. */
final class CapeTexture extends DynamicTexture implements Tickable {
    private final int width, height, count;
    private final DecodedGif sheet;
    private final PreviewFrames preview;
    private int frame = -1;
    private long next;

    CapeTexture(DecodedGif sheet) {
        this(sheet.frameWidth, sheet.frameHeight, sheet.frameCount, sheet, null);
    }

    CapeTexture(PreviewFrames preview) {
        this(preview.width, preview.height, preview.pixels.length, null, preview);
    }

    private CapeTexture(int width, int height, int count, DecodedGif sheet, PreviewFrames preview) {
        super(width, height, false);
        this.width = width;
        this.height = height;
        this.count = count;
        this.sheet = sheet;
        this.preview = preview;
        tick();
    }

    @Override public void tick() {
        long now = Util.getMillis();
        if (frame >= 0 && (count == 1 || now < next)) return;
        var image = getPixels();
        if (image == null) return;
        frame = (frame + 1) % count;
        next = now + Math.max(20, sheet != null ? sheet.frameDelayMs : preview.delaysMs[frame]);
        int[] pixels = sheet != null ? sheet.spriteSheetPixels : preview.pixels[frame];
        for (int y = 0; y < height; y++) {
            int start = (sheet == null ? y : y * count + frame) * width;
            for (int x = 0; x < width; x++) {
                int argb = pixels[start + x];
                image.setPixelRGBA(x, y, (argb & 0xff00ff00) | ((argb >> 16) & 255) | ((argb & 255) << 16));
            }
        }
        upload();
    }
}

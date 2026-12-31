// Adapted from AngelLib GifUtil (2157406, LGPL-3.0).
package industries.angelic.wawelauth.wawelcore.image;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;

public final class GifUtil {

    private GifUtil() {}

    public static boolean isGif(byte[] data) {
        if (data == null || data.length < 6) {
            return false;
        }
        return data[0] == 'G' && data[1] == 'I'
            && data[2] == 'F'
            && data[3] == '8'
            && (data[4] == '7' || data[4] == '9')
            && data[5] == 'a';
    }

    public static class GifData {

        private final BufferedImage[] frames;
        private final int[] delaysMs;

        public GifData(BufferedImage[] frames, int[] delaysMs) {
            this.frames = frames;
            this.delaysMs = delaysMs;
        }

        public int getFrameCount() {
            return frames.length;
        }

        public BufferedImage getFrame(int index) {
            return frames[index];
        }

        public int getDelayMs(int index) {
            return delaysMs[index];
        }
    }

    /**
     * Reads an animated GIF into a GifData using the in-house pure Java reader.
     */
    public static GifData readGif(byte[] gifBytes) throws IOException {
        return NativeGifReader.read(gifBytes);
    }

    /**
     * Scales a frame to the target dimensions using progressive bilinear downscaling.
     * Repeatedly halves each dimension until close to the target, then does one final
     * bicubic step. This avoids the quality loss of a single large bilinear step.
     */
    public static BufferedImage scaleFrame(BufferedImage src, int targetW, int targetH) {
        if (src.getWidth() == targetW && src.getHeight() == targetH) {
            return src;
        }

        BufferedImage current = src;
        int w = current.getWidth();
        int h = current.getHeight();

        // Progressive halving for downscaling
        while (w > targetW * 2 || h > targetH * 2) {
            int nextW = Math.max(w / 2, targetW);
            int nextH = Math.max(h / 2, targetH);
            BufferedImage step = new BufferedImage(nextW, nextH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = step.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(current, 0, 0, nextW, nextH, null);
            g.dispose();
            current = step;
            w = nextW;
            h = nextH;
        }

        // Final step with bicubic
        BufferedImage result = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = result.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(current, 0, 0, targetW, targetH, null);
        g.dispose();
        return result;
    }

    /**
     * Stitches GIF frames into a horizontal sprite sheet.
     */
    public static BufferedImage stitchGif(GifData gif, int frameW, int frameH) {
        int frameCount = gif.getFrameCount();
        BufferedImage spriteSheet = new BufferedImage(frameW * frameCount, frameH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = spriteSheet.createGraphics();
        for (int i = 0; i < frameCount; i++) {
            BufferedImage frame = scaleFrame(gif.getFrame(i), frameW, frameH);
            g.drawImage(frame, i * frameW, 0, null);
        }
        g.dispose();
        return spriteSheet;
    }

    /**
     * Returns the first frame's delay in ms, defaulting to 1000 if zero.
     */
    public static int getFrameDelay(GifData gif) {
        int delay = gif.getDelayMs(0);
        return delay > 0 ? delay : 1000;
    }

}

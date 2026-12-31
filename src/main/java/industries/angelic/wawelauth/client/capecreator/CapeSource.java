package industries.angelic.wawelauth.client.capecreator;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import javax.imageio.ImageIO;

import industries.angelic.wawelauth.wawelcore.image.ApngUtil;
import industries.angelic.wawelauth.wawelcore.image.GifUtil;

/** The picture a cape is made from: the frames of a GIF or APNG with their delays, or a single still image. */
public final class CapeSource {

    /** Used when a GIF frame has no delay, as browsers do. */
    static final int DEFAULT_DELAY_MS = 100;
    private static final int MIN_DELAY_MS = 20;

    final BufferedImage[] frames;
    final int[] delaysMs;

    CapeSource(BufferedImage[] frames, int[] delaysMs) {
        if (frames.length == 0 || frames.length != delaysMs.length) {
            throw new IllegalArgumentException("frames and delays don't match");
        }
        this.frames = frames;
        this.delaysMs = delaysMs;
    }

    public int frameCount() {
        return frames.length;
    }

    public boolean animated() {
        return frames.length > 1;
    }

    /** Reads a GIF, PNG, APNG or JPEG. */
    static CapeSource load(File file) throws IOException {
        byte[] data = Files.readAllBytes(file.toPath());
        if (GifUtil.isGif(data) || ApngUtil.isAnimated(data)) {
            GifUtil.GifData gif = GifUtil.isGif(data) ? GifUtil.readGif(data) : ApngUtil.read(data);
            if (gif == null || gif.getFrameCount() == 0) {
                throw new IOException("The image has no frames.");
            }
            BufferedImage[] frames = new BufferedImage[gif.getFrameCount()];
            int[] delays = new int[frames.length];
            for (int i = 0; i < frames.length; i++) {
                frames[i] = gif.getFrame(i);
                int delay = gif.getDelayMs(i);
                delays[i] = delay <= 0 ? DEFAULT_DELAY_MS : Math.max(MIN_DELAY_MS, delay);
            }
            return new CapeSource(frames, delays);
        }
        BufferedImage image = ImageIO.read(file);
        if (image == null) {
            throw new IOException("Not an image Minecraft can read: " + file.getName());
        }
        return new CapeSource(new BufferedImage[] { image }, new int[] { DEFAULT_DELAY_MS });
    }

    /** A cape file to draw on instead of the solid color: the 64x32 layout at any size, or an old 22x17 cape. */
    static BufferedImage loadBackground(File file) throws IOException {
        BufferedImage image = ImageIO.read(file);
        if (image == null) {
            throw new IOException("Not an image Minecraft can read: " + file.getName());
        }
        if (!isCapeShape(image.getWidth(), image.getHeight())) {
            throw new IOException(
                "Not a cape file: " + image.getWidth()
                    + "x"
                    + image.getHeight()
                    + " is neither a multiple of 64x32 nor of 22x17.");
        }
        return image;
    }

    static boolean isCapeShape(int width, int height) {
        return width > 0 && height > 0
            && (width * CapeLayout.BASE_HEIGHT == height * CapeLayout.BASE_WIDTH && width % CapeLayout.BASE_WIDTH == 0
                || width * CapeLayout.LEGACY_HEIGHT == height * CapeLayout.LEGACY_WIDTH
                    && width % CapeLayout.LEGACY_WIDTH == 0);
    }

}

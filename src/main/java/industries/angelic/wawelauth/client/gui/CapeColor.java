package industries.angelic.wawelauth.client.gui;

/** Preserve the last hue while moving through grey or black. */
public final class CapeColor {

    public static final int WIDTH = 176, HEIGHT = 124, TRACK = 124;
    public int rgb;
    public boolean channels;
    private float hue, saturation, value;

    public float fraction(int row) {
        return channels ? channel(16 - row * 8) / 255f : row == 0 ? hue / 360 : row == 1 ? saturation : value;
    }

    public void slide(int row, int offset) {
        float f = Math.max(0, Math.min(1, offset / (float) (TRACK - 4)));
        if (channels) setChannel(16 - 8 * row, f * 255);
        else if (row == 0) setHsv(f * 360, saturation, value);
        else if (row == 1) setHsv(hue, f, value);
        else setHsv(hue, saturation, f);
    }

    public int trackColor(int row, float f) {
        if (channels) {
            int shift = 16 - 8 * row;
            return rgb & ~(255 << shift) | Math.round(f * 255) << shift;
        }
        if (row == 0) return hsvToRgb(f * 360, 1, 1);
        if (row == 1) return hsvToRgb(hue, f, value);
        return hsvToRgb(hue, saturation, f);
    }

    public void setRgb(int color) {
        rgb = color & 0xFFFFFF;
        float[] hsv = java.awt.Color.RGBtoHSB(rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF, null);
        value = hsv[2];
        if (value > 0) {
            saturation = hsv[1];
            if (saturation > 0) hue = hsv[0] * 360.0f;
        }
    }

    private void setHsv(float hue, float saturation, float value) {
        this.hue = hue;
        this.saturation = saturation;
        this.value = value;
        rgb = hsvToRgb(hue, saturation, value);
    }

    private static int hsvToRgb(float hue, float saturation, float value) {
        return java.awt.Color.HSBtoRGB(hue / 360.0f, saturation, value) & 0xFFFFFF;
    }

    private int channel(int shift) {
        return rgb >> shift & 0xFF;
    }

    private void setChannel(int shift, double channel) {
        int clamped = Math.max(0, Math.min(255, (int) Math.round(channel)));
        setRgb(rgb & ~(0xFF << shift) | clamped << shift);
    }

    private static String withHash(String raw) {
        String text = raw.trim();
        if (text.startsWith("0x") || text.startsWith("0X")) text = text.substring(2);
        return text.startsWith("#") ? text : "#" + text;
    }

    /** "#RRGGBB" or "#RGB"; null for anything else. */
    public static Integer parseHex(String text) {
        String hex = withHash(text).substring(1);
        if (hex.length() == 3) {
            hex = new String(
                new char[] { hex.charAt(0), hex.charAt(0), hex.charAt(1), hex.charAt(1), hex.charAt(2),
                    hex.charAt(2) });
        }
        if (hex.length() != 6 || hex.startsWith("+") || hex.startsWith("-")) return null;
        try {
            return Integer.parseInt(hex, 16);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

package industries.angelic.wawelauth.client.gui;

/** A rectangle in scaled GUI coordinates with an ARGB color. */
@FunctionalInterface
public interface GuiFill {

    void fill(int left, int top, int right, int bottom, int color);
}

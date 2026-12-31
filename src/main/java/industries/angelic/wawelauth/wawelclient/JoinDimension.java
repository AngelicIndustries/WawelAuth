package industries.angelic.wawelauth.wawelclient;

public final class JoinDimension {

    private JoinDimension() {}

    /** Repair only an exact signed-byte truncation. Keep any other mod's replacement intact. */
    public static int resolve(int current, int forgeDimension) {
        return current == (byte) forgeDimension ? forgeDimension : current;
    }
}

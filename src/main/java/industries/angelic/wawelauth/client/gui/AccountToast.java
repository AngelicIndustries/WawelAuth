package industries.angelic.wawelauth.client.gui;

import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;

/** Queue, animation, hit testing and layout shared by the account notice renderers. */
public final class AccountToast {

    public interface Canvas {

        void frame(int x, int y, int offset, int width);

        void tint(int x, int y, int right, int bottom, int color);

        void text(String label, int x, int y, int color);

        void face(int x, int y, int size);
    }

    private static final int FRAME_WIDTH = 160;
    private static final int FRAME_EDGE = 8;
    public static final int HEIGHT = 32;
    private static final int TEXT_X = 30;
    private static final int TEXT_RIGHT_PADDING = 8;
    private static final long SLIDE_MS = 300L;
    private static final long SHOW_MS = 5000L;
    private static final long AFTER_HOVER_MS = 1500L;
    /** Lightens the toast while the mouse is on it, so it reads as clickable. */
    private static final int HOVER_TINT = 0x30FFFFFF;

    private static final Queue<AccountToast> QUEUE = new ConcurrentLinkedQueue<>();
    private static AccountToast current;

    private final Supplier<String> titleSource;
    private final Supplier<String> textSource;
    private String title;
    private String text;
    private String hint;
    private boolean hovered;
    public final UUID profileId;
    public final String profileName;
    public final ClientProvider provider;
    public final long accountId;

    private long hideAtMs = -1L;
    private long lastFrameMs;
    /** How far it has slid in, from 0 to 1. */
    private float shown;
    private int x;
    private int y;
    private int width;

    private AccountToast(Supplier<String> title, Supplier<String> text, UUID profileId, String profileName,
        ClientProvider provider, long accountId) {
        this.titleSource = title;
        this.textSource = text;
        this.profileId = profileId;
        this.profileName = profileName;
        this.provider = provider;
        this.accountId = accountId;
    }

    /**
     * Queues a toast for this account; safe from any thread. The text is read when the toast appears, so it can be
     * translated even when queued before the game's languages are loaded.
     */
    public static void show(Supplier<String> title, Supplier<String> text, UUID profileId, String profileName,
        ClientProvider provider, long accountId) {
        QUEUE.add(new AccountToast(title, text, profileId, profileName, provider, accountId));
    }

    /** Called on the render thread in scaled GUI coordinates. */
    public static AccountToast click(int mouseX, int mouseY) {
        AccountToast toast = current;
        if (toast == null || !toast.contains(mouseX, mouseY)) return null;
        current = null;
        return toast;
    }

    private boolean contains(int mouseX, int mouseY) {
        return shown > 0.5F && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + HEIGHT;
    }

    public static AccountToast frame(long now, int screenWidth, int mouseX, int mouseY, ToIntFunction<String> measure) {
        if (current == null) {
            current = QUEUE.poll();
            if (current == null) return null;
            current.title = current.titleSource.get();
            current.text = current.textSource.get();
            current.hint = ClientPlatform.tr("wawelauth.gui.account_toast.click_to_open");
            current.hideAtMs = now + SLIDE_MS + SHOW_MS;
            current.lastFrameMs = now;
        }
        current.update(now, screenWidth, mouseX, mouseY, measure);
        return current;
    }

    private void update(long now, int screenWidth, int mouseX, int mouseY, ToIntFunction<String> measure) {
        hovered = contains(mouseX, mouseY);
        if (hovered) hideAtMs = Math.max(hideAtMs, now + AFTER_HOVER_MS);

        float step = (now - lastFrameMs) / (float) SLIDE_MS;
        lastFrameMs = now;
        shown = now < hideAtMs ? Math.min(1F, shown + step) : Math.max(0F, shown - step);
        if (shown <= 0F && now >= hideAtMs) {
            current = null;
            return;
        }

        // Wide enough for the hint too, so the toast keeps its size when hovered.
        int textWidth = Math
            .max(measure.applyAsInt(title), Math.max(measure.applyAsInt(text), measure.applyAsInt(hint)));
        width = Math.max(FRAME_WIDTH, TEXT_X + textWidth + TEXT_RIGHT_PADDING);
        x = screenWidth - width;
        float eased = 1F - (1F - shown) * (1F - shown);
        y = Math.round(-(HEIGHT + 4) * (1F - eased));
    }

    public void draw(Canvas canvas) {
        int middle = FRAME_WIDTH - 2 * FRAME_EDGE;
        canvas.frame(x, y, 0, FRAME_EDGE);
        for (int drawn = FRAME_EDGE; drawn < width - FRAME_EDGE; drawn += middle) {
            canvas.frame(x + drawn, y, FRAME_EDGE, Math.min(middle, width - FRAME_EDGE - drawn));
        }
        canvas.frame(x + width - FRAME_EDGE, y, FRAME_WIDTH - FRAME_EDGE, FRAME_EDGE);
        if (hovered) canvas.tint(x + 2, y + 2, x + width - 2, y + HEIGHT - 2, HOVER_TINT);
        canvas.text(title, x + TEXT_X, y + 7, 0xFFFFFF00);
        canvas.text(hovered ? hint : text, x + TEXT_X, y + 18, 0xFFFFFFFF);
        canvas.face(x + 8, y + 8, 16);
    }
}

package industries.angelic.wawelauth.client.gui;

import industries.angelic.wawelauth.wawelclient.platform.ClientPlatform;

public final class ManagerMenu {

    public static final String MANAGER = "wawelauth.gui.account_manager.";
    public static final int ANCHOR_SIZE = 16;
    public static final int PAD = 2, ROW = 16, ICON = 12, LABEL = 4 + ICON + 5;
    public static final int DIVIDER = 5, SAVE_START = 3;
    public static final int HOVER = 0x26FFFFFF;

    public static final class Entry {

        public final String icon;
        public final String label;
        public final Runnable action;

        Entry(String texture, String key, Runnable action) {
            icon = "textures/gui/" + texture + ".png";
            label = ClientPlatform.tr(key);
            this.action = action;
        }
    }

    public final Entry[] entries;
    private final Runnable close;
    public final int x, y, width, height;
    private int focus = -1, lastMouseX, lastMouseY;

    /** A null action leaves the corresponding entry visible and disabled. */
    public ManagerMenu(int screenWidth, int screenHeight, int anchorX, int anchorY,
        java.util.function.ToIntFunction<String> measure, Runnable close, Runnable folder, Runnable config,
        Runnable capeCreator, Runnable saveSkin, Runnable saveCape) {
        this.close = close;
        entries = new Entry[] { new Entry("folder", MANAGER + "open_folder", folder),
            new Entry("gears-sodium", MANAGER + "config", config),
            new Entry("brush", "wawelauth.gui.cape_creator.open", capeCreator),
            new Entry("save", MANAGER + "save_skin", saveSkin), new Entry("save", MANAGER + "save_cape", saveCape) };
        int longest = 0;
        for (Entry entry : entries) longest = Math.max(longest, measure.applyAsInt(entry.label));
        width = Math.min(screenWidth, LABEL + longest + 10);
        height = 2 * PAD + entries.length * ROW + DIVIDER;
        x = Math.max(0, Math.min(anchorX, screenWidth - width));
        int below = anchorY + ANCHOR_SIZE + 1;
        y = below + height <= screenHeight ? below : Math.max(0, anchorY - 1 - height);
    }

    public int top(int index) {
        return y + PAD + index * ROW + (index >= SAVE_START ? DIVIDER : 0);
    }

    private int hit(int mouseX, int mouseY) {
        if (mouseX < x + PAD || mouseX >= x + width - PAD) return -1;
        for (int i = 0; i < entries.length; ++i) {
            if (mouseY >= top(i) && mouseY < top(i) + ROW) return i;
        }
        return -1;
    }

    public int selected(int mouseX, int mouseY) {
        if (lastMouseX != mouseX || lastMouseY != mouseY) focus = -1;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        return focus >= 0 ? focus : hit(mouseX, mouseY);
    }

    private void select(int index) {
        if (index < 0 || entries[index].action == null) return;
        close.run();
        entries[index].action.run();
    }

    public void mouseClicked(int mouseX, int mouseY, int button) {
        if (mouseX < x || mouseX >= x + width || mouseY < y || mouseY >= y + height) close.run();
        else if (button == 0) select(hit(mouseX, mouseY));
    }

    public void enter() {
        select(focus);
    }

    public void move(int step) {
        int index = focus < 0 && step < 0 ? 0 : focus;
        for (int i = 0; i < entries.length; ++i) {
            index = Math.floorMod(index + step, entries.length);
            if (entries[index].action != null) {
                focus = index;
                break;
            }
        }
    }
}

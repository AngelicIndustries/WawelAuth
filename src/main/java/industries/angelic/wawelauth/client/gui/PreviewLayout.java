package industries.angelic.wawelauth.client.gui;

/** Shared framing and mouse tracking for the front and rear player models. */
public final class PreviewLayout {

    private static final int CELL_GAP = 6;
    private static final float PLAYER_HEIGHT = 1.8f;
    private static final float FACE_HEIGHT = 1.75f;

    public enum View {
        MANAGER,
        UPLOAD,
        CREATOR
    }

    public final boolean both;
    public final int front, rear, feet;
    public final float scale, yaw, pitch;

    public PreviewLayout(View view, int x, int y, int width, int height, int mouseX, int mouseY) {
        // The manager centers two 72x66 cells. Upload dialogs use smaller cells, five pixels higher.
        boolean manager = view == View.MANAGER;
        boolean pair = true;
        int cellWidth = manager ? 72 : 64;
        int cellHeight = manager ? 66 : 62;
        int first = x + (width - CELL_GAP) / 2 - cellWidth / 2;
        if (view == View.CREATOR) {
            // The cape editor starts at the left and keeps just the rear view on narrow screens.
            int available = width - 4;
            pair = available >= 52 * 2 + CELL_GAP;
            cellWidth = Math.min(84, pair ? (available - CELL_GAP) / 2 : available);
            cellHeight = 100 * cellWidth / 84;
            first = x + cellWidth / 2;
        }
        both = pair;
        front = first;
        rear = both ? front + cellWidth + CELL_GAP : front;
        cellHeight = Math.min(cellHeight, height - 20);
        scale = cellHeight / PLAYER_HEIGHT;
        // Reserve the mode button row, then lower the player into the free space beside it.
        int rowHeight = height - (manager ? 25 : 26);
        feet = y + (rowHeight + cellHeight) / 2 + (manager ? 13 : 8);
        int face = Math.round(feet - FACE_HEIGHT * scale);
        // A modal sends off-screen coordinates to suspend hover on its parent.
        boolean trackMouse = mouseX >= 0 && mouseY >= 0;
        yaw = trackMouse ? (float) Math.toDegrees(Math.atan2(mouseX - front, 40)) : 0;
        pitch = trackMouse ? (float) Math.atan2(mouseY - face, 40) * 20 : 0;
    }
}

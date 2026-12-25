package industries.angelic.wawelauth.compat.openblocks;

import java.lang.reflect.Field;
import java.util.UUID;

import industries.angelic.wawelauth.WawelAuth;

/** Reads the owner's ID from OpenBlocks' graves. By reflection, as only GTNH's OpenBlocks stores it. */
public final class GraveOwner {

    private static final Field OWNER_ID = find();

    private GraveOwner() {}

    /** The owner's ID; null for old graves and those placed by hand with a name. */
    public static UUID get(Object grave) {
        try {
            return OWNER_ID == null ? null : (UUID) OWNER_ID.get(grave);
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    private static Field find() {
        try {
            Field field = Class.forName("openblocks.common.tileentity.TileEntityGrave")
                .getDeclaredField("ownerId");
            field.setAccessible(true);
            return field.getType() == UUID.class ? field : null;
        } catch (ReflectiveOperationException e) {
            WawelAuth.debug("This OpenBlocks doesn't store the IDs of grave owners");
            return null;
        }
    }
}

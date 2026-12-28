package industries.angelic.wawelauth.compat.openblocks;

import java.lang.reflect.Field;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;

import industries.angelic.wawelauth.WawelAuth;

/** Older GTNH builds can use the same save format as builds with a native ownerId. */
public final class GraveOwner {

    public interface LegacyGrave {

        void wawelauth$recordOwner(UUID id);
    }

    private static final String KEY = "OwnerUUID";

    private static final GraveOwner LEGACY = new GraveOwner(null);
    private static final GraveOwner UNSUPPORTED = new GraveOwner(null);
    private static final ClassValue<GraveOwner> ACCESS = new ClassValue<GraveOwner>() {

        @Override
        protected GraveOwner computeValue(Class<?> type) {
            try {
                Field field = type.getDeclaredField("ownerId");
                if (field.getType() != UUID.class) {
                    WawelAuth.LOG.error("Unsupported grave ownerId type on {}", type);
                    return UNSUPPORTED;
                }
                field.setAccessible(true);
                return new GraveOwner(field);
            } catch (NoSuchFieldException legacy) {
                Class<?> parent = type.getSuperclass();
                return parent == null ? LEGACY : get(parent);
            } catch (RuntimeException e) {
                WawelAuth.LOG.error("Cannot inspect grave ownerId on {}", type, e);
                return UNSUPPORTED;
            }
        }
    };

    private final Field nativeId;

    private GraveOwner(Field nativeId) {
        this.nativeId = nativeId;
    }

    public static GraveOwner forTile(Object grave) {
        return ACCESS.get(grave.getClass());
    }

    public boolean needsStorage() {
        return this == LEGACY;
    }

    public UUID get(Object grave, UUID legacyId) {
        if (needsStorage()) return legacyId;
        if (this == UNSUPPORTED) return null;
        try {
            return (UUID) nativeId.get(grave);
        } catch (IllegalAccessException e) {
            WawelAuth.LOG.error("Cannot read OpenBlocks grave ownerId", e);
            return null;
        }
    }

    public static UUID read(NBTTagCompound tag) {
        if (!tag.hasKey(KEY)) return null;
        String raw = tag.getString(KEY);
        try {
            UUID id = UUID.fromString(raw);
            if (id.toString()
                .equalsIgnoreCase(raw)) return id;
        } catch (IllegalArgumentException ignored) {}
        WawelAuth.LOG.warn("Ignoring malformed OpenBlocks grave OwnerUUID");
        return null;
    }

    public static void write(NBTTagCompound tag, UUID owner) {
        if (owner != null) tag.setString(KEY, owner.toString());
        else tag.removeTag(KEY);
    }
}

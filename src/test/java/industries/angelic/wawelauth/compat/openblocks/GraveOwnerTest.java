package industries.angelic.wawelauth.compat.openblocks;

import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Assert;
import org.junit.Test;

public class GraveOwnerTest {

    private static class OldGrave {
    }

    private static class NativeGrave {

        private UUID ownerId;
    }

    private static class UnexpectedGrave {

        private String ownerId = "WaTwin";
    }

    @Test
    public void onlyMissingFieldUsesSupplementaryStorage() {
        OldGrave old = new OldGrave();
        UUID id = UUID.randomUUID();
        GraveOwner legacy = GraveOwner.forTile(old);
        Assert.assertTrue(legacy.needsStorage());
        Assert.assertEquals(id, legacy.get(old, id));
        UnexpectedGrave unsupported = new UnexpectedGrave();
        GraveOwner unknown = GraveOwner.forTile(unsupported);
        Assert.assertFalse(unknown.needsStorage());
        Assert.assertNull(unknown.get(unsupported, id));
    }

    @Test
    public void nativeOwnerWinsEvenOnASubclassOrAnEmptyRecord() {
        NativeGrave grave = new NativeGrave() {};
        GraveOwner access = GraveOwner.forTile(grave);
        Assert.assertFalse(access.needsStorage());
        Assert.assertNull(access.get(grave, UUID.randomUUID()));
        grave.ownerId = UUID.randomUUID();
        Assert.assertEquals(grave.ownerId, access.get(grave, UUID.randomUUID()));
    }

    @Test
    public void oldBuildUsesOpenBlocksSaveKeyAndClearsStaleIds() {
        NBTTagCompound tag = new NBTTagCompound();
        UUID id = UUID.randomUUID();
        GraveOwner.write(tag, id);
        Assert.assertEquals(id.toString(), tag.getString("OwnerUUID"));
        Assert.assertEquals(id, GraveOwner.read(tag));
        GraveOwner.write(tag, null);
        Assert.assertFalse(tag.hasKey("OwnerUUID"));
        Assert.assertNull(GraveOwner.read(tag));
    }

    @Test
    public void invalidLegacyTagNeverBecomesAnOwner() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("OwnerUUID", "1-2-3-4-5");
        Assert.assertNull(GraveOwner.read(tag));
        tag.setString("OwnerUUID", "WaTwin");
        Assert.assertNull(GraveOwner.read(tag));
        tag.setInteger("OwnerUUID", 4);
        Assert.assertNull(GraveOwner.read(tag));
    }
}

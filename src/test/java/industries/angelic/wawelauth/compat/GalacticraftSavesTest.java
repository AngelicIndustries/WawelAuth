package industries.angelic.wawelauth.compat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

public class GalacticraftSavesTest {

    private static NBTTagList slot(int index) {
        NBTTagList list = new NBTTagList();
        NBTTagCompound item = new NBTTagCompound();
        item.setByte("Slot", (byte) index);
        list.appendTag(item);
        return list;
    }

    @Test
    public void newSaveCannotEraseOrReactivateAnUnreadableRow() {
        String owner = UUID.randomUUID()
            .toString();
        NBTTagCompound old = new NBTTagCompound();
        old.setTag(owner, slot(210));
        old.setString("unclaimed-" + owner, "earlier");
        GalacticraftSaves storage = new GalacticraftSaves();
        Map<String, ItemStack[]> saves = new HashMap<>();
        storage.read(old, saves);
        saves.put(owner, new ItemStack[10]);
        NBTTagCompound saved = new NBTTagCompound();
        storage.write(saved, saves);
        assertEquals(new NBTTagList(), saved.getTag(owner));
        saves.clear();
        NBTTagCompound after = new NBTTagCompound();
        storage.write(after, saves);
        assertFalse(after.hasKey(owner));
        assertEquals("earlier", after.getString("unclaimed-" + owner));
        assertEquals(slot(210), after.getTag("unclaimed-unclaimed-" + owner));
    }

    @Test
    public void existingEquipmentBlocksOnlyAutomaticRecovery() {
        NBTTagCompound data = new NBTTagCompound();
        data.setTag("Inventory", slot(4));
        assertFalse(GalacticraftSaves.hasEquipment(data));
        data.setTag("Inventory", slot(209));
        assertTrue(GalacticraftSaves.hasEquipment(data));
        data.setTag("ExtendedInventoryGC", new NBTTagList());
        assertFalse(GalacticraftSaves.hasEquipment(data));
        data.setTag("ExtendedInventoryGC", slot(0));
        assertTrue(GalacticraftSaves.hasEquipment(data));
    }

    @Test
    public void unclaimedRecordsAreNeverPartiallyLoadedOrDiscarded() {
        GalacticraftSaves storage = new GalacticraftSaves();
        NBTTagCompound data = new NBTTagCompound();
        data.setTag("jack", slot(200));
        data.setTag(
            UUID.randomUUID()
                .toString(),
            slot(210));
        data.setTag(
            UUID.randomUUID()
                .toString(),
            slot(199));
        data.setString(
            UUID.randomUUID()
                .toString(),
            "preserve");
        Map<String, ItemStack[]> saves = new HashMap<>();
        storage.read(data, saves);
        assertTrue(saves.isEmpty());
        NBTTagCompound after = new NBTTagCompound();
        storage.write(after, saves);
        assertEquals(data, after);
    }
}

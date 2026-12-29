package industries.angelic.wawelauth.compat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

import industries.angelic.wawelauth.WawelAuth;

/** GCInv_savefile uses one list per owner, with unsigned slot bytes starting at 200. */
public final class GalacticraftSaves {

    private static final int FIRST = 200;
    private static final int SIZE = 10;
    private final Map<String, NBTBase> unclaimed = new HashMap<>();

    public static boolean hasEquipment(NBTTagCompound player) {
        if (player.hasKey("ExtendedInventoryGC")) {
            return player.getTagList("ExtendedInventoryGC", Constants.NBT.TAG_COMPOUND)
                .tagCount() > 0;
        }
        NBTTagList legacy = player.getTagList("Inventory", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < legacy.tagCount(); i++) {
            int slot = legacy.getCompoundTagAt(i)
                .getByte("Slot") & 255;
            if (slot >= FIRST && slot < FIRST + SIZE) return true;
        }
        return false;
    }

    public void read(NBTTagCompound data, Map<String, ItemStack[]> saves) {
        for (Object raw : data.func_150296_c()) {
            String key = (String) raw;
            NBTBase tag = data.getTag(key);
            ItemStack[] slots = isOwner(key) && tag instanceof NBTTagList list ? decode(list) : null;
            if (slots == null) {
                unclaimed.put(key, tag.copy());
                WawelAuth.LOG.warn(
                    "Unclaimed Galacticraft inventory record {} in GCInv_savefile.dat. Verify the owner and slots before migration.",
                    key);
            } else saves.put(key, slots);
        }
    }

    private static boolean isOwner(String key) {
        if (key.length() != 36) return false;
        try {
            return UUID.fromString(key)
                .toString()
                .equals(key);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private static ItemStack[] decode(NBTTagList list) {
        ItemStack[] slots = new ItemStack[SIZE];
        if (list.tagCount() > SIZE) return null;
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            if (!entry.hasKey("Slot", Constants.NBT.TAG_BYTE)) return null;
            int slot = (entry.getByte("Slot") & 255) - FIRST;
            if (slot < 0 || slot >= SIZE || slots[slot] != null) return null;
            ItemStack item = ItemStack.loadItemStackFromNBT(entry);
            if (item == null) return null;
            slots[slot] = item;
        }
        return slots;
    }

    public void write(NBTTagCompound data, Map<String, ItemStack[]> saves) {
        // If a player saves again after a malformed UUID row, keep both records. Never reactivate the old one.
        for (String owner : saves.keySet()) {
            NBTBase invalid = unclaimed.remove(owner);
            if (invalid == null) continue;
            String backup = "unclaimed-" + owner;
            while (unclaimed.containsKey(backup)) backup = "unclaimed-" + backup;
            unclaimed.put(backup, invalid);
            WawelAuth.LOG.warn("Preserved unreadable Galacticraft inventory {} as {}", owner, backup);
        }
        unclaimed.forEach((key, value) -> data.setTag(key, value.copy()));
        saves.forEach((owner, slots) -> {
            NBTTagList list = new NBTTagList();
            for (int i = 0; i < slots.length; i++) {
                if (slots[i] == null) continue;
                NBTTagCompound tag = slots[i].writeToNBT(new NBTTagCompound());
                tag.setByte("Slot", (byte) (FIRST + i));
                list.appendTag(tag);
            }
            data.setTag(owner, list);
        });
    }
}

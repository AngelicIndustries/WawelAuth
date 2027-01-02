package industries.angelic.wawelauth.mc1201.client;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.function.Predicate;

import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

/** ServerList.load and save swallow I/O errors. Preserve unknown and hidden entries and verify the write. */
final class DroppedServer {
    private DroppedServer() {}

    static boolean save(File directory, CompoundTag entry) {
        return update(directory, rows -> {
            entry.putBoolean("hidden", false);
            return rows.add(entry);
        });
    }

    static boolean update(File directory, Predicate<ListTag> edit) {
        File target = new File(directory, "servers.dat");
        try {
            CompoundTag root = NbtIo.read(target);
            ListTag rows;
            if (root == null) {
                if (target.exists()) return false;
                root = new CompoundTag();
                rows = new ListTag();
                root.put("servers", rows);
            } else {
                if (!(root.get("servers") instanceof ListTag existing)
                    || !existing.isEmpty() && existing.getElementType() != Tag.TAG_COMPOUND) return false;
                rows = existing;
            }
            if (!edit.test(rows)) return true;
            var tmp = Files.createTempFile(directory.toPath(), "servers", ".dat");
            try {
                NbtIo.write(root, tmp.toFile());
                Util.safeReplaceFile(target, tmp.toFile(), new File(directory, "servers.dat_old"));
                return root.equals(NbtIo.read(target));
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException | RuntimeException failed) {
            LogUtils.getLogger().warn("Could not update saved servers", failed);
            return false;
        }
    }
}

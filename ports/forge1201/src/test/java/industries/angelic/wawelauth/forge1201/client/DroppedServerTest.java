package industries.angelic.wawelauth.forge1201.client;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DroppedServerTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private static CompoundTag entry(String address) {
        var row = new CompoundTag();
        row.putString("name", "Demo");
        row.putString("ip", address);
        return row;
    }

    @Test public void appendKeepsExistingBindingsAndHiddenRows() throws IOException {
        File game = folder.getRoot();
        File file = new File(game, "servers.dat");
        assertTrue(DroppedServer.save(game, entry("first")));
        var saved = NbtIo.read(file);
        var previous = saved.getList("servers", Tag.TAG_COMPOUND).getCompound(0);
        previous.putBoolean("hidden", true);
        previous.putLong("wawelAccountId", 1234L);
        saved.putString("otherMod", "keep");
        NbtIo.write(saved, file);
        assertTrue(DroppedServer.save(game, entry("next")));
        var after = NbtIo.read(file);
        assertEquals("keep", after.getString("otherMod"));
        var rows = after.getList("servers", Tag.TAG_COMPOUND);
        assertEquals(2, rows.size());
        assertEquals(previous, rows.getCompound(0));
        assertEquals("next", rows.getCompound(1).getString("ip"));
        assertFalse(rows.getCompound(1).contains("wawelAccountId"));
        assertEquals(saved, NbtIo.read(new File(game, "servers.dat_old")));
    }

    @Test public void unreadableListIsNeverOverwritten() throws IOException {
        File game = folder.getRoot();
        var file = game.toPath().resolve("servers.dat");
        Files.writeString(file, "unreadable");
        assertFalse(DroppedServer.save(game, entry("next")));
        assertEquals("unreadable", Files.readString(file));
    }
}

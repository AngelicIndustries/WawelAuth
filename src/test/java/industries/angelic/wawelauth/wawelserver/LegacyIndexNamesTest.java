package industries.angelic.wawelauth.wawelserver;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class LegacyIndexNamesTest {

    @Rule
    public final TemporaryFolder world = new TemporaryFolder();

    private final List<String> names = new ArrayList<>();

    private void collect() throws IOException {
        LegacyIndexNames.collect(world.getRoot(), (source, name) -> names.add(source + "/" + name));
    }

    @Test
    public void missingIndexesCreateNothing() throws IOException {
        collect();
        assertTrue(names.isEmpty());
        assertArrayEquals(
            new String[0],
            world.getRoot()
                .list());
    }

    @Test
    public void activeAndDormantPositionsCountButLoginsAndModLoadersDoNot() throws IOException {
        File dir = world.newFolder("chickenchunks");
        File file = new File(dir, "players.dat");
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file))) {
            out.writeInt(4);
            out.writeUTF("LoginOnly");
            ints(out, 0, 0);
            out.writeUTF("EmptyDimension");
            ints(out, 1, -1, 0, 0);
            out.writeUTF("Dormant");
            ints(out, 2, -1, 1, 12, 64, -32, 0, 0, 0);
            out.writeUTF("Active");
            ints(out, 0, 2, -1, 12, 64, 0, 2, 0, 32, -12);
        }
        byte[] saved = Files.readAllBytes(file.toPath());
        Files.write(new File(dir, "ChickenChunks.dat").toPath(), new byte[] { 1 });
        Files.write(new File(dir, "loginTimes.dat").toPath(), new byte[] { 1 });
        collect();
        assertEquals(Arrays.asList("ChickenChunks/Dormant", "ChickenChunks/Active"), names);
        assertArrayEquals(saved, Files.readAllBytes(file.toPath()));
    }

    @Test
    public void loaderCountsSpanTheReadBuffer() throws IOException {
        File file = new File(world.newFolder("chickenchunks"), "players.dat");
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file))) {
            out.writeInt(1);
            out.writeUTF("Large");
            ints(out, 0, 1024);
            for (int i = 0; i < 1024; i++) ints(out, 0, i, 64, -i);
        }
        collect();
        assertEquals(Arrays.asList("ChickenChunks/Large"), names);
    }

    @Test
    public void malformedCountsTruncationAndTrailingDataCannotPublishPartialNames() throws IOException {
        File file = new File(world.newFolder("chickenchunks"), "players.dat");
        activeLoader(file);
        byte[] saved = Files.readAllBytes(file.toPath());
        Files.write(file.toPath(), new byte[] { 1 }, StandardOpenOption.APPEND);
        invalid(file);
        Files.write(file.toPath(), Arrays.copyOf(saved, saved.length - 1));
        invalid(file);
        for (int count : new int[] { -1, Integer.MAX_VALUE }) {
            try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file))) {
                out.writeInt(1);
                out.writeUTF("BadCount");
                ints(out, 1, 0, count, 0);
            }
            invalid(file);
        }
    }

    @Test
    public void registeredPetsIncludeAmuletsAndExcludeEmptyAndUnownedEntries() throws IOException {
        File file = new File(world.newFolder("data"), "mocreatures.dat");
        NBTTagCompound data = new NBTTagCompound();
        data.setTag("", pets(false));
        data.setTag("NoOwner", pets(false));
        data.setTag("Released", pets());
        data.setTag("Owner", pets(false, true));
        data.setTag("Amulet", pets(true));
        write(file, data);
        byte[] saved = Files.readAllBytes(file.toPath());
        collect();
        assertEquals(Arrays.asList("MoCreatures/Amulet", "MoCreatures/Owner"), names);
        assertArrayEquals(saved, Files.readAllBytes(file.toPath()));
    }

    @Test
    public void malformedPetRecordsAlsoWithholdValidLoaderNames() throws IOException {
        activeLoader(new File(world.newFolder("chickenchunks"), "players.dat"));
        File file = new File(world.newFolder("data"), "mocreatures.dat");
        NBTTagCompound data = new NBTTagCompound();
        data.setString("WrongType", "pet");
        write(file, data);
        invalid(file);
        NBTTagCompound owner = new NBTTagCompound();
        data.setTag("WrongType", owner);
        write(file, data);
        invalid(file);
        NBTTagList list = new NBTTagList();
        list.appendTag(new NBTTagString("pet"));
        owner.setTag("TamedList", list);
        write(file, data);
        invalid(file);
    }

    private void invalid(File file) {
        IOException error = assertThrows(IOException.class, this::collect);
        assertTrue(
            error.getMessage()
                .contains(file.getName()));
        assertTrue(names.isEmpty());
    }

    private static void activeLoader(File file) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file))) {
            out.writeInt(1);
            out.writeUTF("Loader");
            ints(out, 0, 1, 0, 12, 64, 6);
        }
    }

    private static void ints(DataOutputStream out, int... values) throws IOException {
        for (int value : values) out.writeInt(value);
    }

    private static NBTTagCompound pets(boolean... inAmulet) {
        NBTTagCompound owner = new NBTTagCompound();
        NBTTagList list = new NBTTagList();
        for (boolean stored : inAmulet) {
            NBTTagCompound pet = new NBTTagCompound();
            pet.setString("Owner", "Ignored");
            pet.setInteger("PetId", list.tagCount());
            pet.setBoolean("InAmulet", stored);
            list.appendTag(pet);
        }
        owner.setTag("TamedList", list);
        return owner;
    }

    private static void write(File file, NBTTagCompound data) throws IOException {
        NBTTagCompound root = new NBTTagCompound();
        root.setTag("data", data);
        try (FileOutputStream out = new FileOutputStream(file)) {
            CompressedStreamTools.writeCompressed(root, out);
        }
    }
}

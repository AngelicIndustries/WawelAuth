package industries.angelic.wawelauth.client.gui;

import java.io.File;

import org.junit.After;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import industries.angelic.wawelauth.client.gui.TextureFileDialogs.FilePickerResult.Status;

public class TextureFileDialogsTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();
    private final TextureFileDialogs.Backend original = TextureFileDialogs.backend;

    @After
    public void restore() {
        TextureFileDialogs.backend = original;
    }

    @Test
    public void cancelDoesNotChooseADestination() {
        TextureFileDialogs.backend = (title, directory, name, extensions) -> null;
        Assert.assertEquals(
            Status.CANCELLED,
            TextureFileDialogs.pickTexture("Skin", null, true)
                .getStatus());
        Assert.assertEquals(
            Status.CANCELLED,
            TextureFileDialogs.pickSaveFile("Save", null, "name.png", "png")
                .getStatus());
    }

    @Test
    public void selectedFilesAreValidatedEvenIfDialogIgnoresFilters() throws Exception {
        File cape = tmp.newFile("Example.GIF");
        TextureFileDialogs.backend = (title, directory, name, extensions) -> cape;
        Assert.assertEquals(
            cape,
            TextureFileDialogs.pickTexture("Cape", null, false)
                .getFile());
        Assert.assertEquals(
            Status.ERROR,
            TextureFileDialogs.pickTexture("Skin", null, true)
                .getStatus());
        File jpeg = tmp.newFile("Artwork.jpg");
        TextureFileDialogs.backend = (title, directory, name, extensions) -> jpeg;
        Assert.assertEquals(
            jpeg,
            TextureFileDialogs.pickArtwork("Artwork", null, false)
                .getFile());
        Assert.assertEquals(
            Status.ERROR,
            TextureFileDialogs.pickArtwork("Background", null, true)
                .getStatus());
    }

    @Test
    public void savePreservesCorrectSuffixAndAddsMissingOne() {
        TextureFileDialogs.backend = (title, folder, name, ext) -> new File(folder, name);
        File root = tmp.getRoot();
        Assert.assertEquals(
            new File(root, "a.PNG"),
            TextureFileDialogs.pickSaveFile("Save", root, "a.PNG", "png")
                .getFile());
        Assert.assertEquals(
            new File(root, "b.gif"),
            TextureFileDialogs.pickSaveFile("Save", root, "b", "gif")
                .getFile());
    }
}

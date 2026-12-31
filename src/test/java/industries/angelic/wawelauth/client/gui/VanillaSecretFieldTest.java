package industries.angelic.wawelauth.client.gui;

import org.junit.Assert;
import org.junit.Test;

public class VanillaSecretFieldTest {

    private final VanillaSecretField field = new VanillaSecretField(null);

    @Test
    public void hidingAndRevealingPreservesSelectionAndLeadingZeroes() {
        field.writeText("007");
        field.setCursorPosition(3);
        field.setSelectionPos(1);
        Assert.assertEquals("***", field.getText());
        Assert.assertEquals("**", field.getSelectedText());
        field.reveal(true);
        Assert.assertEquals("07", field.getSelectedText());
        field.reveal(false);
        field.writeText(" 1");
        Assert.assertEquals("0 1", field.value());
        Assert.assertEquals("***", field.getText());
        Assert.assertEquals(3, field.getCursorPosition());
    }

    @Test
    public void pasteRespectsCapacityAndTheUnselectedSuffix() {
        field.setMaxStringLength(5);
        field.setText("abcde");
        field.setCursorPosition(1);
        field.setSelectionPos(3);
        field.writeText("0\n123");
        Assert.assertEquals("a01de", field.value());
        Assert.assertEquals("*****", field.getText());
        field.deleteFromCursor(-1);
        field.deleteFromCursor(1);
        Assert.assertEquals("a0e", field.value());
        field.setSelectionPos(0);
        field.deleteFromCursor(-1);
        Assert.assertEquals("e", field.value());
    }

    @Test
    public void eyeTracksResizedFieldWithoutMovingTheSelection() {
        field.place(10, 20, 120);
        field.setText("abc");
        field.setSelectionPos(1);
        field.mouseClicked(130, 21, 0);
        Assert.assertFalse(field.revealed());
        field.mouseClicked(129, 21, 0);
        Assert.assertTrue(field.revealed());
        Assert.assertTrue(field.isFocused());
        Assert.assertEquals("bc", field.getSelectedText());

        field.place(20, 30, 90);
        field.mouseClicked(129, 21, 0);
        Assert.assertTrue(field.revealed());
        field.mouseClicked(109, 31, 0);
        Assert.assertFalse(field.revealed());
        Assert.assertEquals("**", field.getSelectedText());
        field.showControl(false);
        Assert.assertFalse(field.overControl(109, 31));
    }

    @Test
    public void clearingResetsVisibilityForTheNextQuestion() {
        field.reveal(true);
        field.writeText("one");
        field.clear();
        Assert.assertEquals("", field.value());
        Assert.assertEquals("", field.getText());
        Assert.assertFalse(field.revealed());
        field.writeText("two");
        Assert.assertEquals("***", field.getText());
    }
}

package industries.angelic.wawelauth.client.gui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

public class ConfirmPopupTest extends FakeFormHost implements ConfirmPopup.Surface, PopupView.Canvas {

    private final List<Integer> answers = new ArrayList<>();
    private final ConfirmPopup.Portrait subject = new ConfirmPopup.Portrait("Player", new UUID(0, 1), null);
    private ConfirmPopup.Portrait drawn;

    @Override
    public void face(ConfirmPopup.Portrait portrait, int x, int y, int size) {
        drawn = portrait;
        Assert.assertEquals(18, size);
    }

    @Override
    public void fill(int left, int top, int right, int bottom, int color) {}

    @Override
    public void text(String label, int x, int y, int width, int color, boolean centered) {}

    @Override
    public int accent() {
        return 0;
    }

    private ConfirmPopup prompt() {
        ConfirmPopup.Prompt prompt = new ConfirmPopup.Prompt(
            "100% Ready",
            "Player",
            "Continue?",
            subject,
            "cancel",
            "accept",
            "alternative");
        return new ConfirmPopup(this, prompt, answers::add);
    }

    @Test
    public void portraitAndButtonsKeepTheSameSubjectWhenResized() {
        ConfirmPopup popup = prompt();
        popup.init(480, 270, () -> {});
        Assert.assertEquals("100% Ready", popup.title);
        Assert.assertEquals(3, popup.controls.size());
        PopupView.Control first = popup.controls.get(0);
        Assert.assertEquals(PopupView.Style.PRIMARY, first.style);
        Assert.assertEquals(110, first.x);
        Assert.assertEquals(160, first.y);
        Assert.assertEquals(69, first.width);
        popup.init(320, 240, () -> {});
        Assert.assertEquals(3, popup.controls.size());
        Assert.assertEquals(30, popup.controls.get(0).x);
        popup.draw(this);
        Assert.assertSame(subject, drawn);
    }

    @Test
    public void onlyTheFirstAnswerIsDelivered() {
        for (int index = 0; index < 3; index++) {
            ConfirmPopup popup = prompt();
            popup.init(320, 240, () -> {});
            popup.controls.get(index).press.run();
            popup.close();
        }
        Assert.assertEquals(Arrays.asList(1, 0, 2), answers);
    }

    @Test
    public void closingRemovalDoesNotConfirmIt() {
        ConfirmPopup popup = new ConfirmPopup(this, ConfirmPopup.removeProvider("Local"), answers::add);
        popup.init(320, 240, () -> {});
        Assert.assertEquals(2, popup.controls.size());
        Assert.assertEquals(PopupView.Style.NORMAL, popup.controls.get(0).style);
        Assert.assertEquals(PopupView.Style.DANGER, popup.controls.get(1).style);
        popup.draw(this);
        Assert.assertNull(drawn);
        popup.close();
        popup.controls.get(1).press.run();
        Assert.assertEquals(Collections.singletonList(0), answers);
    }
}

package industries.angelic.wawelauth.client.gui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Assert;
import org.junit.Test;

public class ServerDropPopupTest {

    private static final String URI = "wawelauth-server://add?name=A%20%26%20B%2B&address=%5B%3A%3A1%5D%3A25565";
    private final List<String> events = new ArrayList<>();

    private ServerDropPopup dialog(boolean success) {
        ServerDropPopup popup = new ServerDropPopup(new FakeFormHost(), String::length, link -> {
            events.add(link.address);
            return success;
        }, () -> events.add("saved"), () -> events.add("cancel"));
        popup.init(480, 270, () -> {});
        return popup;
    }

    @Test
    public void webLinkAndDecodedGlfwPathProduceTheSamePreview() {
        ServerLink text = ServerLink.parse(URI);
        ServerLink path = ServerLink.fromDropPath("wawelauth-server:/add?name=A & B+&address=[::1]:25565");
        Assert.assertEquals("A & B+", text.name);
        Assert.assertEquals("[::1]:25565", text.address);
        Assert.assertEquals(text.name, path.name);
        Assert.assertEquals(text.address, path.address);
        Assert.assertNull(ServerLink.fromDropPath("/tmp/wawelauth-server:/add?name=A&address=localhost"));
        Assert.assertNull(ServerLink.parse(URI + "&address=another"));
        Assert.assertNull(ServerLink.parse(URI + "%E2%80%AE"));
        Assert.assertNull(ServerLink.parse(URI.replace("A%20", "%C2%A7k")));
    }

    @Test
    public void laterDropsAndResizeCannotChangeAPendingConfirmation() {
        ServerDropPopup popup = dialog(true);
        Assert.assertTrue(popup.hint());
        Assert.assertTrue(popup.controls.isEmpty());
        popup.offer(ServerLink.parse(URI));
        popup.offer(ServerLink.of("different", "example.invalid"));
        popup.offer(null);
        popup.init(320, 240, () -> {});
        Assert.assertFalse(popup.hint());
        Assert.assertEquals(2, popup.controls.size());
        Assert.assertTrue(events.isEmpty());
        Runnable approve = popup.controls.get(1).press;
        approve.run();
        approve.run();
        popup.close();
        Assert.assertEquals(Arrays.asList("[::1]:25565", "saved"), events);
    }

    @Test
    public void invalidInputDismissesOnlyAHint() {
        ServerDropPopup popup = dialog(true);
        popup.offer(null);
        popup.offer(ServerLink.parse(URI));
        Assert.assertEquals(Collections.singletonList("cancel"), events);
        Assert.assertTrue(popup.controls.isEmpty());
    }

    @Test
    public void saveFailureKeepsTheOriginalConfirmationOpen() {
        ServerDropPopup popup = dialog(false);
        popup.offer(ServerLink.parse(URI));
        int previous = popup.controls.get(1).y;
        popup.controls.get(1).press.run();
        Assert.assertTrue(popup.controls.get(1).y > previous);
        popup.controls.get(0).press.run();
        Assert.assertEquals(Arrays.asList("[::1]:25565", "cancel"), events);
    }

    @Test
    public void anOffscreenAddressCannotBeConfirmed() {
        ServerDropPopup popup = dialog(true);
        popup.offer(ServerLink.parse(URI));
        popup.init(320, 60, () -> {});
        Assert.assertEquals(PopupView.Style.DISABLED, popup.controls.get(1).style);
        popup.controls.get(1).press.run();
        Assert.assertTrue(events.isEmpty());
    }
}

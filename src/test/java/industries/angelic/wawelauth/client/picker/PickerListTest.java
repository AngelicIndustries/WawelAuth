package industries.angelic.wawelauth.client.picker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.client.picker.AccountPicker.Target;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;

public class PickerListTest {

    private AccountPicker picker(Target target, long binding) {
        List<Row> rows = new ArrayList<>();
        for (long id = 12; id > 0; id--) {
            rows.add(new Row(id, "Provider" + id, "Shared label", null, "Alex", AccountStatus.VALID));
        }
        return new AccountPicker(target, binding, rows);
    }

    @Test
    public void emptyServerHasNoEnterActionAndEmptyWorldCanClear() {
        PickerList server = new PickerList(new AccountPicker(Target.SERVER, -1, Collections.emptyList()));
        server.resize(3);
        server.move(1);
        server.scroll(1);
        Assert.assertEquals(0, server.size());
        Assert.assertEquals(-1, server.focus());
        PickerList world = new PickerList(new AccountPicker(Target.NEW_WORLD, -1, Collections.emptyList()));
        Assert.assertEquals(1, world.size());
        Assert.assertNull(world.row(world.focus()));
    }

    @Test
    public void keyboardFocusFollowsTheBoundRowAcrossResizesWithoutSaving() {
        AccountPicker picker = picker(Target.WORLD, 10);
        PickerList list = new PickerList(picker);
        list.resize(4);
        Assert.assertEquals(7, list.first());
        Assert.assertEquals(10, list.row(list.focus()).id);
        list.move(1);
        list.resize(2);
        Assert.assertEquals(11, list.row(list.focus()).id);
        Assert.assertEquals(10, list.first());
        list.resize(20);
        Assert.assertEquals(0, list.first());
        Assert.assertEquals(10, picker.selectedId);
        Assert.assertTrue(picker.isOpen());
        list.move(-list.size());
        Assert.assertNull(list.row(list.focus()));
    }

    @Test
    public void wheelAndPageChangesKeepEnterOnAVisibleRow() {
        for (Target target : Target.values()) {
            PickerList list = new PickerList(picker(target, -1));
            for (int height = 1; height <= 16; height++) {
                list.resize(height);
                for (int delta : new int[] { 3, 4, -1, 20, -20, 1, -1 }) {
                    list.scroll(delta);
                    assertVisible(list, height);
                    list.move(-delta);
                    assertVisible(list, height);
                }
            }
            list.move(list.size());
            Assert.assertEquals(12, list.row(list.focus()).id);
        }
    }

    private static void assertVisible(PickerList list, int height) {
        Assert.assertTrue(list.first() >= 0);
        Assert.assertTrue(list.first() <= Math.max(0, list.size() - height));
        Assert.assertTrue(list.focus() >= list.first());
        Assert.assertTrue(list.focus() < Math.min(list.size(), list.first() + height));
    }

    @Test
    public void keyboardAndClickUseTheSameRowIdentityAndOnlyCommitOnce() {
        AccountPicker picker = picker(Target.JOIN, -1);
        PickerList list = new PickerList(picker);
        list.resize(3);
        list.move(5);
        Row click = list.row(list.first() + 2);
        Assert.assertSame(click, list.row(list.focus()));
        Assert.assertEquals(6, click.id);
        Assert.assertEquals(AccountPicker.Effect.SAVE_AND_JOIN, picker.select(click, click, -1, false));
        Assert.assertEquals(AccountPicker.Effect.IGNORE, picker.select(click, click, -1, false));
    }
}

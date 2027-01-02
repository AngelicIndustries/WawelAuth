package industries.angelic.wawelauth.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

import industries.angelic.wawelauth.client.gui.PickerPopup.Key;
import industries.angelic.wawelauth.client.picker.AccountPicker;
import industries.angelic.wawelauth.client.picker.AccountPicker.Row;
import industries.angelic.wawelauth.client.picker.AccountPicker.Target;
import industries.angelic.wawelauth.wawelclient.AccountStore;
import industries.angelic.wawelauth.wawelclient.data.AccountStatus;

public class PickerPopupTest {

    private final List<String> events = new ArrayList<>();

    private PickerPopup popup(Target target, int count, long selected) {
        List<Row> rows = new ArrayList<>();
        for (int i = 1; i <= count; i++)
            rows.add(new Row(i, "P" + i, "Provider", new UUID(0, i), "Alex", AccountStatus.VALID));
        return new PickerPopup(
            new AccountPicker(target, selected, rows),
            "Example",
            () -> events.add("back"),
            () -> events.add("manager"),
            row -> events.add(row == null ? "launcher" : "select " + row.id),
            row -> events.add("edit " + row.id));
    }

    @Test
    public void optionalDialogsReserveSpaceOnlyWhenSupplied() {
        PickerPopup base = popup(Target.SERVER, 2, -1);
        PickerPopup extended = popup(Target.SERVER, 2, -1);
        extended.dialog("extra", () -> events.add("extra"));
        base.init(480, 270, () -> {});
        extended.init(480, 270, () -> {});
        Assert.assertEquals(base.controls.size() + 1, extended.controls.size());
        PopupView.Control extra = extended.controls.get(extended.controls.size() - 1);
        PopupView.Control manager = extended.controls.get(extended.controls.size() - 2);
        Assert.assertTrue(extra.y > manager.y + manager.height);
        extra.press.run();
        Assert.assertEquals("[extra]", events.toString());
    }

    @Test
    public void serverPickersListOnlySavedProfilesEvenForAnOldLauncherBinding() {
        for (Target target : new Target[] { Target.SERVER, Target.JOIN }) {
            PickerPopup view = popup(target, 1, AccountPicker.LAUNCHER);
            view.init(480, 270, () -> {});
            view.key(Key.ENTER, true);
            view.key(Key.ENTER, false);
        }
        Assert.assertEquals("[edit 1, select 1, edit 1, select 1]", events.toString());
    }

    @Test
    public void emptyServerPickersNeverJoinOnEnter() {
        for (Target target : new Target[] { Target.SERVER, Target.JOIN }) {
            PickerPopup view = popup(target, 0, AccountPicker.UNBOUND);
            view.init(480, 270, () -> {});
            view.key(Key.ENTER, false);
            Assert.assertFalse(events.contains("launcher"));
            Assert.assertTrue(view.controls.size() > 0);
        }
    }

    @Test
    public void worldsCanFollowTheLauncherOrPinItsCurrentIdentity() throws Exception {
        org.junit.rules.TemporaryFolder temp = new org.junit.rules.TemporaryFolder();
        temp.create();
        try (AccountStore store = new AccountStore(temp.getRoot(), temp.getRoot(), ignored -> {})) {
            for (Target target : new Target[] { Target.WORLD, Target.NEW_WORLD }) {
                PickerPopup view = popup(target, 1, -1);
                view.worldFallback(
                    store.worlds.fallback(null, () -> Row.launcher("Alex", new UUID(0, 1), "P1"), () -> null));
                view.init(480, 270, () -> {});
                view.key(Key.ENTER, false);
                view.key(Key.DOWN, false);
                view.key(Key.ENTER, false);
            }
            Assert.assertEquals("[launcher, select 1, launcher, select 1]", events.toString());
        } finally {
            temp.delete();
        }
    }

    @Test
    public void manualPickerEndsWithManageAccountsAndJoinPickerAddsOnlyCancel() {
        PickerPopup view = popup(Target.SERVER, 2, 2);
        view.init(480, 270, () -> {});
        view.key(Key.ENTER, true);
        view.key(Key.ENTER, false);
        view.key(Key.HOME, false);
        view.key(Key.ENTER, true);
        view.key(Key.ENTER, false);
        view.key(Key.TAB, true);
        view.key(Key.ENTER, false);
        Assert.assertEquals("[edit 2, select 2, edit 1, select 1, manager]", events.toString());
        PickerPopup pending = popup(Target.JOIN, 2, 2);
        pending.init(480, 270, () -> {});
        Assert.assertEquals(view.controls.size() + 1, pending.controls.size());
        pending.key(Key.TAB, true);
        pending.key(Key.ENTER, false);
        Assert.assertEquals("back", events.get(events.size() - 1));
    }

    @Test
    public void clippedRowsKeepTheirIdentityAndLeaveTheFooterInPlace() {
        PickerPopup view = popup(Target.WORLD, 24, -1);
        view.automatic("Default", true);
        view.dialog("wawelauth.gui.lan_providers.button", () -> events.add("lan"));
        view.init(320, 180, () -> {});
        int top = view.controls.get(0).y;
        int lan = view.controls.get(view.controls.size() - 1).y;
        view.position(20);
        PopupView.Control clipped = view.controls.get(0);
        Assert.assertEquals(top, clipped.y);
        Assert.assertEquals(12, clipped.height);
        clipped.press.run();
        view.controls.get(1).press.run();
        view.key(Key.END, false);
        Assert.assertEquals(view.maximum(), view.offset());
        view.focus().press.run();
        Assert.assertEquals(lan, view.controls.get(view.controls.size() - 1).y);
        view.controls.get(view.controls.size() - 1).press.run();
        Assert.assertEquals("[select 1, edit 1, select 24, lan]", events.toString());
    }

    @Test
    public void localStyleIsScopedToTheServerProvider() {
        PickerPopup view = popup(Target.JOIN, 2, 1);
        view.local("P2", true, () -> {});
        view.init(480, 270, () -> {});
        Assert.assertEquals("Alex", view.controls.get(0).label);
        Assert.assertEquals("§d§oAlex", view.controls.get(2).label);
        view.controls.get(3).press.run();
        Assert.assertEquals("[edit 2]", events.toString());
    }

    @Test
    public void tabSkipsUnavailableActionsAndLoginCanOnlyStartOnce() {
        PickerPopup view = popup(Target.JOIN, 0, -1);
        view.local(null, true, () -> {});
        view.credentials(() -> events.add("login"), null);
        view.init(320, 180, () -> {});
        view.key(Key.TAB, true);
        view.key(Key.ENTER, false);
        view.key(Key.ENTER, false);
        Assert.assertEquals("[login]", events.toString());
        view.key(Key.TAB, false);
        view.key(Key.ENTER, false);
        Assert.assertEquals("[login, manager]", events.toString());
    }
}

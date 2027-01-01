package industries.angelic.wawelauth.client.gui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import industries.angelic.wawelauth.client.gui.FormPopup.Field;
import industries.angelic.wawelauth.client.gui.FormPopup.Kind;

public class FakeFormHost implements FormPopup.Host {

    public final List<String> events = new ArrayList<>();
    public boolean clipboardAvailable = true;
    public Field focused;

    @Override
    public Field editor(String hint, int limit, Kind kind) {
        return new Field() {

            private String text = "";

            @Override
            public String value() {
                return text;
            }

            @Override
            public void set(String value) {
                text = value;
            }

            @Override
            public void mask() {}

            @Override
            public boolean focused() {
                return focused == this;
            }
        };
    }

    @Override
    public String fit(String text, int width) {
        return text.substring(0, Math.min(text.length(), width));
    }

    @Override
    public List<String> wrap(String text, int width) {
        return Arrays.asList(text.split("\n"));
    }

    @Override
    public void scaled(String text, int x, float y, float scale, int color) {}

    @Override
    public void pasteIcon(int x, int y, boolean hover) {}

    @Override
    public String clipboard() {
        return "  example  ";
    }

    @Override
    public boolean copy(String value) {
        if (!clipboardAvailable) return false;
        events.add("copy " + value);
        return true;
    }

    public void bind(FormPopup popup) {
        popup.init(480, 270, () -> focused = popup.takeFocus());
    }
}

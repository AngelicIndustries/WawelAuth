package industries.angelic.wawelauth.client.gui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Column;
import com.cleanroommc.modularui.widgets.layout.Row;

import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.WawelAuth;
import industries.angelic.wawelauth.wawelclient.WawelClient;

public class ConfirmRemoveProviderScreen extends ParentAwareModularScreen {

    @Override
    public ModularPanel buildUI(ModularGuiContext context) {
        return ModularPanel.defaultPanel("wawelauth_confirm_remove_provider", 340, 144)
            .align(Alignment.Center);
    }

    public ConfirmRemoveProviderScreen(GuiScreen returnTo, String providerName, String title, String subtitle,
        String hintLine) {
        super("wawelauth");
        int textWidthPx = 340 - 20;
        List<String> titleLines = wrapText(title, textWidthPx, 2);
        List<String> subtitleLines = wrapText(subtitle, textWidthPx, 2);
        List<String> hintLines = wrapText(hintLine, textWidthPx, 2);

        ModularPanel panel = getMainPanel();
        WawelAuthStyle.dialog(panel);

        ButtonWidget<?> cancelBtn = new ButtonWidget<>();
        WawelAuthStyle.textButton(cancelBtn.size(64, 18), 56, "wawelauth.gui.common.cancel")
            .onMousePressed(mouseButton -> {
                closeTo(returnTo);
                return true;
            });

        ButtonWidget<?> removeBtn = new ButtonWidget<>();
        WawelAuthStyle.dangerTextButton(removeBtn.size(64, 18), 56, "wawelauth.gui.common.remove")
            .onMousePressed(mouseButton -> {
                removeProvider(providerName);
                closeTo(returnTo);
                return true;
            });

        Column root = new Column();
        root.widthRel(1.0f)
            .heightRel(1.0f)
            .padding(8)
            .background(IDrawable.EMPTY)
            .disableHoverBackground();

        for (String line : titleLines) {
            root.child(
                new TextWidget<>(IKey.str(line)).widthRel(1.0f)
                    .height(14)
                    .color(WawelAuthStyle.THEME_LIGHTER));
        }
        root.child(new Widget<>().size(1, 3));
        for (String line : subtitleLines) {
            root.child(
                new TextWidget<>(IKey.str(line)).widthRel(1.0f)
                    .height(12)
                    .color(WawelAuthStyle.TEXT_SECONDARY));
        }
        root.child(new Widget<>().size(1, 5));
        for (String line : hintLines) {
            root.child(
                new TextWidget<>(IKey.str(line)).widthRel(1.0f)
                    .height(11)
                    .scale(0.85f)
                    .color(WawelAuthStyle.TEXT_DANGER));
        }
        root.child(new Widget<>().expanded())
            .child(
                new Row().widthRel(1.0f)
                    .height(18)
                    .mainAxisAlignment(Alignment.MainAxis.CENTER)
                    .child(cancelBtn)
                    .child(new Widget<>().size(8, 18))
                    .child(removeBtn));

        panel.child(root);
    }

    private void removeProvider(String providerName) {
        WawelClient client = WawelClient.instance();
        if (client == null) {
            return;
        }
        try {
            client.getProviderRegistry()
                .removeProvider(providerName);
        } catch (Exception e) {
            WawelAuth.LOG.warn("Failed to remove local provider '{}': {}", providerName, e.getMessage());
        }
    }

    private void closeTo(GuiScreen returnTo) {
        Minecraft.getMinecraft()
            .displayGuiScreen(returnTo);
    }

    private static List<String> wrapText(String text, int maxWidthPx, int maxLines) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.trim()
            .isEmpty()) {
            lines.add("");
            return lines;
        }

        String[] words = text.trim()
            .split("\\s+");
        StringBuilder line = new StringBuilder();
        for (String word : words) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (Minecraft.getMinecraft().fontRenderer.getStringWidth(candidate) <= maxWidthPx) {
                line.setLength(0);
                line.append(candidate);
                continue;
            }

            if (line.length() > 0) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (lines.size() >= maxLines) {
                break;
            }
            line.append(word);
        }

        if (line.length() > 0 && lines.size() < maxLines) {
            lines.add(line.toString());
        }
        if (lines.isEmpty()) {
            lines.add("");
        }
        int last = lines.size() - 1;
        lines.set(last, GuiText.ellipsizeToPixelWidth(lines.get(last), maxWidthPx));
        return lines;
    }
}

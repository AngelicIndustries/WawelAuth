package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.widgets.TextWidget;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.angellib.util.GuiText;
import industries.angelic.wawelauth.client.auth.AccountForm;

@SideOnly(Side.CLIENT)
final class FormStatus implements AccountForm.View {

    private String text = "";
    private AccountForm.Tone tone = AccountForm.Tone.PROGRESS;
    private String deviceCode;

    static void dispatch(Runnable task) {
        Minecraft.getMinecraft()
            .func_152344_a(task);
    }

    @Override
    public void message(String key, AccountForm.Tone tone) {
        text(GuiText.tr(key), tone);
    }

    @Override
    public void text(String text, AccountForm.Tone tone) {
        this.text = text == null ? "" : text;
        this.tone = tone;
    }

    @Override
    public void deviceCode(String code) {
        deviceCode = code;
    }

    String deviceCode() {
        return deviceCode;
    }

    TextWidget<?> widget(int width) {
        TextWidget<?> label = new TextWidget<>(IKey.dynamic(() -> GuiText.ellipsizeToPixelWidth(text, width)));
        label.tooltipDynamic(
            tooltip -> {
                if (!GuiText.ellipsizeToPixelWidth(text, width)
                    .equals(text)) tooltip.addLine(IKey.str(text));
            })
            .tooltipAutoUpdate(true)
            .color(
                () -> tone == AccountForm.Tone.PROGRESS ? WawelAuthStyle.TEXT_SECONDARY
                    : tone == AccountForm.Tone.ERROR ? WawelAuthStyle.DANGER : WawelAuthStyle.SUCCESS)
            .widthRel(1.0f)
            .height(12);
        return label;
    }
}

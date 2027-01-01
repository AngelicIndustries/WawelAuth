package industries.angelic.wawelauth.forge1201.client;

import static industries.angelic.wawelauth.client.gui.PopupPalette.*;
import static net.minecraft.client.resources.language.I18n.get;

import java.util.List;

import industries.angelic.wawelauth.client.gui.FactorFlow;
import industries.angelic.wawelauth.client.gui.FactorFlow.Stage;
import industries.angelic.wawelauth.wawelclient.FactorClient;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

final class FactorScreen extends AccountPopup {
    private static final String KEY = "wawelauth.gui.factor.";
    private static final int HEADER = 32, FOOTER = 8 + CONTROL_HEIGHT;

    private final FactorFlow flow;
    private final String subject;
    private List<FormattedCharSequence> explanation, feedback;
    private int contentY, qrSize, copyTicks;
    private EditBox password, code;
    private Button submit, copy;

    FactorScreen(Screen parent, industries.angelic.wawelauth.wawelclient.data.ClientAccount account, FactorClient service) {
        super(parent, get(KEY + "title"));
        flow = new FactorFlow(service);
        subject = account.getProfileName() + " @ " + flow.issuer();
    }

    @Override protected void init() {
        Stage stage = flow.stage();
        int w = Math.min(240, width - 4 * FORM_PADDING);
        explanation = stage == Stage.CHECK ? List.of() : font.split(Component.translatable(KEY + stage.explanation), w);
        String status = flow.busy() ? get(KEY + "wait") : flow.error();
        feedback = status.isEmpty() ? List.of() : font.split(Component.literal(status), w).stream().limit(3).toList();
        int fields = HEADER + explanation.size() * FactorFlow.LINE_HEIGHT;
        int h = fields + flow.fieldHeight() + FOOTER;
        if (!feedback.isEmpty()) h += FORM_GAP + feedback.size() * FactorFlow.LINE_HEIGHT;
        qrSize = flow.qrSize(height - 2 * FORM_PADDING - h - FORM_GAP);
        frame(qrSize == 0 ? h : h + qrSize + FORM_GAP);
        contentY = top + fields + FORM_GAP;
        int half = (inner - FORM_GAP) / 2, right = left + half + FORM_GAP, footer = bottom - CONTROL_HEIGHT;
        boolean verify = stage == Stage.VERIFY;
        password = flow.usesPassword()
            ? passwordField(contentY, "wawelauth.gui.credentials.current_password", value(password)) : null;
        int codeY = verify ? keyY() + FactorFlow.LINE_HEIGHT + FORM_GAP : contentY + FactorFlow.STEP;
        code = flow.usesCode() ? inputField(codeY, verify ? "wawelauth.gui.plugin_login.code" : KEY + "code",
            value(code), verify ? 6 : 22, true, verify ? half : inner) : null;
        for (var box : new EditBox[]{password, code}) {
            if (box == null) continue;
            box.active = !flow.busy();
            box.setEditable(!flow.busy());
            box.setResponder(ignored -> updateSubmit());
        }
        if (!flow.busy() && (password != null || code != null)) setInitialFocus(password != null ? password : code);

        copy = submit = null;
        if (stage == Stage.RECOVERY) {
            copy = button(left, footer, half, get(KEY + "copy_codes"), false, this::copy);
            button(right, footer, half, get(KEY + "save"), true, this::onClose);
        } else {
            boolean form = password != null || code != null;
            button(left, footer, form ? half : inner, get("wawelauth.gui.common.close"), false, this::onClose)
                .active = flow.canClose();
            if (verify) copy = button(right, codeY, half, get(KEY + "copy_key"), false, this::copy);
            if (form) {
                String action = verify ? "confirm" : stage == Stage.ON ? "disable" : "enable";
                submit = button(right, footer, half, get(KEY + action), stage != Stage.ON, this::submit);
                updateSubmit();
            }
        }
        if (copy != null) copy.active = !flow.busy();
    }

    private int keyY() {
        return qrSize == 0 ? contentY : contentY + qrSize + FORM_GAP;
    }

    private void updateSubmit() {
        if (submit != null) submit.active = flow.canSubmit(value(password), value(code));
    }

    private void clearFields() {
        if (password != null) password.setValue("");
        if (code != null) code.setValue("");
    }

    private void submit() {
        flow.submit(value(password), value(code));
        clearFields();
        rebuildWidgets();
    }

    private void copy() {
        String text = flow.copyValue();
        if (text == null) return;
        minecraft.keyboardHandler.setClipboard(text);
        copy.setMessage(Component.translatable("wawelauth.gui.common.copied"));
        copyTicks = 40;
        if (code != null) setFocused(code);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        boolean handled = super.mouseClicked(x, y, button);
        // Minecraft focuses a clicked button after running its callback. Resume typing in the code field.
        if (handled && copy != null && getFocused() == copy && code != null) setFocused(code);
        return handled;
    }

    @Override public boolean shouldCloseOnEsc() {
        return flow.canClose();
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (getFocused() instanceof EditBox && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            if (submit != null && submit.active) submit();
            else if (getFocused() == password && code != null) setFocused(code);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void tick() {
        if (flow.tick()) {
            copyTicks = 0;
            rebuildWidgets();
        }
        if (copyTicks > 0 && --copyTicks == 0 && copy != null)
            copy.setMessage(Component.translatable(KEY + (code == null ? "copy_codes" : "copy_key")));
    }

    @Override public void removed() {
        clearFields();
        flow.close();
    }

    @Override protected void content(GuiGraphics g) {
        small(g, subject, left, top + 15, inner, TEXT_SECONDARY);
        if (font.width(subject) * .8f > inner && mouseX >= left && mouseX < left + inner
            && mouseY >= top + 15 && mouseY < top + 25) setTooltipForNextRenderPass(Component.literal(subject));
        int y = top + HEADER;
        for (var line : explanation) {
            g.drawString(font, line, left, y, TEXT_PRIMARY);
            y += FactorFlow.LINE_HEIGHT;
        }
        if (password != null) field(g, password, inner);
        if (code != null) field(g, code);
        if (flow.stage() == Stage.VERIFY) {
            if (qrSize > 0) flow.drawQr(g::fill, width / 2, contentY + qrSize / 2, qrSize);
            g.drawCenteredString(font, flow.key(), width / 2, keyY(), TEXT_PRIMARY);
        }
        for (int i = 0; i < flow.codeCount(); i++)
            g.drawCenteredString(font, flow.recoveryCode(i), width / 2, contentY + i * FactorFlow.CODE_ROW, TEXT_PRIMARY);
        y = bottom - FOOTER - feedback.size() * FactorFlow.LINE_HEIGHT;
        for (var line : feedback) {
            g.drawString(font, line, left, y, flow.busy() ? TEXT_SECONDARY : DANGER);
            y += FactorFlow.LINE_HEIGHT;
        }
    }
}

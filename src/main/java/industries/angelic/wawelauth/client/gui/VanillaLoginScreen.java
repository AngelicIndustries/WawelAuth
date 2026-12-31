package industries.angelic.wawelauth.client.gui;

import java.util.Collections;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiButton;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.client.auth.AccountForm.Tone;
import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.client.gui.PopupFrame.ButtonStyle;
import industries.angelic.wawelauth.wawelclient.LoginMethod;

/** The caller owns navigation and binding. The provider determines which controls are offered. */
@SideOnly(Side.CLIENT)
final class VanillaLoginScreen extends VanillaFormScreen implements LoginFlow.View {

    private static final int SUBMIT = 0, CANCEL = 1, BROWSER = 3, COPY = 4;

    private final LoginFlow flow;
    private final String initialName;
    private final boolean afterRegister;
    private String code, prompt;
    private final BooleanSupplier current;
    private final Consumer<Long> result;
    private StandaloneField username;
    private VanillaSecretField secret;
    private LoginFlow.Input input;
    private GuiButton submit, browser, copy;

    VanillaLoginScreen(String provider, String registered, LoginFlow.Service service, BooleanSupplier current,
        Consumer<Long> result) {
        this(provider, registered, registered != null, service, current, result);
    }

    static VanillaLoginScreen prefilled(String provider, String username, LoginFlow.Service service,
        BooleanSupplier current, Consumer<Long> result) {
        return new VanillaLoginScreen(provider, username, false, service, current, result);
    }

    private VanillaLoginScreen(String provider, String initialName, boolean afterRegister, LoginFlow.Service service,
        BooleanSupplier current, Consumer<Long> result) {
        super(provider);
        this.initialName = initialName;
        this.afterRegister = afterRegister;
        this.current = current;
        this.result = result;
        flow = new LoginFlow(provider, service, task -> mc.func_152344_a(task), this, result);
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        boolean first = username == null;
        if (first) {
            username = new StandaloneField(fontRendererObj, GuiText.tr("wawelauth.gui.common.username"));
            username.setMaxStringLength(64);
            secret = new VanillaSecretField(fontRendererObj);
            if (initialName != null) username.setText(initialName);
            if (afterRegister) message("wawelauth.gui.login.status.after_register", Tone.SUCCESS);
            focusSecret(
                !username.getText()
                    .isEmpty());
        }
        arrange();
        if (first) flow.opened();
    }

    private boolean editing() {
        return input != null || flow.ready();
    }

    private boolean password() {
        return flow.supports(LoginMethod.PASSWORD);
    }

    @Override
    void arrange() {
        boolean offline = flow.supports(LoginMethod.OFFLINE);
        boolean oauth = flow.supports(LoginMethod.OAUTH);
        String heading = offline ? GuiText.tr("wawelauth.gui.login.offline_title") : title("wawelauth.gui.login.title");
        int first = input != null ? Math.max(STEP, textHeight(prompt) + 2)
            : offline ? Math.max(STEP, smallHeight(GuiText.tr("wawelauth.gui.login.offline_notice"), 240) + GAP) : 0;
        int fields = input != null ? first + ROW : !flow.showForm() ? 12 : first + (password() ? STEP + ROW : ROW);
        form(heading, 240, fields, 1, true);
        username.place(left, bodyY + first, formWidth);
        secret.hint(input == null ? GuiText.tr("wawelauth.gui.common.password") : "");
        secret.place(left, bodyY + (input == null ? first + STEP : first), formWidth);
        int count = oauth ? (flow.showForm() ? 4 : 3) : 2;
        action(CANCEL, 0, count, 0, "gui.cancel", ButtonStyle.NORMAL);
        String label = input != null ? "wawelauth.gui.common.continue"
            : offline ? "wawelauth.gui.common.add" : "wawelauth.gui.common.login";
        submit = action(
            SUBMIT,
            1,
            count,
            0,
            oauth && !flow.showForm() ? "wawelauth.gui.common.oauth" : label,
            oauth && !flow.showForm() ? ButtonStyle.NORMAL : ButtonStyle.PRIMARY);
        browser = oauth && flow.showForm()
            ? action(BROWSER, 2, count, 0, "wawelauth.gui.common.oauth", ButtonStyle.NORMAL)
            : null;
        copy = oauth ? action(COPY, count - 1, count, 0, "wawelauth.gui.common.copy", ButtonStyle.NORMAL) : null;
        if (copy != null) copy.enabled = code != null;
        updateButtons();
    }

    private void updateButtons() {
        submit.enabled = editing();
        if (browser != null) browser.enabled = flow.ready();
    }

    @Override
    public void updateScreen() {
        username.updateCursorCounter();
        secret.updateCursorCounter();
    }

    @Override
    int progressColor() {
        // A browser code or second factor asks the player to act, unlike a waiting message.
        return input != null || code != null ? PopupFrame.TEXT_PRIMARY : super.progressColor();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float ticks) {
        background();
        if (input != null) paragraph(prompt, bodyY + 2, PopupFrame.TEXT_SECONDARY);
        else if (flow.showForm()) {
            if (flow.supports(LoginMethod.OFFLINE))
                smallText(GuiText.tr("wawelauth.gui.login.offline_notice"), bodyY + 5.5f);
            username.draw(mouseX, mouseY);
        } else paragraph(
            GuiText.tr("wawelauth.gui.login.status.microsoft_starting"),
            bodyY + 2,
            PopupFrame.TEXT_SECONDARY);
        if (input != null || password()) secret.draw(mouseX, mouseY);
        updateButtons();
        super.drawScreen(mouseX, mouseY, ticks);
        if (code != null && copy != null && copy.func_146115_a())
            drawHoveringText(Collections.singletonList(code), mouseX, mouseY, fontRendererObj);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (editing()) {
            if (input == null && flow.showForm()) username.mouseClicked(x, y, button);
            if (input != null || password()) secret.mouseClicked(x, y, button);
        }
        super.mouseClicked(x, y, button);
    }

    private void focusSecret(boolean focus) {
        boolean active = input != null || password() && focus;
        username.setFocused(flow.showForm() && !active);
        secret.setFocused(active);
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            result.accept(null);
        } else if (editing()) {
            switch (key) {
                case Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER -> submit();
                case Keyboard.KEY_TAB -> focusSecret(username.isFocused());
                default -> {
                    if (username.isFocused()) username.textboxKeyTyped(character, key);
                    else if (secret.isFocused()) secret.textboxKeyTyped(character, key);
                }
            }
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (!button.enabled || !button.visible) return;
        switch (button.id) {
            case CANCEL -> result.accept(null);
            case SUBMIT -> submit();
            case BROWSER -> {
                if (checkProvider()) {
                    secret.clear();
                    flow.browser(username.getText());
                }
            }
            case COPY -> {
                if (code != null) setClipboardString(code);
            }
        }
    }

    private boolean checkProvider() {
        if (current.getAsBoolean()) return true;
        flow.close();
        secret.clear();
        message("wawelauth.gui.login.error.provider_changed", Tone.ERROR);
        return false;
    }

    private void submit() {
        if (!editing() || !checkProvider()) return;
        secret.reveal(false);
        if (input != null) input.submit(secret.value());
        else if (flow.showForm()) flow.submit(username.getText(), secret.value());
        else flow.browser("");
    }

    @Override
    public void prompt(String message, LoginFlow.Input request) {
        input = request;
        prompt = message;
        super.text("", Tone.PROGRESS);
        secret.clear();
        focusSecret(true);
    }

    @Override
    public void text(String text, Tone tone) {
        if (input != null) {
            input = null;
            prompt = null;
            secret.clear();
        }
        super.text(text, tone);
        if (tone == Tone.ERROR) focusSecret(
            !username.getText()
                .trim()
                .isEmpty());
    }

    @Override
    public void deviceCode(String code) {
        this.code = code;
        if (username != null) arrange();
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        flow.close();
        secret.clear();
    }
}

package harness;

import java.io.File;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;

/** Screenshot fixtures only. Compiled into the disposable probe, never into WA. */
public final class WawelGalleryVerbs implements Verbs {
    private static final String WA = "industries.angelic.wawelauth.";
    private static final String GUI = WA + "client.gui.";
    private static final String CLIENT = WA + "wawelclient.";
    private static final String MC = "net.minecraft.client.";
    private static final String OFFLINE = "Offline Account";
    private static final String LOCAL = "WawelAuth@localhost";
    private static final String ROOT = "https://127.0.0.1:1/auth";
    private static final String DEMO = "Demo Realm";
    private static final String FINGERPRINT = String.join("", Collections.nCopies(8, "12345678"));
    private static final UUID PROFILE = UUID.fromString("12345678-1234-4321-8765-123456789abc");
    private Object mc, menu, registry, accounts, server, local, row, overlay;
    private boolean classic;
    private long offlineId, localId;
    private File skin, world;

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }

    // SRG Minecraft classes and optional ModularUI classes only exist inside the running client.
    private static Field field(Object obj, String name) throws Exception {
        for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }

    private static Object get(Object obj, String name) throws Exception {
        return field(obj, name).get(obj);
    }

    private static void set(Object obj, String name, Object value) throws Exception {
        field(obj, name).set(obj, value);
    }

    private static boolean sharedForm(Object screen) {
        return screen.getClass().getSuperclass().getName().equals(GUI + "LegacyFormScreen");
    }

    private static boolean matches(Executable method, Object[] values) {
        Class<?>[] types = method.getParameterTypes();
        if (types.length != values.length) return false;
        for (int i = 0; i < types.length; i++) {
            Class<?> t = types[i];
            if (values[i] == null ? t.isPrimitive()
                    : !t.isInstance(values[i]) && !(t == int.class && values[i] instanceof Integer)
                    && !(t == long.class && values[i] instanceof Long) && !(t == boolean.class && values[i] instanceof Boolean)
                    && !(t == char.class && values[i] instanceof Character)
                    && !(t == float.class && values[i] instanceof Float)) return false;
        }
        return true;
    }

    private static Object make(String type, Object... args) throws Exception {
        for (Constructor<?> c : Class.forName(type).getDeclaredConstructors()) {
            if (!matches(c, args)) continue;
            c.setAccessible(true);
            return c.newInstance(args);
        }
        throw new NoSuchMethodException(type);
    }

    private static Object call(Object obj, String name, Object... args) throws Exception {
        Class<?> start = obj instanceof Class ? (Class<?>) obj : obj.getClass();
        for (Class<?> c = start; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!name.equals(m.getName()) || !matches(m, args)) continue;
                m.setAccessible(true);
                return m.invoke(obj, args);
            }
        }
        throw new NoSuchMethodException(start + "." + name);
    }

    private static Object constant(String type, String key) throws Exception {
        Field f = Class.forName(type).getDeclaredField(key);
        f.setAccessible(true);
        return f.get(null);
    }

    private static Object nav(String method, Object... args) throws Exception {
        return call(Class.forName(GUI + "AccountNavigator"), method, args);
    }

    private Object screen() throws Exception {
        return get(mc, "field_71462_r");
    }

    private Object owner() throws Exception {
        Object gui = screen();
        return classic && Class.forName("com.cleanroommc.modularui.api.IMuiScreen").isInstance(gui)
                ? call(gui, "getScreen") : gui;
    }

    private void display(Object gui) throws Exception {
        call(mc, "func_147108_a", gui);
    }

    private void seed(Object minecraft, boolean modular) throws Exception {
        File game = new File(".").getCanonicalFile();
        check(mc == null && new File(game, "../../.mc-harness-scratch").isFile()
                && new File(game, "harness/wa-fixture").isFile()
                && new File(game, "../../home").getCanonicalFile().equals(new File(System.getProperty("user.home"))),
                "requires a private McHarness fixture");
        Object client = call(Class.forName(CLIENT + "WawelClient"), "instance");
        check(((File) call(client, "getDataDir")).getCanonicalFile().equals(new File(game, "config/wawelauth/client")),
                "unexpected WA data directory");
        check((Boolean) call(Class.forName("cpw.mods.fml.common.Loader"), "isModLoaded", "modularui2") == modular
                && (!modular || !(Boolean) nav("standalone"))
                && !Boolean.getBoolean("wawelauth.vanillaPicker"), "wrong renderer");
        accounts = call(client, "getAccountManager");
        registry = call(client, "getProviderRegistry");
        check(((List<?>) call(accounts, "listAccounts")).isEmpty(), "expected empty account store");
        mc = minecraft;
        classic = modular;
        menu = screen();
        skin = new File(System.getProperty("user.home"), "sample.png");
        world = new File(game, "saves/Gallery");
        check(world.mkdirs() && skin.isFile(), "missing gallery fixtures");
        server = make(MC + "multiplayer.ServerData", "Demo server", "127.0.0.1:25565");
        Object list = make(MC + "multiplayer.ServerList", mc);
        Class<?> binding = Class.forName(CLIENT + "ServerBindingPersistence");
        call(binding, "setActiveServerList", list);
        check((Boolean) call(binding, "addServer", server), "server fixture");
        for (String name : new String[]{"WaAlpha", "WaBeta"}) {
            Object offline = ((CompletableFuture<?>) call(accounts, "authenticate", OFFLINE, name, "")).get();
            offlineId = (Long) call(offline, "getId");
        }
        // No issuer or launcher is contacted. Only names, UI metadata and a display profile are seeded.
        Object caps = call(Class.forName(CLIENT + "ServerCapabilities"), "persistedLocalAuth", ROOT, FINGERPRINT, null);
        Class<?> resolver = Class.forName(CLIENT + "LocalAuthProviderResolver");
        local = call(resolver, "createProvider", LOCAL, ROOT, FINGERPRINT, null, caps);
        Object custom = call(resolver, "createProvider", DEMO, "http://127.0.0.1:1/demo",
                FINGERPRINT.replace('1', 'a'), null, caps);
        call(custom, "setManualEntry", true);
        call(registry, "persistProvider", custom);
        call(registry, "persistProvider", local);
        row = make(CLIENT + "data.ClientAccount");
        call(row, "setProviderName", LOCAL);
        call(row, "setAccessToken", "");
        call(row, "setProfileName", "WaLocal");
        call(row, "setUserUuid", PROFILE.toString());
        call(row, "setProfileUuid", PROFILE);
        call(row, "setStatus", constant(CLIENT + "data.AccountStatus", "VALID"));
        localId = (Long) call(get(accounts, "accountDAO"), "create", row);
        call(row, "setId", localId);
        MinecraftForge.EVENT_BUS.register(this);
    }

    private void click(int id) throws Exception {
        Object gui = screen();
        for (Object b : (List<?>) get(gui, "field_146292_n")) {
            if ((Integer) get(b, "field_146127_k") == id && (Boolean) get(b, "field_146125_m")) {
                check((Boolean) get(b, "field_146124_l"), "disabled button " + id);
                call(gui, "func_146284_a", b);
                return;
            }
        }
        throw new IllegalStateException("missing button " + id);
    }

    private void capabilities(boolean invite, boolean deleteOnly) throws Exception {
        Object query = get(classic ? get(owner(), "state") : owner(), "actions");
        Object policy = constant(WA + "wawelcore.config.RegistrationPolicy", invite ? "INVITE_ONLY" : "OPEN");
        Object result = call(Class.forName(WA + "wawelcore.data.AccountActions"), "available", policy, !deleteOnly, true);
        CompletableFuture<Object> done = CompletableFuture.completedFuture(deleteOnly ? result : call(result, "withFactors"));
        call(query, "invalidate");
        call(query, "update", local, (Function<String, CompletableFuture<Object>>) name -> done);
        if (!classic) call(owner(), "rebuild");
    }

    private void manager(String provider) throws Exception {
        nav("openForProvider", provider, OFFLINE.equals(provider) ? offlineId : LOCAL.equals(provider) ? localId : -1L);
    }

    // Exercise the portable device layout without requesting a code or opening a browser.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void device(boolean expired) throws Exception {
        Class<?> service = Class.forName(WA + "client.auth.LoginFlow$Service");
        Class<?> device = Class.forName(WA + "client.auth.LoginFlow$Device");
        Object sample = Proxy.newProxyInstance(device.getClassLoader(), new Class<?>[]{device}, (obj, method, args) -> {
            if (method.getName().equals("host")) return expired ? null : "demo.invalid";
            if (method.getName().equals("close")) return null;
            throw new AssertionError(method);
        });
        Object fake = Proxy.newProxyInstance(service.getClassLoader(), new Class<?>[]{service}, (obj, method, args) -> {
            switch (method.getName()) {
                case "device": return sample;
                case "loginMethods": return EnumSet.of((Enum) constant(CLIENT + "LoginMethod", "OAUTH"));
                case "beginOAuth":
                    CompletableFuture<Object> result = new CompletableFuture<>();
                    if (expired) result.completeExceptionally(new IllegalStateException("Code expired. Try again."));
                    else ((java.util.function.Consumer<String>) args[3]).accept("DEMO-1234");
                    return result;
                default: throw new AssertionError(method);
            }
        });
        display(make(GUI + "VanillaLoginScreen", DEMO, null, fake, (java.util.function.BooleanSupplier) () -> true,
            (java.util.function.Consumer<Long>) id -> {}));
    }

    private void action(HarnessProbe probe, String step) throws Exception {
        if (step.startsWith("click")) { click(Integer.parseInt(step.substring(5))); return; }
        Object o = owner();
        switch (step) {
            case "back":
                if (overlay != null) { call(overlay, "func_146281_b"); overlay = null; }
                if (screen() != menu) display(menu);
                break;
            case "offline": manager(OFFLINE); break;
            case "custom": manager(DEMO); break;
            case "local": manager(LOCAL); break;
            case "open": case "invite": case "deleteOnly":
                capabilities(step.equals("invite"), step.equals("deleteOnly")); break;
            case "remove":
                if (classic) call(o, "confirmAndRemoveSelectedAccount"); else click(5);
                break;
            case "device": case "deviceRetry": device(step.equals("deviceRetry")); break;
            case "login":
                if (classic) call(o, "handlePrimaryLoginAction"); else click(2);
                break;
            case "register":
                if (classic) call(o, "handlePrimaryRegisterAction"); else click(3);
                break;
            case "credentials":
                if (classic) call(o, "openCredentialDialog"); else click(9);
                break;
            case "overlappingDelete":
                Object deleteForm = get(o, "form");
                check(((List<?>) get(deleteForm, "fields")).size() == 1, "expected a delete-only provider");
                call(get(deleteForm, "current"), "set", "sample");
                // In a 480x270 GUI the first action and the new confirmation overlap at this point.
                call(o, "func_73864_a", 300, 158, 0);
                check((Boolean) call(deleteForm, "confirming"), "a single click must stop at confirmation");
                break;
            case "deleteAccount":
                if (classic) {
                    set(get(o, "state"), "pendingCredentialDeleteAccountId", localId);
                    set(get(o, "state"), "pendingCredentialDeleteAccountName", "WaLocal");
                    call(o, "openCredentialDeleteDialog");
                } else if (sharedForm(o)) {
                    call(get(get(o, "form"), "current"), "set", "sample");
                    click(1);
                } else {
                    call(get(o, "current"), "func_146180_a", "sample");
                    click(2);
                }
                break;
            case "color":
                if (!classic) {
                    click(3);
                    Object picker = screen();
                    Object popup = get(picker, "popup");
                    call(picker, "func_73864_a", (int) call(popup, "hexX") + 4, (int) call(popup, "hexY") + 4, 0);
                    call(picker, "func_73869_a", (char) 1, 30); // Ctrl+A
                    // ScreenVerbs also feeds lwjgl3ify's native text buffer.
                    new ScreenVerbs().run(probe, mc, null, "type", "#367E77");
                    check("#367E77".equals(call(popup, "formatted")), "unexpected color " + call(popup, "formatted")
                            + " for hex " + call(get(picker, "hex"), "func_146179_b"));
                    break;
                }
                call(call(o, "getPanelManager"), "openPanel",
                        make(GUI + "CapeColorPicker", 0x367e77, (java.util.function.IntConsumer) value -> {}), null);
                break;
            case "menu":
                if (classic) {
                    // The normal handler gets its anchor from the button press. Reproduce that
                    // button's bounds in the fixed 480 x 270 GUI before opening the panel.
                    set(o, "menuX", 187);
                    set(o, "menuY", 131);
                    set(o, "menuAboveY", 113);
                    call(get(o, "menuHandler"), "openPanel");
                }
                else { click(10); check(get(o, "menu") != null, "manager menu closed"); }
                break;
            case "android": call(o, "openTexturePickerUnsupportedDialog"); break;
            case "after":
                if (classic) call(get(o, "loginDialog"), "openAfterRegister", LOCAL);
                else call(o, "login", "WaLocal", false);
                break;
            case "challenge":
                Object flow;
                if (classic) {
                    // LoginDialog keeps its LoginFlow in the panel's close callback.
                    Object panel = call(call(o, "getPanelManager"), "getTopMostPanel");
                    Object callback = get(panel, "onCloseAction");
                    flow = null;
                    for (Field f : callback.getClass().getDeclaredFields()) {
                        if (!f.getType().getName().equals(WA + "client.auth.LoginFlow")) continue;
                        f.setAccessible(true);
                        flow = f.get(callback);
                    }
                    check(flow != null, "missing login form");
                } else {
                    Object form = sharedForm(o) ? get(o, "form") : o;
                    flow = get(form, "flow");
                }
                call(get(flow, "view"), "prompt", "Enter an authenticator or recovery code.",
                        make(WA + "client.auth.LoginFlow$Input", flow, null));
                break;
            case "toast":
                call(Class.forName(GUI + "AccountToast"), "show",
                        (java.util.function.Supplier<String>) () -> "Imported account 'WaLocal'",
                        (java.util.function.Supplier<String>) () -> "Wawel Auth", PROFILE, "WaLocal", local, localId);
                break;
            case "creator": call(o, "openCapeCreator"); break;
            case "drop":
                if (classic) call(Class.forName(GUI + "TextureDropOverlay"), "show");
                else nav("dropTexture", skin);
                break;
            case "cape":
                if (classic) call(o, "openTextureUploadDialog", false, skin);
                else { nav("dropTexture", skin); click(2); }
                break;
            case "preview":
                if (classic) call(o, "openTextureUploadDialog", true, skin);
                else { nav("dropTexture", skin); click(1); }
                break;
            case "reset": case "resetCape":
                if (classic) call(o, "attemptTextureReset", constant(WA + "wawelcore.data.TextureType", step.equals("reset") ? "SKIN" : "CAPE"));
                else click(step.equals("reset") ? 18 : 19);
                break;
            case "review": case "longReview":
                String root = "https://auth.example.invalid";
                if (step.equals("longReview"))
                    root += String.join("", Collections.nCopies(64, "/example")) + "/end";
                Object review = make(WA + "client.auth.ProviderDiscovery$Review", "Example realm",
                        root, FINGERPRINT, (Runnable) () -> {});
                if (classic) {
                    Object dialog = get(o, "addProviderDialog");
                    set(dialog, "pendingProvider", review);
                    call(get(dialog, "confirmHandler"), "openPanel");
                } else if (sharedForm(o)) {
                    Object providerForm = get(o, "form");
                    call(providerForm, "review", review);
                    if (step.equals("longReview")) {
                        call(o, "func_73869_a", (char) 0, 208); // Down
                        check((Integer) get(providerForm, "offset") == 1, "address did not scroll");
                        call(providerForm, "scroll", 100);
                    }
                } else {
                    set(o, "review", review);
                    call(o, "func_73866_w_");
                }
                break;
            case "add":
                if (classic) call(o, "openAddProviderDialog"); else click(1);
                break;
            case "managed": case "edit": case "providerProxy": {
                Object target = call(registry, "getProvider", step.equals("edit") ? DEMO : "Ely.by");
                check(target != null, "missing provider");
                if (classic) call(o, step.equals("providerProxy") ? "openProviderProxyDialog"
                        : "openProviderSettingsDialog", target);
                else nav("openProviderForm", menu, target, OFFLINE, offlineId);
                break;
            }
            case "deleteProvider":
                if (classic) {
                    Object editor = call(make(CLIENT + "ProviderForms", registry), "edit", call(registry, "getProvider", DEMO));
                    set(get(o, "state"), "pendingProviderDelete", editor);
                    call(o, "openProviderDeleteDialog");
                } else click(sharedForm(o) ? 1 : 3);
                break;
            case "settingsProxy":
                click(sharedForm(o) ? 0 : 4);
                break;
            case "picker": nav("openPicker", server); break;
            case "world": nav("openForWorld", "Gallery", "Demo world"); break;
            case "proxy":
                nav("openDialog", call(Class.forName(GUI + "PickerTarget"), "server", server),
                        constant(GUI + "PickerTarget$Dialog", "PROXY"));
                break;
            case "lan": nav("openLanAccess", world); break;
            case "orphan":
                nav("confirmProviderRemoval", menu, LOCAL, "Remove local provider?", LOCAL,
                        "No saved servers use this provider.");
                break;
            case "import":
                Object candidate = make(CLIENT + "LauncherAccountImport$Candidate", "Mojang", PROFILE, "WaDemo", "");
                if (classic) call(Class.forName(GUI + "LauncherImportPromptScreen"), "open", candidate);
                else display(call(Class.forName(GUI + "LauncherImportPromptHandler"), "launcher", menu, null, candidate));
                break;
            case "serverHint": case "serverConfirm":
                boolean confirm = step.equals("serverConfirm");
                if (classic) {
                    Class<?> drop = Class.forName(GUI + "ServerDropScreen");
                    if (confirm) call(drop, "showConfirmation", "Demo server", "127.0.0.1:25565");
                    else call(drop, "showHint");
                } else {
                    Object drop = make(GUI + "StandaloneServerDropScreen", menu);
                    display(drop);
                    if (confirm) call(drop, "confirm", "Demo server", "127.0.0.1:25565");
                }
                break;
            case "localConfig": case "clientConfig": case "skinConfig":
                int index = step.equals("localConfig") ? 0 : step.equals("clientConfig") ? 1 : 2;
                Object category = call(get(o, "entryList"), "getListEntry", index);
                display(call(category, "buildChildScreen"));
                break;
            case "config": display(call(Class.forName(GUI + "GuiFactory"), "forAccountManager", menu)); break;
            case "skinOptions": display(make(GUI + "GuiSkinCustomization", menu)); break;
            default: shared(step);
        }
    }

    // Render the real, connection-scoped forms over the menu. No server, input, ticks or submissions.
    private void shared(String step) throws Exception {
        if (step.equals("manageLan")) {
            overlay = make(GUI + "GuiManageLan", menu);
        } else if (step.startsWith("factor")) {
            Object service = make(CLIENT + "FactorClient", accounts, local, row, null);
            overlay = make(GUI + "FactorScreen", row, service, (Runnable) () -> {});
            if (sharedForm(overlay)) {
                Object flow = get(overlay, "flow");
                set(flow, "stage", constant(GUI + "FactorFlow$Stage", step.substring(6)));
                if (step.equals("factorVERIFY")) sampleKey(flow, flow);
                if (step.equals("factorRECOVERY")) set(flow, "recovery", sampleCodes());
            } else {
                // Seed the form before initGui so that opening a screenshot never schedules a status request.
                Object font = get(menu, "field_146289_q");
                set(overlay, "password", make(GUI + "VanillaSecretField", font,
                        call(Class.forName(GUI + "GuiText"), "tr", "wawelauth.gui.credentials.current_password", new Object[0])));
                set(overlay, "code", make(GUI + "VanillaSecretField", font));
                set(overlay, "stage", constant(GUI + "FactorScreen$Stage", step.substring(6)));
                if (step.equals("factorVERIFY")) sampleKey(overlay, overlay);
                if (step.equals("factorRECOVERY")) set(overlay, "recovery", sampleCodes());
            }
        } else {
            String[] parts = step.split("_");
            String plugin = parts[0], page = parts[1];
            boolean limbo = plugin.equals("LIMBOAUTH");
            Object old = call(mc, "func_147104_D");
            call(mc, "func_71351_a", server);
            try {
                Object hints = make(GUI + "PluginLoginControls$Hints", mc, server,
                    constant(WA + "client.picker.ServerLoginBinding$Assistance", plugin), null);
                if (Arrays.asList("REGISTER", "LOGIN", "CODE", "RECONNECT").contains(page)) {
                    boolean reconnect = page.equals("RECONNECT");
                    Object action = constant(WA + "client.auth.PluginAction", reconnect ? "REGISTER" : page);
                    overlay = make(GUI + "PluginLoginScreen", mc, get(hints, "prompts"), action, false);
                    if (reconnect) set(overlay, "disconnect", make(MC + "gui.GuiDisconnected", menu,
                            "disconnect.lost", make("net.minecraft.util.ChatComponentText", "Timed out")));
                } else {
                    String tool = page.equals("LOGOUT") ? limbo ? "LIMBO_LOGOUT" : "AUTHME_LOGOUT" : "FACTOR";
                    overlay = make(GUI + "PluginToolsScreen", hints, constant(GUI + "PluginToolsPopup$Tool", tool));
                }
            } finally { call(mc, "func_71351_a", old); }
        }
        call(overlay, "func_146280_a", mc, get(menu, "field_146294_l"), get(menu, "field_146295_m"));
        if (overlay.getClass().getName().equals(GUI + "PluginToolsScreen")) {
            String page = step.split("_")[1];
            Object form = get(overlay, "form"), setup = get(form, "setup");
            if (page.equals("ENABLE") || page.equals("DISABLE")) {
                set(form, "action", constant(WA + "client.auth.LimboAuthSetup$Action", page));
                page = "FORM";
            }
            if (page.equals("DONE")) set(setup, "result", "disabled");
            if (page.equals("KEY")) sampleKey(setup, form);
            if (page.equals("CODES")) set(setup, "recovery", sampleCodes());
            if (!page.equals("LOGOUT")) call(form, "show", constant(GUI + "PluginToolsPopup$Page", page));
        }
        if (step.endsWith("_RECONNECT") && sharedForm(overlay)) {
            Object form = get(overlay, "form");
            set(form, "prompts", null);
            call(form, "refresh");
        }
        drawn = false;
    }

    private void sampleKey(Object target, Object qrTarget) throws Exception {
        String key = "DEMOSAMPLEDEMOSAMPLEDEMOSAMPLEAA";
        set(target, "key", key);
        set(qrTarget, "qr", call(Class.forName(GUI + "AuthenticatorQr"), "forServer", "demo.invalid", "WaLocal", key));
    }

    private String[] sampleCodes() {
        String[] codes = new String[8];
        for (int i = 0; i < codes.length; i++) codes[i] = "demo-only-code-000" + i;
        return codes;
    }

    private boolean drawn;
    private Exception drawError;

    @SubscribeEvent
    public void draw(GuiScreenEvent.DrawScreenEvent.Post event) {
        if (overlay == null || drawError != null) return;
        try {
            call(overlay, "func_73863_a", -1, -1, 0f);
            drawn = true;
        } catch (Exception e) { drawError = e; }
    }

    private String state() throws Exception {
        if (drawError != null) throw drawError;
        if (overlay != null) return drawn ? overlay.getClass().getSimpleName() : "waiting";
        Object gui = owner();
        if (gui == menu) return "menu";
        if (gui != screen()) {
            Object panel = call(call(gui, "getPanelManager"), "getTopMostPanel");
            if (panel == null) return "waiting";
            return gui.getClass().getSimpleName() + "/" + call(panel, "getName");
        }
        return gui.getClass().getSimpleName();
    }

    // wagallery ID STEP: isolated, synthetic WA views for tests/harness/gui_gallery.py
    public boolean run(HarnessProbe probe, Object minecraft, Object player, String verb, String arg) throws Exception {
        if (!verb.equals("wagallery")) return false;
        String[] parts = arg.split(" ");
        String step = parts[1], reply = "ok";
        if (step.equals("classic") || step.equals("standalone")) seed(minecraft, step.equals("classic"));
        else {
            check(mc == minecraft && menu != null, "gallery not initialized");
            if (step.equals("state")) reply = state();
            else action(probe, step);
        }
        probe.log("wa " + parts[0] + " " + reply);
        return true;
    }
}

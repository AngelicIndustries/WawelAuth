package harness;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.*;

import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Disposable test mod. Drive the packaged SRG client without linking WA or Minecraft into the probe. */
@Mod("wagallery")
public final class ForgeGallery extends GalleryFixture {
    private static final String PORT = WA + "mc1201.client.";
    private final Path requests = Path.of("harness/gallery.request"), replies = Path.of("harness/gallery.response");
    private String id;
    private int frames;
    private Exception error;

    public ForgeGallery() {
        check(Files.isRegularFile(Path.of("harness/wa-gallery")), "expected gallery game directory");
        MinecraftForge.EVENT_BUS.register(this);
    }

    private Object screen() throws Exception { return get(mc, "f_91080_"); }
    private void display(Object screen) throws Exception { call(mc, "m_91152_", screen); }
    private void show(Object owner, Object next) throws Exception {
        call(Class.forName(PORT + "PopupScreen"), "showOver", owner, next);
    }

    private void seed() throws Exception {
        File game = new File(".").getCanonicalFile();
        check(game.getParentFile().equals(new File(System.getProperty("user.home"))), "expected private home");
        Object store = call(Class.forName(PORT + "ClientAccounts"), "store");
        check(((File) get(store, "dataDir")).getCanonicalFile().equals(new File(game, "config/wawelauth/client")),
            "unexpected WA data directory");
        accounts = get(store, "manager");
        registry = get(store, "registry");
        check(((List<?>) call(accounts, "listAccounts")).isEmpty(), "expected empty account store");
        mc = call(Class.forName(MC + "Minecraft"), "m_91087_");
        menu = screen();
        check(menu.getClass().getSimpleName().equals("TitleScreen"), "expected main menu, got " + menu);
        skin = new File(game.getParentFile(), "sample.png");
        world = new File(game, "saves/Gallery");
        check(world.mkdirs() && skin.isFile(), "missing gallery fixtures");
        server = make(MC + "multiplayer.ServerData", "Demo server", "127.0.0.1:25565", false);
        action("picker");
        display(menu);
        seedAccounts();
        checkImport(store);
        checkCallbackPages();
        checkCachedTexture();
    }

    // Exercise the packaged HttpTexture mixin without a launcher account or a network request.
    private void checkCachedTexture() throws Exception {
        Object texture = make(MC + "renderer.texture.HttpTexture", skin, "", null, true, null);
        Object file = call(texture, "wawelauth$cacheFile");
        Object type = constant("com.mojang.authlib.minecraft.MinecraftProfileTexture$Type", "SKIN");
        Object source = call(Class.forName(PORT + "ManagerPreview"), "cachedSource", file, type);
        check(java.util.Arrays.equals(Files.readAllBytes(skin.toPath()), (byte[]) call(source, "read")),
            "export changed the original skin");
    }

    private void checkImport(Object store) throws Exception {
        Class<?> subscriber = Class.forName(PORT + "LauncherImport");
        Object profile = make(CLIENT + "LauncherImportProfile", DEMO, PROFILE, "WaDemo");
        int count = ((List<?>) call(accounts, "listAccounts")).size();
        call(subscriber, "inspect", menu, store, profile);
        press(get(screen(), "popup"), 1);
        check(screen() == menu && ((List<?>) call(accounts, "listAccounts")).size() == count,
            "Not now should dismiss without saving");
        call(subscriber, "inspect", menu, store, profile);
        press(get(screen(), "popup"), 2);
        check(screen() == menu, "dismiss did not return to title");
        call(subscriber, "inspect", menu, store, profile);
        check(screen() == menu && ((List<?>) call(accounts, "listAccounts")).size() == count,
            "suppressed profile reappeared or wrote an account");
    }

    private void press(Object form, int index) throws Exception {
        Object control = ((List<?>) get(form, "controls")).get(index);
        ((Runnable) get(control, "press")).run();
    }

    private void action(String step) throws Exception {
        Object o = screen();
        switch (step) {
            case "offline", "local", "custom" -> display(make(PORT + "ManagerScreen", menu,
                step.equals("offline") ? OFFLINE : step.equals("local") ? LOCAL : DEMO,
                step.equals("offline") ? offlineId : step.equals("local") ? localId : -1L));
            case "open", "invite", "deleteOnly" -> {
                configure(get(o, "actions"), step.equals("invite"), step.equals("deleteOnly"));
                call(o, "rebuild");
            }
            case "add", "login", "register", "remove", "credentials", "menu", "reset", "resetCape" -> {
                String key = switch (step) {
                    case "reset" -> "RESET_SKIN";
                    case "resetCape" -> "REMOVE_CAPE";
                    default -> step.toUpperCase(java.util.Locale.ROOT);
                };
                call(o, "activate", constant(GUI + "ManagerPanel", key));
                if (step.equals("menu")) check(get(o, "menu") != null, "menu closed");
            }
            case "managed", "edit" -> show(o, make(PORT + "ProviderScreen", o,
                call(registry, "getProvider", step.equals("edit") ? DEMO : "Ely.by")));
            case "settingsProxy", "deleteProvider" -> press(get(o, "form"), step.equals("settingsProxy") ? 0 : 1);
            case "deleteAccount", "overlappingDelete" -> {
                Object form = get(o, "form");
                call(get(form, "current"), "set", "sample");
                press(form, step.equals("deleteAccount") ? 1 : 0);
                check((Boolean) call(form, "confirming"), "expected confirmation");
            }
            case "review", "longReview" -> {
                Object form = get(o, "form");
                String root = "https://auth.example.invalid" + (step.equals("review") ? "" : "/example".repeat(64) + "/end");
                call(form, "review", make(WA + "client.auth.ProviderDiscovery$Review", "Example realm", root,
                    FINGERPRINT, (Runnable) () -> {}));
                if (step.equals("longReview")) call(form, "scroll", 100);
            }
            case "after" -> show(o, make(PORT + "SignInScreen", o, LOCAL, get(o, "destination"), "WaLocal",
                make(CLIENT + "AccountLogins", accounts), (LongConsumer) ignored -> {}, true));
            case "challenge" -> {
                Object flow = get(get(o, "form"), "flow");
                call(get(flow, "view"), "prompt", "Enter an authenticator or recovery code.",
                    make(WA + "client.auth.LoginFlow$Input", flow, null));
            }
            case "device", "deviceRetry" -> {
                Object login = make(PORT + "SignInScreen", menu, DEMO, null, "", null, null, false);
                Object service = deviceService(step.equals("deviceRetry"));
                set(login, "create", (Supplier<Object>) () -> {
                    try {
                        return make(GUI + "LoginPopup", login, DEMO, null, "", false, service, mc,
                            (BooleanSupplier) () -> true, (Consumer<Long>) ignored -> {});
                    } catch (Exception e) { throw new IllegalStateException(e); }
                });
                display(login);
            }
            case "creator" -> show(o, make(PORT + "CapeScreen", o, get(o, "panel")));
            case "color" -> {
                call(o, "pick");
                call(get(screen(), "hex"), "m_94144_", "#367E77");
            }
            case "drop", "cape", "preview" -> {
                Object editor = make(PORT + "TextureScreen", o, get(o, "panel"));
                if (step.equals("drop")) call(editor, "offer", skin);
                else call(editor, "select", constant(WA + "wawelcore.data.TextureType", step.equals("cape") ? "CAPE" : "SKIN"),
                    step.equals("cape") ? new File(skin.getParentFile(), "cape.png") : skin);
            }
            case "picker", "proxy" -> {
                Object picker = make(PORT + "PickerScreen", make(MC + "gui.screens.multiplayer.JoinMultiplayerScreen", menu),
                    server, false);
                set(picker, "started", true); // No status query.
                show(menu, picker);
                checkSavedRows(picker);
                if (step.equals("proxy")) call(picker, "proxy");
            }
            case "trust", "conflict" -> {
                Object offer = make(CLIENT + "LocalProviderTrust", ROOT, FINGERPRINT, null, step.equals("conflict"));
                show(o, make(PORT + "LocalAuthScreen", o, server, offer, constant(GUI + "LocalAuthPopup$Action", "REVIEW")));
            }
            case "import" -> call(Class.forName(PORT + "LauncherImport"), "inspect", menu,
                call(Class.forName(PORT + "ClientAccounts"), "store"),
                make(CLIENT + "LauncherImportProfile", "Mojang", PROFILE, "WaDemo"));
            case "orphan" -> call(Class.forName(PORT + "OrphanProvider"), "confirm", menu, local, (Runnable) () -> {});
            case "serverHint" -> show(menu, make(PORT + "ServerDropScreen", menu));
            case "serverConfirm" -> call(menu, "m_7400_", List.of(Path.of(
                "wawelauth-server:/add?name=Demo server&address=127.0.0.1:25565")));
            case "toast" -> {
                Object store = call(Class.forName(PORT + "ClientAccounts"), "store");
                Object profile = make(CLIENT + "LauncherImportProfile", "Mojang", PROFILE, "WaLocal");
                int before = ((List<?>) call(accounts, "listAccounts")).size();
                call(Class.forName(PORT + "LauncherImport"), "inspect", o, store, profile);
                press(get(screen(), "popup"), 0);
                check(screen() == o, "Import should return to its parent without a second sign-in");
                call(Class.forName(PORT + "LauncherImport"), "inspect", o, store, profile);
                check(screen() == o && ((List<?>) call(accounts, "listAccounts")).size() == before + 1,
                    "import should save once and recognize the profile on the next launch");
            }
            case "world" -> show(menu, make(PORT + "WorldPicker", menu, make(CLIENT + "WorldChoice", world), "Demo world"));
            case "lan" -> show(menu, make(PORT + "LanAccessScreen", menu, world));
            case "manageLan" -> manageLan();
            case "config" -> ((Runnable) call(Class.forName(PORT + "SettingsScreen"), "openFrom", menu)).run();
            case "skinOptions" -> display(make(MC + "gui.screens.SkinCustomizationScreen", menu, get(mc, "f_91066_")));
            default -> {
                if (step.startsWith("rule")) show(o, make(PORT + "SettingsScreen$Rules", o,
                    constant(CLIENT + "ClientSettings$Rule", step.substring(4))));
                else if (step.startsWith("factor")) {
                    Object service = make(CLIENT + "FactorClient", accounts, local, row, null);
                    Object factor = make(PORT + "FactorScreen", menu, row, service);
                    Object flow = get(factor, "flow");
                    boolean recovered = step.equals("factorRECOVERED");
                    set(service, "remaining", 7);
                    set(service, "recentRecovery", recovered);
                    set(flow, "stage", constant(GUI + "FactorFlow$Stage", recovered ? "REPLACE" : step.substring(6)));
                    if (step.equals("factorVERIFY")) sampleKey(flow, flow);
                    if (step.equals("factorRECOVERY")) set(flow, "recovery", sampleCodes());
                    display(factor);
                } else plugin(step);
            }
        }
    }

    // Like the legacy preview, draw the real popup without publishing a world or ticking its controls.
    private void manageLan() throws Exception {
        Object screen = make(PORT + "ManageLanScreen", null, null);
        Class<?> host = Class.forName(GUI + "ManageLanPopup$Host");
        Object inactive = java.lang.reflect.Proxy.newProxyInstance(host.getClassLoader(), new Class<?>[]{host},
            (proxy, method, args) -> switch (method.getName()) {
                case "port", "relay" -> null;
                case "modeLabel" -> call(screen, "modeLabel", args[0]);
                default -> throw new IllegalStateException("Unexpected LAN action " + method);
            });
        Object survival = constant("net.minecraft.world.level.GameType", "SURVIVAL");
        set(screen, "view", make(GUI + "ManageLanPopup", inactive, List.of(survival), survival, false, true));
        call(screen, "m_6575_", mc, 480, 270);
        overlay = screen;
    }

    // Draw the actual forms without a connection, without ticking them and without submitting anything.
    private void plugin(String step) throws Exception {
        String[] parts = step.split("_");
        String plugin = parts[0], page = parts[1];
        Object mode = constant(WA + "client.picker.ServerLoginBinding$Assistance", plugin);
        call(server, "wawelauth$forms", call(mode, "bind", "127.0.0.1:25565"));
        Object listener = make(MC + "multiplayer.ClientPacketListener", mc, menu, null, server,
            make("com.mojang.authlib.GameProfile", PROFILE, "Player"), null);
        Object context = make(PORT + "PluginControls$Context", listener, server, null);
        boolean login = List.of("REGISTER", "LOGIN", "CODE", "RECONNECT").contains(page);
        if (login) {
            Object action = constant(WA + "client.auth.PluginAction", page.equals("RECONNECT") ? "REGISTER" : page);
            overlay = make(PORT + "PluginForm", context, action, false, null);
        } else {
            String tool = page.equals("LOGOUT") ? plugin.equals("AUTHME") ? "AUTHME_LOGOUT" : "LIMBO_LOGOUT" : "FACTOR";
            overlay = make(PORT + "PluginTools", context, constant(GUI + "PluginToolsPopup$Tool", tool));
        }
        call(overlay, "m_6575_", mc, 480, 270);
        if (!login) seedTool(page);
        if (page.equals("RECONNECT")) {
            Object form = get(overlay, "form");
            set(form, "prompts", null);
            call(form, "refresh");
        }
    }

    @SubscribeEvent
    public void draw(ScreenEvent.Render.Post event) {
        if ((id == null && overlay == null) || error != null) return;
        try {
            if (overlay != null) {
                // As in a native Forge GUI layer, draw above the menu's depth range.
                Object pose = call(event.getGuiGraphics(), "m_280168_");
                call(pose, "m_85836_");
                try {
                    call(pose, "m_252880_", 0f, 0f, 400f);
                    call(overlay, "m_88315_", event.getGuiGraphics(), -1, -1, 0f);
                } finally { call(pose, "m_85849_"); }
            }
            if (id != null && event.getScreen() == screen()) frames++;
        } catch (Exception e) { error = e; }
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) throws Exception {
        if (event.phase != TickEvent.Phase.END) return;
        try {
            if (id == null) {
                if (!Files.exists(requests)) return;
                String[] args = Files.readString(requests).split(" ");
                Files.delete(requests);
                id = args[0];
                frames = 0;
                error = null;
                if (mc == null) seed();
                overlay = null;
                if (screen() != menu) display(menu);
                for (int i = 1; i < args.length; i++) action(args[i]);
            } else {
                if (error != null) throw error;
                if (frames < 5) return;
                Object current = overlay == null ? screen() : overlay;
                if (id.startsWith("hover_")) checkTooltip(current);
                String state = current.getClass().getSimpleName();
                if (state.isEmpty()) state = get(current, "form").getClass().getSimpleName();
                Files.writeString(replies, id + " " + state);
                id = null;
            }
        } catch (Exception e) {
            StringWriter trace = new StringWriter();
            e.printStackTrace(new PrintWriter(trace));
            Files.writeString(replies, id + " ERROR " + trace);
            id = null;
            overlay = null;
        }
    }
}

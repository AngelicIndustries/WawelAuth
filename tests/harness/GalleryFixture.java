package harness;

import java.io.File;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** Shared synthetic data and reflection for the two disposable gallery probes. */
abstract class GalleryFixture {
    static final String WA = "industries.angelic.wawelauth.";
    static final String GUI = WA + "client.gui.";
    static final String CLIENT = WA + "wawelclient.";
    static final String MC = "net.minecraft.client.";
    static final String OFFLINE = "Offline Account";
    static final String LOCAL = "WawelAuth@localhost";
    static final String ROOT = "https://127.0.0.1:1/auth";
    static final String DEMO = "Demo Realm";
    static final String FINGERPRINT = String.join("", Collections.nCopies(8, "12345678"));
    static final UUID PROFILE = UUID.fromString("12345678-1234-4321-8765-123456789abc");
    Object mc, menu, registry, accounts, server, local, row, overlay;
    long offlineId, localId;
    File skin, world;

    static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }

    // SRG Minecraft classes and optional ModularUI classes only exist inside the running client.
    static Field field(Object obj, String name) throws Exception {
        for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }

    static Object get(Object obj, String name) throws Exception {
        return field(obj, name).get(obj);
    }

    static void set(Object obj, String name, Object value) throws Exception {
        field(obj, name).set(obj, value);
    }

    static boolean matches(Executable method, Object[] values) {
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

    static Object make(String type, Object... args) throws Exception {
        for (Constructor<?> c : Class.forName(type).getDeclaredConstructors()) {
            if (!matches(c, args)) continue;
            c.setAccessible(true);
            return c.newInstance(args);
        }
        throw new NoSuchMethodException(type);
    }

    static Object call(Object obj, String name, Object... args) throws Exception {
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

    static Object constant(String type, String key) throws Exception {
        Field f = Class.forName(type).getDeclaredField(key);
        f.setAccessible(true);
        return f.get(null);
    }

    void checkTooltip(Object manager) throws Exception {
        check(call(get(manager, "drawing"), "tooltip") != null, "expected a manager tooltip");
    }

    void checkSavedRows(Object screen) throws Exception {
        Object list = get(get(screen, "popup"), "list");
        int saved = ((List<?>) call(accounts, "listAccounts")).size();
        check(((Integer) call(list, "size")) == saved, "server picker must show only saved accounts");
    }

    // Render each result in the packaged client's language environment. No browser or sign-in is needed.
    static void checkCallbackPages() throws Exception {
        Class<?> callback = Class.forName(CLIENT + "oauth.MicrosoftOAuthClient");
        for (int outcome = 0; outcome < 4; outcome++) {
            String page = (String) call(callback, "buildCallbackPageHtml", outcome != 1, outcome == 0, outcome != 2);
            check(!page.contains("wawelauth.oauth.callback."), "untranslated sign-in page");
            check(page.contains("data:image/png;base64,"), "missing sign-in logo");
        }
    }

    void seedAccounts() throws Exception {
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
    }

    void configure(Object query, boolean invite, boolean deleteOnly) throws Exception {
        Object policy = constant(WA + "wawelcore.config.RegistrationPolicy", invite ? "INVITE_ONLY" : "OPEN");
        Object result = call(Class.forName(WA + "wawelcore.data.AccountActions"), "available", policy, !deleteOnly, true);
        CompletableFuture<Object> done = CompletableFuture.completedFuture(deleteOnly ? result : call(result, "withFactors"));
        call(query, "invalidate");
        call(query, "update", local, (Function<String, CompletableFuture<Object>>) name -> done);
    }

    // Exercise the portable device layout without requesting a code or opening a browser.
    @SuppressWarnings({"unchecked", "rawtypes"})
    Object deviceService(boolean expired) throws Exception {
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
        return fake;
    }

    void seedTool(String page) throws Exception {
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

    void sampleKey(Object target, Object qrTarget) throws Exception {
        String key = "DEMOSAMPLEDEMOSAMPLEDEMOSAMPLEAA";
        set(target, "key", key);
        set(qrTarget, "qr", call(Class.forName(GUI + "AuthenticatorQr"), "forServer", "demo.invalid", "WaLocal", key));
    }

    String[] sampleCodes() {
        String[] codes = new String[8];
        for (int i = 0; i < codes.length; i++) codes[i] = "demo-only-code-000" + i;
        return codes;
    }

}

package industries.angelic.wawelauth.wawelclient;

import java.io.IOException;
import java.net.URI;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import industries.angelic.wawelauth.client.auth.LoginFlow;
import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization;

/** A single browser form. Only the provider can supply the verification page. */
public final class DeviceLogin implements LoginFlow.Device {

    private final DeviceAuthorization grant;
    private final DeviceAuthorization.Http http;
    private final Consumer<URI> browser;
    private volatile URI page;
    private volatile boolean closed;

    public DeviceLogin(TrustedProvider provider, Consumer<URI> browser, DeviceAuthorization.Http http) {
        this.grant = new DeviceAuthorization(java.util.Objects.requireNonNull(provider.browser()));
        this.http = http;
        this.browser = browser;
    }

    @Override
    public String host() {
        URI current = page;
        return current == null ? null : current.getHost();
    }

    @Override
    public void open() {
        URI current = page;
        if (current != null && !closed) browser.accept(current);
    }

    @Override
    public void close() {
        closed = true;
        page = null;
    }

    public CompletableFuture<DeviceAuthorization.LoginResult> start(Consumer<String> code, Executor worker) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (closed) throw new IOException();
                DeviceAuthorization.Prompt prompt = grant.begin(http, true);
                if (closed) throw new IOException();
                page = prompt.page;
                code.accept(prompt.userCode);
                return grant.await(http, prompt, () -> closed);
            } catch (DeviceAuthorization.CodeExpiredException expired) {
                throw new IllegalStateException(expired.getMessage());
            } catch (DeviceAuthorization.HttpStatusException failure) {
                if (failure.denied()) throw new IllegalStateException("Sign-in declined.");
                if (failure.expired()) throw new IllegalStateException("Code expired. Try again.");
                throw new IllegalStateException("Provider refused sign-in.");
            } catch (IOException | RuntimeException failure) {
                throw new IllegalStateException("Sign-in failed. Try again.");
            } finally {
                page = null;
            }
        }, worker);
    }
}

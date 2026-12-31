package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import industries.angelic.wawelauth.wawelclient.oauth.DeviceAuthorization;

/** A single browser form. Only the provider can supply the verification page. */
final class DeviceLogin {
    private final TrustedProvider provider;
    private final DeviceAuthorization grant;
    private final DeviceAuthorization.Http http;
    private volatile URI page;
    private volatile boolean closed;

    DeviceLogin(TrustedProvider provider) {
        this(provider, (url, mime, body, bearer) -> {
            var connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
            connection.setRequestProperty("User-Agent", "WawelAuth");
            return DeviceAuthorization.exchange(connection, mime, body, bearer);
        });
    }

    DeviceLogin(TrustedProvider provider, DeviceAuthorization.Http http) {
        this.provider = provider;
        this.grant = new DeviceAuthorization(java.util.Objects.requireNonNull(provider.browser()));
        this.http = http;
    }

    URI page() {
        return page;
    }

    void close() {
        closed = true;
        page = null;
    }

    CompletableFuture<ClientAccount> start(Consumer<String> code, Executor worker) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (closed) throw new IOException();
                // No refresh tokens or offline access for the in-memory account list.
                var prompt = grant.begin(http, false);
                if (closed) throw new IOException();
                page = prompt.page;
                code.accept(prompt.userCode);
                var result = grant.await(http, prompt, () -> closed);
                return ClientAccount.authorized(provider, result);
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

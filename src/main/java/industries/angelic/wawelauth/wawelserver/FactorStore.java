package industries.angelic.wawelauth.wawelserver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.bouncycastle.util.encoders.Base32;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;

import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.util.OwnerOnlyFileIO;
import industries.angelic.wawelauth.wawelnet.NetException;

/** All factor mutations run inside the same SQLite transaction as the account or session change. */
final class FactorStore {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final TimeBasedOneTimePasswordGenerator TOTP = new TimeBasedOneTimePasswordGenerator(
        Duration.ofSeconds(30),
        6,
        "HmacSHA1");

    private final SqliteDatabase db;
    private final Path keyFile;

    FactorStore(SqliteDatabase db, Path state) {
        this.db = db;
        this.keyFile = state.resolve("wawel-factor.key");
    }

    static byte[] random(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    static String setupKey(byte[] secret) {
        return Base32.toBase32String(secret)
            .toUpperCase(Locale.ROOT);
    }

    String generation(UUID user) {
        return db.queryOne(
            "SELECT generation FROM user_factors WHERE user_uuid = ?",
            ps -> ps.setString(1, user.toString()),
            rs -> rs.getString(1));
    }

    private byte[] key(boolean create) throws IOException {
        if (create && Files.notExists(keyFile, LinkOption.NOFOLLOW_LINKS)
            && db.queryOne("SELECT COUNT(*) FROM user_factors", ps -> {}, rs -> rs.getLong(1)) == 0L) {
            OwnerOnlyFileIO.writeNewOwnerOnly(keyFile.toFile(), random(32));
        }
        if (!Files.isRegularFile(keyFile, LinkOption.NOFOLLOW_LINKS) || Files.size(keyFile) != 32)
            throw new IOException("Missing factor key");
        return Files.readAllBytes(keyFile);
    }

    private byte[] crypt(UUID user, String generation, byte[] data, boolean encrypt) {
        try {
            byte[] nonce = encrypt ? random(12) : Arrays.copyOf(data, 12);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                new SecretKeySpec(key(encrypt), "AES"),
                new GCMParameterSpec(128, nonce));
            cipher.updateAAD((user + "/" + generation).getBytes(StandardCharsets.US_ASCII));
            if (!encrypt) return cipher.doFinal(data, 12, data.length - 12);
            byte[] payload = new byte[12 + cipher.getOutputSize(data.length)];
            System.arraycopy(nonce, 0, payload, 0, 12);
            cipher.doFinal(data, 0, data.length, payload, 12);
            return payload;
        } catch (IOException | GeneralSecurityException e) {
            throw NetException
                .serviceUnavailable("Authenticator unavailable. Check the server factor key or use recovery.");
        }
    }

    private static long match(byte[] secret, String code, long now) {
        if (code != null && code.matches("[0-9]{6}")) {
            long current = now / 30000;
            long match = -1;
            try {
                SecretKeySpec key = new SecretKeySpec(secret, "HmacSHA1");
                byte[] entered = code.getBytes(StandardCharsets.US_ASCII);
                for (long step = current - 1; step <= current + 1; step++) {
                    String expected = TOTP
                        .generateOneTimePasswordString(key, Instant.ofEpochSecond(step * 30), Locale.ROOT);
                    if (MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII), entered)) match = step;
                }
            } catch (GeneralSecurityException e) {
                throw NetException.serviceUnavailable("Authenticator unavailable.");
            }
            if (match >= 0) return match;
        }
        throw invalidCode();
    }

    private static String digest(String code) {
        try {
            return Base64.getEncoder()
                .encodeToString(
                    MessageDigest.getInstance("SHA-256")
                        .digest(code.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    List<String> enable(UUID user, byte[] secret, String code, long now) {
        long step = match(secret, code, now);
        String generation = UUID.randomUUID()
            .toString();
        byte[] encrypted = crypt(user, generation, secret, true);
        db.executeUpdate(
            "INSERT INTO user_factors(user_uuid,generation,encrypted_secret,last_step) VALUES(?,?,?,?)",
            ps -> {
                ps.setString(1, user.toString());
                ps.setString(2, generation);
                ps.setBytes(3, encrypted);
                ps.setLong(4, step);
            });
        List<String> codes = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String recovery = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(random(16));
            db.executeUpdate("INSERT INTO factor_recovery(user_uuid,digest) VALUES(?,?)", ps -> {
                ps.setString(1, user.toString());
                ps.setString(2, digest(recovery));
            });
            codes.add(recovery);
        }
        return codes;
    }

    /** Returns true for a recovery code. Consume it, or advance the time step exactly once. */
    boolean consume(UUID user, String generation, String code, long now) {
        if (code != null && code.matches("[a-zA-Z0-9_-]{22}")) {
            int removed = db.executeUpdate("DELETE FROM factor_recovery WHERE user_uuid=? AND digest=?", ps -> {
                ps.setString(1, user.toString());
                ps.setString(2, digest(code));
            });
            if (removed != 1) throw invalidCode();
            return true;
        }
        byte[] encrypted = db
            .queryOne("SELECT encrypted_secret FROM user_factors WHERE user_uuid=? AND generation=?", ps -> {
                ps.setString(1, user.toString());
                ps.setString(2, generation);
            }, rs -> rs.getBytes(1));
        if (encrypted == null || encrypted.length != 48) throw invalidCode();
        byte[] secret = crypt(user, generation, encrypted, false);
        long step;
        try {
            step = match(secret, code, now);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
        if (db.executeUpdate("UPDATE user_factors SET last_step=? WHERE user_uuid=? AND last_step<?", ps -> {
            ps.setLong(1, step);
            ps.setString(2, user.toString());
            ps.setLong(3, step);
        }) != 1) throw invalidCode();
        return false;
    }

    void disable(UUID user) {
        db.executeUpdate("DELETE FROM user_factors WHERE user_uuid=?", ps -> ps.setString(1, user.toString()));
    }

    private static NetException invalidCode() {
        return NetException.forbidden("Invalid or already used code. Try a fresh code.");
    }
}

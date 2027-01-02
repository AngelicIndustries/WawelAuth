package industries.angelic.wawelauth.wawelserver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import com.google.common.io.BaseEncoding;

import industries.angelic.wawelauth.wawelcore.storage.sqlite.SqliteDatabase;
import industries.angelic.wawelauth.wawelcore.util.HexUtil;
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
    private final Path state;

    FactorStore(SqliteDatabase db, Path state) {
        this.db = db;
        this.state = state;
    }

    static byte[] random(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    static String setupKey(byte[] secret) {
        return BaseEncoding.base32()
            .encode(secret);
    }

    Set<UUID> enrolledUsers() {
        return new HashSet<>(
            db.queryList("SELECT user_uuid FROM user_factors", ps -> {}, rs -> UUID.fromString(rs.getString(1))));
    }

    String generation(UUID user) {
        return db.queryOne(
            "SELECT generation FROM user_factors WHERE user_uuid = ?",
            ps -> ps.setString(1, user.toString()),
            rs -> rs.getString(1));
    }

    /** No row means an existing installation or the first enrollment. Never guess from directory order. */
    private String activeKeyId() {
        String id = db.queryOne("SELECT key_id FROM factor_key WHERE singleton=1", ps -> {}, rs -> rs.getString(1));
        if (id != null && !id.matches("[a-f0-9]{64}")) throw new IllegalStateException("Invalid factor key identifier");
        return id;
    }

    private Path keyFile(String id) {
        return state.resolve(id == null ? "wawel-factor.key" : "wawel-factor-" + id + ".key");
    }

    Path activeKey() {
        return keyFile(activeKeyId());
    }

    private static String keyId(byte[] key) throws GeneralSecurityException {
        return HexUtil.bytesToHex(
            MessageDigest.getInstance("SHA-256")
                .digest(key));
    }

    private static void persist(Path file, byte[] key) throws IOException {
        OwnerOnlyFileIO.writeNewOwnerOnly(file.toFile(), key);
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        if (file.getFileSystem()
            .supportedFileAttributeViews()
            .contains("posix")) {
            try (FileChannel directory = FileChannel.open(file.getParent(), StandardOpenOption.READ)) {
                directory.force(true);
            }
        }
    }

    private SecretKeySpec key(boolean create) throws IOException, GeneralSecurityException {
        String id = activeKeyId();
        Path file = keyFile(id);
        if (create && id == null
            && Files.notExists(file, LinkOption.NOFOLLOW_LINKS)
            && db.queryOne("SELECT COUNT(*) FROM user_factors", ps -> {}, rs -> rs.getLong(1)) == 0L) {
            byte[] initial = random(32);
            try {
                persist(file, initial);
            } finally {
                Arrays.fill(initial, (byte) 0);
            }
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) != 32)
            throw new IOException("Missing factor key");
        byte[] bytes = Files.readAllBytes(file);
        try {
            if (bytes.length != 32 || (id != null && !id.equals(keyId(bytes))))
                throw new IOException("Wrong factor key");
            return new SecretKeySpec(bytes, "AES");
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    /** Publish the key reference and all re-encrypted rows in one commit. Keep the previous file for backups. */
    void rotateKey() {
        db.runInTransaction(() -> {
            Set<UUID> users = enrolledUsers();
            if (users.isEmpty()) throw new IllegalStateException("No enrolled accounts");
            byte[] replacement = random(32);
            try {
                SecretKeySpec previous = key(false);
                SecretKeySpec next = new SecretKeySpec(replacement, "AES");
                for (UUID user : users) reencrypt(user, previous, next);
                String id = keyId(replacement);
                db.executeUpdate(
                    "INSERT OR REPLACE INTO factor_key(singleton,key_id) VALUES(1,?)",
                    ps -> ps.setString(1, id));
                // Force a new file before committing. A crash before commit leaves at most an unused file.
                persist(keyFile(id), replacement);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("Could not rotate the factor key", e);
            } finally {
                Arrays.fill(replacement, (byte) 0);
            }
        });
    }

    private void reencrypt(UUID user, SecretKeySpec previous, SecretKeySpec next) throws GeneralSecurityException {
        String version = generation(user);
        byte[] encrypted = encryptedSecret(user, version);
        byte[] secret = crypt(user, version, encrypted, false, previous);
        try {
            byte[] updated = crypt(user, version, secret, true, next);
            if (db.executeUpdate("UPDATE user_factors SET encrypted_secret=? WHERE user_uuid=?", ps -> {
                ps.setBytes(1, updated);
                ps.setString(2, user.toString());
            }) != 1) throw new IllegalStateException("Missing enrollment");
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    private byte[] crypt(UUID user, String generation, byte[] data, boolean encrypt) {
        try {
            return crypt(user, generation, data, encrypt, key(encrypt));
        } catch (IOException | GeneralSecurityException e) {
            throw NetException
                .serviceUnavailable("Authenticator unavailable. Check the server factor key or use recovery.");
        }
    }

    private static byte[] crypt(UUID user, String generation, byte[] data, boolean encrypt, SecretKeySpec key)
        throws GeneralSecurityException {
        byte[] nonce = encrypt ? random(12) : Arrays.copyOf(data, 12);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD((user + "/" + generation).getBytes(StandardCharsets.US_ASCII));
        if (!encrypt) return cipher.doFinal(data, 12, data.length - 12);
        byte[] payload = new byte[12 + cipher.getOutputSize(data.length)];
        System.arraycopy(nonce, 0, payload, 0, 12);
        cipher.doFinal(data, 0, data.length, payload, 12);
        return payload;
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
        return regenerate(user);
    }

    int remaining(UUID user) {
        return db.queryOne(
            "SELECT COUNT(*) FROM factor_recovery WHERE user_uuid=?",
            ps -> ps.setString(1, user.toString()),
            rs -> rs.getInt(1));
    }

    List<String> regenerate(UUID user) {
        db.executeUpdate("DELETE FROM factor_recovery WHERE user_uuid=?", ps -> ps.setString(1, user.toString()));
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
        byte[] encrypted = encryptedSecret(user, generation);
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

    private byte[] encryptedSecret(UUID user, String generation) {
        byte[] encrypted = db
            .queryOne("SELECT encrypted_secret FROM user_factors WHERE user_uuid=? AND generation=?", ps -> {
                ps.setString(1, user.toString());
                ps.setString(2, generation);
            }, rs -> rs.getBytes(1));
        if (encrypted == null || encrypted.length != 48) throw invalidCode();
        return encrypted;
    }

    void disable(UUID user) {
        db.executeUpdate("DELETE FROM user_factors WHERE user_uuid=?", ps -> ps.setString(1, user.toString()));
    }

    private static NetException invalidCode() {
        return NetException.forbidden("Invalid or already used code. Try a fresh code.");
    }
}

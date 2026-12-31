package industries.angelic.wawelauth.forge1201.client;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Set;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Keep the installation key outside modpack exports. Only an opted-in save creates files. */
final class SessionFile {
    private static final int LIMIT = 4 * 1024 * 1024;
    private static final int IV_LENGTH = 12;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Path file, key;
    private byte[] previous;

    SessionFile(Path game, Path home) {
        file = game.resolve(".wawelauth-sessions");
        key = home.resolve(".wawelauth-forge1201.key");
    }

    private byte[] current() throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > LIMIT)
            throw new IOException("Invalid session file");
        return Files.readAllBytes(file);
    }

    private void createKey() throws IOException, GeneralSecurityException {
        var generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        var bytes = generator.generateKey().getEncoded();
        var options = Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        boolean posix = key.getFileSystem().supportedFileAttributeViews().contains("posix");
        try (var out = posix ? FileChannel.open(key, options,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
                : FileChannel.open(key, options)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) out.write(buffer);
            out.force(true);
        }
    }

    private Cipher cipher(FileChannel channel, int mode, byte[] iv) throws GeneralSecurityException, IOException {
        if (channel.size() != 32) throw new IOException("Invalid local session key");
        var bytes = ByteBuffer.allocate(32);
        while (bytes.hasRemaining()) {
            if (channel.read(bytes) == -1) throw new IOException("Incomplete local session key");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(bytes.array(), "AES"), new GCMParameterSpec(128, iv));
        cipher.updateAAD(("WA-1:" + file.getParent().toRealPath()).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    String read() throws IOException, GeneralSecurityException {
        byte[] bytes = current();
        if (bytes == null) return null;
        if (bytes.length < IV_LENGTH + 16) throw new IOException("Incomplete session file");
        try (var channel = FileChannel.open(key, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            Cipher cipher = cipher(channel, Cipher.DECRYPT_MODE, Arrays.copyOf(bytes, IV_LENGTH));
            byte[] data = cipher.doFinal(bytes, IV_LENGTH, bytes.length - IV_LENGTH);
            previous = bytes;
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    void write(String data) throws IOException, GeneralSecurityException {
        if (previous == null && data == null) return;
        if (key.getParent().toRealPath().startsWith(file.getParent().toRealPath()))
            throw new IOException("Local session key must stay outside the instance");
        if (previous == null && Files.notExists(key, LinkOption.NOFOLLOW_LINKS)) createKey();
        // Serialize the compare and replace across game processes. Never restore an older token over a new one.
        try (var channel = FileChannel.open(key, StandardOpenOption.READ, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS);
             var lock = channel.tryLock(32, 1, false)) {
            if (lock == null || !Arrays.equals(previous, current())) throw new IOException("Session file changed");
            if (data == null) {
                Files.delete(file);
                previous = null;
                return;
            }
            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            byte[] sealed = cipher(channel, Cipher.ENCRYPT_MODE, iv).doFinal(data.getBytes(StandardCharsets.UTF_8));
            if (sealed.length + IV_LENGTH > LIMIT) throw new IOException("Session file too large");
            byte[] bytes = ByteBuffer.allocate(IV_LENGTH + sealed.length).put(iv).put(sealed).array();
            Path tmp = Files.createTempFile(file.getParent(), ".wawelauth-", ".tmp");
            try {
                Files.write(tmp, bytes);
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                previous = bytes;
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
    }
}

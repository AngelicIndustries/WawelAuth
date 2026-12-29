package compat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.JarFile;

import com.google.gson.Gson;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.AnalyzerException;

/** Read mod archives without adding them to the classpath or loading their classes. */
public final class Inventory {
    record Site(String artifact, String entry, String owner, String method, String descriptor, String rule,
                String body, Map<String, Integer> evidence) {}

    static final class Artifact {
        String sha256;
        int classes;
        int versioned;
        final Map<String, String> mods = new TreeMap<>();
        final List<String> embedded = new ArrayList<>();
    }

    private final Map<String, Artifact> artifacts = new TreeMap<>();
    private final List<Site> sites = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();
    private final Map<String, List<String>> duplicates = new TreeMap<>();
    private final transient Map<String, String> firstOrigin = new TreeMap<>();

    public static void main(String[] args) throws IOException {
        var inventory = new Inventory();
        var version = Runtime.Version.parse(args[0]);
        var root = Path.of(args[1]);
        for (int i = 2; i < args.length; i++) inventory.scan(root, args[i], version);
        new Gson().toJson(inventory, System.out);
    }

    private void scan(Path root, String name, Runtime.Version version) {
        var file = root.resolve(name);
        Artifact artifact = new Artifact();
        artifacts.put(name, artifact);
        try {
            var digest = sha256();
            try (var input = new DigestInputStream(Files.newInputStream(file), digest)) {
                input.transferTo(OutputStream.nullOutputStream());
            }
            artifact.sha256 = HexFormat.of().formatHex(digest.digest());
            try (var jar = new JarFile(file.toFile(), false, JarFile.OPEN_READ, version)) {
                for (var entry : jar.versionedStream().toList()) {
                    String path = entry.getName();
                    if (path.startsWith("META-INF/versions/")) continue;
                    if (path.endsWith(".jar")) artifact.embedded.add(entry.getRealName());
                    if (!path.endsWith(".class") || path.equals("module-info.class")) continue;
                    try (var input = jar.getInputStream(entry)) {
                        var node = new ClassNode();
                        new ClassReader(input.readAllBytes()).accept(node, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
                        String first = firstOrigin.putIfAbsent(node.name, name);
                        if (first != null) {
                            duplicates.computeIfAbsent(node.name, key -> new ArrayList<>(List.of(first))).add(name);
                        }
                        artifact.classes++;
                        if (!path.equals(entry.getRealName())) artifact.versioned++;
                        collectModIds(node, artifact);
                        for (var method : node.methods) inspect(name, entry.getRealName(), node, method);
                    } catch (IOException | RuntimeException e) {
                        errors.add(name + "!" + entry.getRealName() + " " + e);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            errors.add(name + " " + e);
        }
    }

    private static void collectModIds(ClassNode node, Artifact artifact) {
        if (node.visibleAnnotations == null) return;
        for (var annotation : node.visibleAnnotations) {
            if (!annotation.desc.equals("Lcpw/mods/fml/common/Mod;") || annotation.values == null) continue;
            String id = null;
            String version = "";
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (annotation.values.get(i).equals("modid")) id = (String) annotation.values.get(i + 1);
                if (annotation.values.get(i).equals("version")) version = (String) annotation.values.get(i + 1);
            }
            if (id != null) artifact.mods.put(id, version);
        }
    }

    private void inspect(String name, String entry, ClassNode node, MethodNode method) {
        String owner = node.name;
        try {
            var groups = new Flows().inspect(node, method);
            if (groups.isEmpty()) return;
            // Re-encode just the caller so unrelated constant pool or debug changes do not move a site.
            var writer = new ClassWriter(0);
            writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
            method.accept(writer);
            String body = HexFormat.of().formatHex(sha256().digest(writer.toByteArray()));
            groups.forEach((rule, evidence) -> sites.add(new Site(name, entry, owner.replace('/', '.'), method.name,
                    method.desc, rule, body, evidence)));
        } catch (AnalyzerException | RuntimeException e) {
            errors.add(name + "!" + entry + "#" + method.name + method.desc + " " + e);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}

package compat;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceValue;

final class Flows {
    private static final Set<String> MAPS = Set.of("java/util/Map", "java/util/HashMap", "java/util/TreeMap",
            "java/util/LinkedHashMap", "java/util/WeakHashMap", "java/util/Hashtable", "java/util/SortedMap",
            "java/util/concurrent/ConcurrentMap", "java/util/concurrent/ConcurrentHashMap");
    private static final Set<String> KEYS = Set.of("get", "getOrDefault", "put", "containsKey", "remove",
            "compute", "computeIfAbsent", "computeIfPresent", "putIfAbsent", "replace", "merge");
    private static final Set<String> SETS = Set.of("java/util/Set", "java/util/HashSet", "java/util/TreeSet",
            "java/util/LinkedHashSet", "java/util/SortedSet");

    private final Map<String, Map<String, Integer>> groups = new TreeMap<>();
    private final Map<AbstractInsnNode, String> sources = new HashMap<>();
    private final Set<AbstractInsnNode> used = new HashSet<>();

    Map<String, Map<String, Integer>> inspect(ClassNode owner, MethodNode method) throws AnalyzerException {
        boolean register = false;
        for (var insn : method.instructions) {
            if (!(insn instanceof MethodInsnNode call)) continue;
            String rule = Forge1710.match(call);
            if (rule == null) continue;
            switch (rule) {
                case "name", "uuid", "dispatcher" -> sources.put(call, rule);
                case "command.brigadier" -> register = true;
                case "dispatcher.root" -> { } // Only report roots traced to GTNHLib.
                default -> hit(rule, signature(call));
            }
        }
        if (sources.isEmpty() && !register) return groups;
        var frames = new Analyzer<>(new Origins()).analyze(owner.name, method);
        for (int i = 0; i < frames.length; i++) {
            if (frames[i] != null && method.instructions.get(i) instanceof MethodInsnNode call) {
                sink(owner, call, frames[i]);
            }
        }
        sources.forEach((insn, rule) -> {
            if (!used.contains(insn)) hit(rule + ".access", signature((MethodInsnNode) insn));
        });
        return groups;
    }

    private void sink(ClassNode owner, MethodInsnNode call, Frame<SourceValue> frame) throws AnalyzerException {
        // ASM stores one frame element per argument, including long and double.
        int first = frame.getStackSize() - Type.getArgumentTypes(call.desc).length;
        String match = Forge1710.match(call);
        boolean register = "command.brigadier".equals(match);
        if (register || "dispatcher.root".equals(match)) {
            for (var origin : frame.getStack(first - 1).insns) {
                if ("dispatcher".equals(sources.get(origin))) {
                    used.add(origin);
                    hit(register ? "command.gtnhlib" : "dispatcher.root",
                            signature((MethodInsnNode) origin) + " -> " + signature(call));
                    return;
                }
            }
            if (register) hit("command.brigadier", signature(call));
            return;
        }
        if (MAPS.contains(call.owner) && KEYS.contains(call.name) && call.desc.startsWith("(Ljava/lang/Object;")) {
            trace("key", call, frame, first, first + 1);
        } else if (SETS.contains(call.owner) && call.desc.equals("(Ljava/lang/Object;)Z")
                && (call.name.equals("add") || call.name.equals("remove") || call.name.equals("contains"))) {
            trace("member", call, frame, first, first + 1);
        } else if (Forge1710.writesTag(call)) {
            trace("nbt", call, frame, first + 1, first + 2);
        } else if (call.owner.equals("java/io/File") && call.name.equals("<init>")) {
            trace("file", call, frame, first, frame.getStackSize());
        } else if (call.owner.equals(owner.name) && call.desc.endsWith(")Ljava/io/File;")) {
            for (int arg : Origins.fileArguments(owner, call)) {
                trace("file", call, frame, first + arg, first + arg + 1);
            }
        } else if ((call.owner.equals("java/lang/String") || call.owner.equals("java/util/UUID")
                || call.owner.equals("java/lang/Object")) && (call.name.equals("equals")
                || call.name.equals("equalsIgnoreCase")) && call.getOpcode() != Opcodes.INVOKESTATIC) {
            trace("compare", call, frame, first - 1, frame.getStackSize());
        } else if (call.owner.equals("java/util/Objects") && call.name.equals("equals")) {
            trace("compare", call, frame, first, frame.getStackSize());
        }
    }

    private void trace(String operation, MethodInsnNode call, Frame<SourceValue> frame, int start, int end) {
        Set<String> seen = new HashSet<>();
        String target = signature(call);
        if (operation.equals("key") || operation.equals("member")) {
            var fields = new TreeSet<String>();
            for (var insn : frame.getStack(start - 1).insns) {
                if (insn instanceof FieldInsnNode field) fields.add(field.owner + "." + field.name);
            }
            if (!fields.isEmpty()) target += " on " + fields;
        }
        for (int i = start; i < end; i++) {
            for (var origin : frame.getStack(i).insns) {
                String kind = sources.get(origin);
                if (kind == null || kind.equals("dispatcher")) continue;
                used.add(origin);
                String path = signature((MethodInsnNode) origin) + " -> " + target;
                if (seen.add(path)) hit(kind + "." + operation, path);
            }
        }
    }

    private void hit(String rule, String path) {
        groups.computeIfAbsent(rule, ignored -> new TreeMap<>()).merge(path, 1, Integer::sum);
    }

    private static String signature(MethodInsnNode call) {
        return call.owner + "." + call.name + call.desc;
    }
}

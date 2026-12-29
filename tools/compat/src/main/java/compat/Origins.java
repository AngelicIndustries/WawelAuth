package compat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

/** Keep possible origins through local variables, casts and common key conversions. */
final class Origins extends SourceInterpreter {
    private final boolean trackParameters;

    Origins() {
        this(false);
    }

    private Origins(boolean trackParameters) {
        super(Opcodes.ASM9);
        this.trackParameters = trackParameters;
    }

    @Override
    public SourceValue newParameterValue(boolean instance, int local, Type type) {
        // copyOperation preserves these synthetic loads even when a helper reuses the local slot.
        if (trackParameters && type.getSort() == Type.OBJECT) {
            return new SourceValue(1, new VarInsnNode(Opcodes.ALOAD, local));
        }
        return super.newParameterValue(instance, local, type);
    }

    /** One hop into a same-class File factory. Only propagate parameters used by File constructors. */
    static Set<Integer> fileArguments(ClassNode owner, MethodInsnNode factory) throws AnalyzerException {
        var slots = new HashSet<Integer>();
        for (var helper : owner.methods) {
            if (!helper.name.equals(factory.name) || !helper.desc.equals(factory.desc)) continue;
            if ((helper.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) break;
            var frames = new Analyzer<>(new Origins(true)).analyze(owner.name, helper);
            for (int i = 0; i < frames.length; i++) {
                var frame = frames[i];
                if (frame == null || !(helper.instructions.get(i) instanceof MethodInsnNode call)
                        || !call.owner.equals("java/io/File") || !call.name.equals("<init>")) continue;
                int first = frame.getStackSize() - Type.getArgumentTypes(call.desc).length;
                for (int j = first; j < frame.getStackSize(); j++) {
                    for (var source : frame.getStack(j).insns) {
                        if (source instanceof VarInsnNode load) slots.add(load.var);
                    }
                }
            }
            break;
        }
        var arguments = new HashSet<Integer>();
        var types = Type.getArgumentTypes(factory.desc);
        int slot = factory.getOpcode() == Opcodes.INVOKESTATIC ? 0 : 1;
        for (int i = 0; i < types.length; i++) {
            if (slots.contains(slot)) arguments.add(i);
            slot += types[i].getSize();
        }
        return arguments;
    }

    @Override
    public SourceValue copyOperation(AbstractInsnNode insn, SourceValue value) {
        return value;
    }

    @Override
    public SourceValue unaryOperation(AbstractInsnNode insn, SourceValue value) {
        return insn.getOpcode() == Opcodes.CHECKCAST ? value : super.unaryOperation(insn, value);
    }

    @Override
    public SourceValue naryOperation(AbstractInsnNode insn, List<? extends SourceValue> args) {
        SourceValue result = super.naryOperation(insn, args);
        if (!propagates(insn)) return result;
        var origins = new HashSet<AbstractInsnNode>();
        for (var arg : args) origins.addAll(arg.insns);
        return new SourceValue(result.size, origins);
    }

    private static boolean propagates(AbstractInsnNode insn) {
        if (insn instanceof InvokeDynamicInsnNode dyn) {
            return dyn.bsm.getOwner().equals("java/lang/invoke/StringConcatFactory");
        }
        if (!(insn instanceof MethodInsnNode call)) return false;
        return switch (call.owner) {
            case "java/lang/String" -> switch (call.name) {
                case "toLowerCase", "toUpperCase", "trim", "concat", "valueOf", "substring" -> true;
                default -> false;
            };
            case "java/lang/StringBuilder", "java/lang/StringBuffer" ->
                call.name.equals("append") || call.name.equals("toString");
            case "java/util/UUID" -> switch (call.name) {
                case "toString", "getMostSignificantBits", "getLeastSignificantBits" -> true;
                default -> false;
            };
            default -> false;
        };
    }
}

package compat;

import java.util.HashSet;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

/** Keep possible origins through local variables, casts and common key conversions. */
final class Origins extends SourceInterpreter {
    Origins() {
        super(Opcodes.ASM9);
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

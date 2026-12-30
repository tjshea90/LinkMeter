package fk;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import jdk.internal.org.objectweb.asm.*;
import jdk.internal.org.objectweb.asm.tree.*;

/** Makes a stand-in for Android: every method of the framework jar only calls Fake.call(class, method, this, args). Throwaway, review only. */
public final class Gen {
    static final Map<String, ClassNode> all = new HashMap<>();

    public static void main(String[] a) throws Exception {
        Map<String, byte[]> raw = new LinkedHashMap<>();
        try (ZipFile z = new ZipFile(a[0])) {
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                ZipEntry t = e.nextElement(); String n = t.getName();
                if (!n.endsWith(".class") || !(n.startsWith("android/") || n.startsWith("com/android/internal/") || n.startsWith("dalvik/") || n.startsWith("libcore/util") || n.startsWith("org/json/"))) continue;
                if (n.startsWith("android/hardware/") && !n.startsWith("android/hardware/display") && !n.startsWith("android/hardware/input") && !n.startsWith("android/hardware/Sensor") || n.startsWith("com/android/internal/telephony/") || n.startsWith("com/android/internal/org/")) continue;
                raw.put(n, z.getInputStream(t).readAllBytes());
            }
        }
        for (Map.Entry<String, byte[]> e : raw.entrySet()) { ClassNode c = new ClassNode(); new ClassReader(e.getValue()).accept(c, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG | ClassReader.SKIP_CODE); all.put(c.name, c); }
        int kept = 0, made = 0;
        try (ZipOutputStream o = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(a[1])))) {
            o.setLevel(1);
            for (Map.Entry<String, byte[]> e : raw.entrySet()) {
                String nm = e.getKey().substring(0, e.getKey().length() - 6);
                byte[] out;
                if (keep(nm)) { out = e.getValue(); kept++; } else { out = fake(e.getValue()); made++; }
                o.putNextEntry(new ZipEntry(e.getKey())); o.write(out); o.closeEntry();
            }
        }
        System.out.println("kept " + kept + ", made " + made);
    }

    static boolean keep(String n) {
        if (n.startsWith("org/json/") || n.equals("android/util/Pair") || n.startsWith("android/util/LruCache")) return true;
        ClassNode c = all.get(n);
        String s = c.superName;
        for (int i = 0; s != null && i < 30; i++) {
            if (s.equals("java/lang/Enum")) return true;
            if (s.startsWith("java/")) { try { return Throwable.class.isAssignableFrom(Class.forName(s.replace('/', '.'))); } catch (Throwable t) { return false; } }
            ClassNode p = all.get(s); s = p == null ? null : p.superName;
        }
        return false;
    }

    static byte[] fake(byte[] in) {
        ClassNode c = new ClassNode();
        new ClassReader(in).accept(c, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        boolean itf = (c.access & Opcodes.ACC_INTERFACE) != 0;
        c.access = (c.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
        for (FieldNode f : c.fields) if ((f.access & Opcodes.ACC_STATIC) != 0 && f.value == null && !itf) f.access &= ~Opcodes.ACC_FINAL;
        List<MethodNode> ms = new ArrayList<>();
        for (MethodNode m : c.methods) {
            if (m.name.equals("<clinit>")) continue;
            if ((m.access & Opcodes.ACC_ABSTRACT) != 0) { ms.add(m); continue; }
            m.access &= ~(Opcodes.ACC_NATIVE | Opcodes.ACC_SYNCHRONIZED);
            boolean init = m.name.equals("<init>");
            if (init) m.access = (m.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
            m.instructions = new InsnList(); m.tryCatchBlocks = new ArrayList<>(); m.localVariables = null; m.visibleLocalVariableAnnotations = null; m.invisibleLocalVariableAnnotations = null;
            InsnList il = m.instructions; boolean st = (m.access & Opcodes.ACC_STATIC) != 0;
            Type[] args = Type.getArgumentTypes(m.desc);
            if (init) superCall(c, m, il, args);
            il.add(new LdcInsnNode(c.name)); il.add(new LdcInsnNode(m.name)); if (st) il.add(new InsnNode(Opcodes.ACONST_NULL)); else il.add(new VarInsnNode(Opcodes.ALOAD, 0));
            il.add(new LdcInsnNode(args.length)); il.add(new TypeInsnNode(Opcodes.ANEWARRAY, "java/lang/Object"));
            int slot = st ? 0 : 1;
            for (int i = 0; i < args.length; i++) { il.add(new InsnNode(Opcodes.DUP)); il.add(new LdcInsnNode(i)); il.add(new VarInsnNode(args[i].getOpcode(Opcodes.ILOAD), slot)); box(il, args[i]); il.add(new InsnNode(Opcodes.AASTORE)); slot += args[i].getSize(); }
            il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "fk/Fake", "call", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;", false));
            Type r = Type.getReturnType(m.desc);
            switch (r.getSort()) {
                case Type.VOID: il.add(new InsnNode(Opcodes.POP)); il.add(new InsnNode(Opcodes.RETURN)); break;
                case Type.OBJECT: case Type.ARRAY: il.add(new LdcInsnNode(r)); il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "fk/Fake", "ref", "(Ljava/lang/Object;Ljava/lang/Class;)Ljava/lang/Object;", false)); il.add(new TypeInsnNode(Opcodes.CHECKCAST, r.getInternalName())); il.add(new InsnNode(Opcodes.ARETURN)); break;
                case Type.LONG: il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "fk/Fake", "j", "(Ljava/lang/Object;)J", false)); il.add(new InsnNode(Opcodes.LRETURN)); break;
                case Type.FLOAT: il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "fk/Fake", "f", "(Ljava/lang/Object;)F", false)); il.add(new InsnNode(Opcodes.FRETURN)); break;
                case Type.DOUBLE: il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "fk/Fake", "d", "(Ljava/lang/Object;)D", false)); il.add(new InsnNode(Opcodes.DRETURN)); break;
                default: il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "fk/Fake", "i", "(Ljava/lang/Object;)I", false)); il.add(new InsnNode(Opcodes.IRETURN));
            }
            m.maxStack = 12; m.maxLocals = slot + 2; ms.add(m);
        }
        c.methods = ms;
        if (c.version < 52) c.version = 52;
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS); c.accept(w); return w.toByteArray();
    }

    static void superCall(ClassNode c, MethodNode m, InsnList il, Type[] args) {
        String best = "()V"; ClassNode p = all.get(c.superName);
        if (p != null) {
            best = null; int score = -1;
            for (MethodNode k : p.methods) if (k.name.equals("<init>")) {
                Type[] t = Type.getArgumentTypes(k.desc); int same = 0; while (same < t.length && same < args.length && t[same].equals(args[same])) same++;
                int s = same * 100 - (t.length - same) * 3 + (k.desc.equals(m.desc) ? 1000 : 0); if (best == null || s > score) { best = k.desc; score = s; }
            }
            if (best == null) best = "()V";
        }
        il.add(new VarInsnNode(Opcodes.ALOAD, 0)); Type[] t = Type.getArgumentTypes(best); int slot = 1; boolean pre = true;
        for (int i = 0; i < t.length; i++) {
            if (pre && i < args.length && t[i].equals(args[i])) { il.add(new VarInsnNode(t[i].getOpcode(Opcodes.ILOAD), slot)); slot += t[i].getSize(); }
            else { pre = false; switch (t[i].getSort()) { case Type.OBJECT: case Type.ARRAY: il.add(new InsnNode(Opcodes.ACONST_NULL)); break; case Type.LONG: il.add(new InsnNode(Opcodes.LCONST_0)); break; case Type.FLOAT: il.add(new InsnNode(Opcodes.FCONST_0)); break; case Type.DOUBLE: il.add(new InsnNode(Opcodes.DCONST_0)); break; default: il.add(new InsnNode(Opcodes.ICONST_0)); } }
        }
        il.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, c.superName, "<init>", best, false));
    }

    static void box(InsnList il, Type t) {
        String[] w = switch (t.getSort()) { case Type.INT, Type.SHORT, Type.BYTE -> new String[] {"java/lang/Integer", "(I)Ljava/lang/Integer;"}; case Type.CHAR -> new String[] {"java/lang/Character", "(C)Ljava/lang/Character;"}; case Type.BOOLEAN -> new String[] {"java/lang/Boolean", "(Z)Ljava/lang/Boolean;"}; case Type.LONG -> new String[] {"java/lang/Long", "(J)Ljava/lang/Long;"}; case Type.FLOAT -> new String[] {"java/lang/Float", "(F)Ljava/lang/Float;"}; case Type.DOUBLE -> new String[] {"java/lang/Double", "(D)Ljava/lang/Double;"}; default -> null; };
        if (w != null) il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, w[0], "valueOf", w[1], false));
    }
}

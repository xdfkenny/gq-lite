package net.globalquake.lite;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * The ASM rewrite. Five classes of GlobalQuake 1.1.2, class file v61, each at one spot:
 *
 * <pre>
 *   net/globalquake/ui/UISettings          {@code <clinit>} and {@code load()} end in
 *                                           {@code invokestatic Lite.uiSettingsLoaded()V}
 *   net/globalquake/ui/b/g                 the frame-rate slider of the Settings dialog takes
 *                                           {@code min(200, max(10, UISettings.fpsIdle))}
 *   net/globalquake/client/i               {@code a(client.a, Packet)} starts with
 *                                           {@code aload_2; invokestatic Lite.filterStations; astore_2}
 *   net/globalquake/client/h/d/a/f         {@code b(scene, renderable, camera)} jumps over the
 *                                           projection of the station's ring when the station is
 *                                           not in an event
 *   net/globalquake/client/a               {@code i()}, the read loop: the {@code toString} of
 *                                           the packet in its trace line becomes
 *                                           {@code invokestatic Lite.packetName}
 * </pre>
 *
 * <p>Each patch checks that the bytecode is the one it was written for and refuses otherwise,
 * so a GlobalQuake update makes this a no-op instead of a broken client. Existing stack map
 * frames are never touched: the first two patches sit in straight-line code at the entry of a
 * method, the third adds a single {@code F_SAME} frame of its own, and the last swaps one call
 * for another of the same shape.
 */
final class LiteTransformer implements ClassFileTransformer {

    private static final String HOOK = "net/globalquake/lite/Lite";
    private static final String UI_SETTINGS = "net/globalquake/ui/UISettings";
    private static final String SETTINGS_TAB = "net/globalquake/ui/b/g";
    private static final String STATION_STORE = "net/globalquake/client/i";
    private static final String STATION_RENDERER = "net/globalquake/client/h/d/a/f";
    private static final String CONNECTION = "net/globalquake/client/a";

    private static final int FPS_MIN = 10;      // the frame-rate slider's own range, in the Settings dialog
    private static final int FPS_MAX = 200;

    private static final String RENDERABLE = "net/globalquake/b/a/d";
    private static final String RING = "net/globalquake/b/a/c";
    private static final String STATION = "net/globalquake/core/f/b";
    private static final String PACKET = "net/globalquake/api/Packet";

    private final LiteConfig config;

    LiteTransformer(LiteConfig config) {
        this.config = config;
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> classBeingRedefined,
                            ProtectionDomain domain, byte[] original) {
        if (name == null) {
            return null;
        }
        String dotted = name.replace('/', '.');
        byte[] patched = null;
        try {
            switch (name) {
                case UI_SETTINGS -> patched = uiSettings(original);
                case SETTINGS_TAB -> patched = settingsTab(original);
                case STATION_STORE -> patched = config.stationMaxKm > 0 ? stationFilter(original) : null;
                case STATION_RENDERER -> patched = config.skipRings ? stationRenderer(original) : null;
                case CONNECTION -> patched = config.skipPacketTrace ? packetTrace(original) : null;
                default -> {
                }
            }
            if (patched != null) {
                Lite.note("patched " + dotted);
            }
        } catch (Throwable t) {
            Lite.note("not patched: " + dotted + " (" + t + ")");
            return null;
        }
        return patched;
    }

    private static byte[] uiSettings(byte[] original) {
        ClassNode node = read(original);
        endsWithCall(method(node, "<clinit>", "()V"), "uiSettingsLoaded", "()V");
        endsWithCall(method(node, "load", "()V"), "uiSettingsLoaded", "()V");
        return write(node);
    }

    /**
     * The first thing the Settings dialog builds is its frame-rate slider,
     * {@code new JSlider(10, 200, UISettings.fpsIdle)}, and Swing refuses a slider whose value lies
     * outside its range. With Lite's {@code fps = 5} the dialog did not open at all
     * ("invalid range properties", on the laptop, 2026-12-10). The slider is given the nearest
     * value it can hold; the setting itself stays as Lite set it.
     */
    private static byte[] settingsTab(byte[] original) {
        ClassNode node = read(original);
        MethodNode method = method(node, "<init>", "()V");
        boolean armed = false;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC
                    && field.owner.equals(UI_SETTINGS) && field.name.equals("fpsIdle")) {
                armed = true;
            } else if (armed && insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL
                    && call.owner.equals("java/lang/Integer") && call.name.equals("intValue")) {
                InsnList clamp = new InsnList();
                clamp.add(new LdcInsnNode(FPS_MIN));
                clamp.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Math", "max", "(II)I", false));
                clamp.add(new LdcInsnNode(FPS_MAX));
                clamp.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Math", "min", "(II)I", false));
                method.instructions.insert(insn, clamp);
                return write(node);
            }
        }
        throw new IllegalStateException("frame-rate slider not found");
    }

    private static byte[] stationFilter(byte[] original) {
        ClassNode node = read(original);
        MethodNode method = method(node, "a", "(Lnet/globalquake/client/a;" + "L" + PACKET + ";)V");
        AbstractInsnNode first = method.instructions.getFirst();
        while (first != null && first.getOpcode() < 0) {
            first = first.getNext();
        }
        if (!(first instanceof VarInsnNode load) || load.getOpcode() != Opcodes.ALOAD || load.var != 2) {
            throw new IllegalStateException("does not start by testing the packet");
        }
        InsnList insns = new InsnList();
        insns.add(new VarInsnNode(Opcodes.ALOAD, 2));
        insns.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, "filterStations",
                "(L" + PACKET + ";)L" + PACKET + ";", false));
        insns.add(new VarInsnNode(Opcodes.ASTORE, 2));
        method.instructions.insert(insns);
        return write(node);
    }

    private static byte[] stationRenderer(byte[] original) {
        ClassNode node = read(original);
        MethodNode method = method(node, "b", "(Lnet/globalquake/b/r;L" + RENDERABLE + ";Lnet/globalquake/b/v;)V");
        String ringOf = "(I)L" + RING + ";";
        VarInsnNode ring = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == 2
                    && var.getNext() instanceof InsnNode one && one.getOpcode() == Opcodes.ICONST_1
                    && one.getNext() instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL
                    && call.owner.equals(RENDERABLE) && call.name.equals("a") && call.desc.equals(ringOf)) {
                ring = var;
            }
        }
        if (ring == null) {
            throw new IllegalStateException("ring projection not found");
        }
        LabelNode project = new LabelNode();
        InsnList insns = new InsnList();
        insns.add(new VarInsnNode(Opcodes.ALOAD, 2));
        insns.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, RENDERABLE, "a", "()Ljava/lang/Object;", false));
        insns.add(new TypeInsnNode(Opcodes.CHECKCAST, STATION));
        insns.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, "ringVisible", "(L" + STATION + ";)Z", false));
        insns.add(new JumpInsnNode(Opcodes.IFNE, project));
        insns.add(new VarInsnNode(Opcodes.ALOAD, 2));
        insns.add(new InsnNode(Opcodes.ICONST_1));
        insns.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, RENDERABLE, "a", ringOf, false));
        insns.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, RING, "a", "()Ljava/awt/geom/Path2D$Float;", false));
        insns.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, "clearRing", "(Ljava/awt/geom/Path2D$Float;)V", false));
        insns.add(new InsnNode(Opcodes.RETURN));
        insns.add(project);
        insns.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        method.instructions.insertBefore(ring, insns);
        return write(node);
    }

    /**
     * {@code "Received packet: %s".formatted(packet.toString())} is evaluated although the trace
     * level is off. The {@code toString} call sits on an empty expression stack between an
     * {@code aload} and an {@code aastore}, so swapping it for a call with the same shape needs
     * no new frames.
     */
    private static byte[] packetTrace(byte[] original) {
        ClassNode node = read(original);
        MethodNode method = method(node, "i", "()V");
        MethodInsnNode text = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEINTERFACE
                    && call.owner.equals("net/globalquake/api/Packet") && call.name.equals("toString")
                    && call.desc.equals("()Ljava/lang/String;")
                    && call.getNext() instanceof InsnNode store && store.getOpcode() == Opcodes.AASTORE) {
                text = call;
            }
        }
        if (text == null) {
            throw new IllegalStateException("packet trace not found");
        }
        text.setOpcode(Opcodes.INVOKESTATIC);
        text.owner = HOOK;
        text.name = "packetName";
        text.desc = "(Ljava/lang/Object;)Ljava/lang/String;";
        text.itf = false;
        return write(node);
    }

    private static ClassNode read(byte[] original) {
        ClassNode node = new ClassNode();
        new ClassReader(original).accept(node, 0);
        return node;
    }

    private static byte[] write(ClassNode node) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return method;
            }
        }
        throw new IllegalStateException("method " + name + " missing");
    }

    /** Inserts {@code invokestatic Lite.name(desc)} in front of the method's only return. */
    private static void endsWithCall(MethodNode method, String name, String desc) {
        int returns = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn.getOpcode() == Opcodes.RETURN) {
                returns++;
            }
        }
        AbstractInsnNode last = method.instructions.getLast();
        if (returns != 1 || last == null || last.getOpcode() != Opcodes.RETURN) {
            throw new IllegalStateException("has " + returns + " exits");
        }
        method.instructions.insertBefore(last,
                new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, name, desc, false));
    }
}

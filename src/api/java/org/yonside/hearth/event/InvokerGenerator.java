package org.yonside.hearth.event;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Generates the invokers of events created with a {@link Event.Behavior}. Requires Java 16 or newer, and ASM 9.0 or newer.
 *
 * <p>There are two kinds, which behave identically:
 * <ul>
 *     <li><b>Loop:</b> iterates over the listener array. One class per event, cheap to create for new listeners.</li>
 *     <li><b>Unrolled:</b> calls each listener from its own call site ({@code l0.run(x); l1.run(x); ...}), with the
 *     listeners as constants, so the JIT can inline them. One class per listener array, so slow to create.</li>
 * </ul>
 *
 * <p>Modelled on the design of Fabric API's CombinedInvokerFactory.
 */
final class InvokerGenerator<T> implements Opcodes {
    /** {@link MethodHandles#classDataAt}, loads an element of the class data as a constant. */
    private static final Handle CLASS_DATA_AT = new Handle(H_INVOKESTATIC, "java/lang/invoke/MethodHandles", "classDataAt",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;I)Ljava/lang/Object;", false);
    /** Past this many listeners the loop is kept. */
    private static final int MAX_UNROLLED = 64;
    /** By default, HotSpot never compiles methods with more bytecode than this. */
    private static final int HUGE_METHOD = 8000;

    private final Class<T> type;
    private final Event.Behavior behavior;
    private final Method method;
    private final MethodHandles.Lookup lookup;
    private final String typeName;
    private final String methodDesc;
    /** (Object[]) -> Object, creates a loop invoker. */
    private final MethodHandle loopConstructor;

    InvokerGenerator(Class<T> type, Event.Behavior behavior) {
        this.type = type;
        this.behavior = behavior;
        this.method = findMethod(type);
        checkReturnType();
        this.typeName = Type.getInternalName(type);
        this.methodDesc = Type.getMethodDescriptor(method);

        try {
            this.lookup = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
            MethodHandles.Lookup loop = lookup.defineHiddenClass(loopClass(), true);
            this.loopConstructor = loop.findConstructor(loop.lookupClass(), MethodType.methodType(void.class, Object[].class))
                    .asType(MethodType.methodType(Object.class, Object[].class));
        } catch (IllegalAccessException | NoSuchMethodException e) {
            throw new IllegalArgumentException("Could not generate an invoker for " + type.getName(), e);
        }
    }

    private static Method findMethod(Class<?> type) {
        if (!type.isInterface()) throw new IllegalArgumentException(type.getName() + " is not an interface");

        List<Method> methods = Arrays.stream(type.getMethods()).filter(m -> Modifier.isAbstract(m.getModifiers())).toList();

        if (methods.size() != 1) {
            throw new IllegalArgumentException(type.getName() + " must have exactly one abstract method, but has " + methods.size());
        }

        return methods.get(0);
    }

    private void checkReturnType() {
        Class<?> ret = method.getReturnType();
        boolean valid = switch (behavior) {
            case INVOKE_ALL -> ret == void.class;
            case STOP_ON_FALSE, STOP_ON_TRUE -> ret == boolean.class;
            case FIRST_NON_NULL -> !ret.isPrimitive();
        };

        if (!valid) throw new IllegalArgumentException(behavior + " does not support " + method + ", because of its return type");
    }

    @SuppressWarnings("unchecked")
    T loop(T[] listeners) {
        try {
            return (T) (Object) loopConstructor.invokeExact((Object[]) listeners);
        } catch (Throwable t) {
            throw new IllegalStateException("Could not create an invoker for " + type.getName(), t);
        }
    }

    /** Whether {@link #unrolled} is worth calling. A single listener is its own invoker. */
    boolean canUnroll(int listeners) {
        // Upper bound: 2 bytes to load each argument, and 16 for everything else.
        int bytesPerListener = 16 + 2 * method.getParameterCount();
        return listeners >= 2 && listeners <= MAX_UNROLLED && listeners * bytesPerListener < HUGE_METHOD;
    }

    /** Slow, call it off-thread. */
    T unrolled(T[] listeners) throws Throwable {
        // The listeners are passed as class data, which the generated code loads as constants.
        MethodHandles.Lookup hidden = lookup.defineHiddenClassWithClassData(unrolledClass(listeners.length), List.of(listeners), true);
        return type.cast(hidden.findConstructor(hidden.lookupClass(), MethodType.methodType(void.class)).invoke());
    }

    // ---- Bytecode ----

    private byte[] loopClass() {
        ClassWriter cw = startClass("Event$Loop");
        String self = generatedName("Event$Loop");
        String array = "[L" + typeName + ";";
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "listeners", array, null, null).visitEnd();

        MethodVisitor init = startConstructor(cw, "([Ljava/lang/Object;)V");
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitTypeInsn(CHECKCAST, array);
        init.visitFieldInsn(PUTFIELD, self, "listeners", array);
        init.visitInsn(RETURN);
        finish(init);

        MethodVisitor mv = startMethod(cw);
        // The first free local variables, after "this" and the parameters.
        int listeners = Type.getArgumentsAndReturnSizes(methodDesc) >> 2;
        int i = listeners + 1;
        Label top = new Label();
        Label end = new Label();

        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, self, "listeners", array);
        mv.visitVarInsn(ASTORE, listeners);
        mv.visitInsn(ICONST_0);
        mv.visitVarInsn(ISTORE, i);
        mv.visitLabel(top);
        mv.visitVarInsn(ILOAD, i);
        mv.visitVarInsn(ALOAD, listeners);
        mv.visitInsn(ARRAYLENGTH);
        mv.visitJumpInsn(IF_ICMPGE, end);
        callListener(mv, m -> {
            m.visitVarInsn(ALOAD, listeners);
            m.visitVarInsn(ILOAD, i);
            m.visitInsn(AALOAD);
        });
        mv.visitIincInsn(i, 1);
        mv.visitJumpInsn(GOTO, top);
        mv.visitLabel(end);
        returnDefault(mv);
        finish(mv);

        cw.visitEnd();
        return cw.toByteArray();
    }

    private byte[] unrolledClass(int count) {
        ClassWriter cw = startClass("Event$Unrolled");

        MethodVisitor init = startConstructor(cw, "()V");
        init.visitInsn(RETURN);
        finish(init);

        MethodVisitor mv = startMethod(cw);

        for (int i = 0; i < count; i++) {
            var listener = new ConstantDynamic("_", "L" + typeName + ";", CLASS_DATA_AT, i);
            callListener(mv, m -> m.visitLdcInsn(listener));
        }

        returnDefault(mv);
        finish(mv);

        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Hidden classes must be in the package of their lookup class, which is the listener interface. */
    private String generatedName(String simpleName) {
        return typeName.substring(0, typeName.lastIndexOf('/') + 1) + simpleName;
    }

    private ClassWriter startClass(String simpleName) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String type1, String type2) {
                return "java/lang/Object"; // the default loads both classes, possibly from the wrong class loader
            }
        };
        cw.visit(V16, ACC_FINAL | ACC_SUPER | ACC_SYNTHETIC, generatedName(simpleName), null, "java/lang/Object", new String[] {typeName});
        return cw;
    }

    private static MethodVisitor startConstructor(ClassWriter cw, String desc) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        return mv;
    }

    private MethodVisitor startMethod(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, method.getName(), methodDesc, null, null);
        mv.visitCode();
        return mv;
    }

    private static void finish(MethodVisitor mv) {
        mv.visitMaxs(0, 0); // computed by ASM
        mv.visitEnd();
    }

    /** Calls one listener, and returns early if its result says so. */
    private void callListener(MethodVisitor mv, Consumer<MethodVisitor> loadListener) {
        loadListener.accept(mv);
        int slot = 1;

        for (Type param : Type.getArgumentTypes(methodDesc)) {
            mv.visitVarInsn(param.getOpcode(ILOAD), slot);
            slot += param.getSize(); // long and double take two slots
        }

        mv.visitMethodInsn(INVOKEINTERFACE, typeName, method.getName(), methodDesc, true);
        Label next = new Label();

        switch (behavior) {
            case INVOKE_ALL -> { }
            case STOP_ON_FALSE -> {
                mv.visitJumpInsn(IFNE, next);
                mv.visitInsn(ICONST_0);
                mv.visitInsn(IRETURN);
            }
            case STOP_ON_TRUE -> {
                mv.visitJumpInsn(IFEQ, next);
                mv.visitInsn(ICONST_1);
                mv.visitInsn(IRETURN);
            }
            case FIRST_NON_NULL -> {
                mv.visitInsn(DUP);
                mv.visitJumpInsn(IFNULL, next);
                mv.visitInsn(ARETURN);
            }
        }

        mv.visitLabel(next);
        if (behavior == Event.Behavior.FIRST_NON_NULL) mv.visitInsn(POP);
    }

    /** Returns the result for when no listener returned early. */
    private void returnDefault(MethodVisitor mv) {
        switch (behavior) {
            case INVOKE_ALL -> mv.visitInsn(RETURN);
            case STOP_ON_FALSE -> {
                mv.visitInsn(ICONST_1);
                mv.visitInsn(IRETURN);
            }
            case STOP_ON_TRUE -> {
                mv.visitInsn(ICONST_0);
                mv.visitInsn(IRETURN);
            }
            case FIRST_NON_NULL -> {
                mv.visitInsn(ACONST_NULL);
                mv.visitInsn(ARETURN);
            }
        }
    }
}
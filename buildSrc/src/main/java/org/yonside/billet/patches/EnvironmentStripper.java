package org.yonside.billet.patches;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import java.util.List;
import java.util.Set;

/**
 * Takes the side annotations out of a class. The authoring jar has them, stubbed in to merge the sides, but the
 * production base never did, so a patched class that kept them would differ from its base in more than the edit.
 */
final class EnvironmentStripper {
    private static final Set<String> DESCRIPTORS = Set.of(
            AuthoringBase.MARKER.annotationDescriptor(),
            AuthoringBase.MARKER.interfaceAnnotationDescriptor(),
            AuthoringBase.MARKER.interfaceContainerDescriptor());

    private EnvironmentStripper() {
    }

    static byte[] strip(byte[] classBytes) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        node.visibleAnnotations = without(node.visibleAnnotations);
        node.invisibleAnnotations = without(node.invisibleAnnotations);
        node.fields.forEach(field -> {
            field.visibleAnnotations = without(field.visibleAnnotations);
            field.invisibleAnnotations = without(field.invisibleAnnotations);
        });
        node.methods.forEach(method -> {
            method.visibleAnnotations = without(method.visibleAnnotations);
            method.invisibleAnnotations = without(method.invisibleAnnotations);
        });
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static List<AnnotationNode> without(List<AnnotationNode> annotations) {
        if (annotations == null) return null;
        List<AnnotationNode> kept = annotations.stream().filter(a -> !DESCRIPTORS.contains(a.desc)).toList();
        return kept.isEmpty() ? null : kept;
    }
}

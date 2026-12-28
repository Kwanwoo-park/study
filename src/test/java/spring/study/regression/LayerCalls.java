package spring.study.regression;

import org.springframework.asm.ClassReader;
import org.springframework.asm.ClassVisitor;
import org.springframework.asm.Handle;
import org.springframework.asm.MethodVisitor;
import org.springframework.asm.Opcodes;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class LayerCalls {
    private record MethodRef(String owner, String name, String descriptor) {
        String type() {
            return owner.replace('/', '.');
        }

        String label() {
            return type() + "." + name;
        }
    }

    private final Map<MethodRef, Set<MethodRef>> calls = new HashMap<>();
    private final Layer.Index layers;

    private LayerCalls(Layer.Index layers) {
        this.layers = layers;
    }

    static List<String> violations(Resource[] classes, Layer.Index layers) throws IOException {
        LayerCalls graph = new LayerCalls(layers);
        for (Resource resource : classes) {
            try (InputStream input = resource.getInputStream()) {
                graph.read(new ClassReader(input));
            }
        }
        List<String> violations = new ArrayList<>();
        for (MethodRef source : graph.calls.keySet()) {
            Layer layer = layers.get(source.type());
            if (layer == Layer.FACADE || layer == Layer.SERVICE) {
                graph.check(source, new ArrayList<>(List.of(source)), new HashSet<>(), violations);
            }
        }
        return violations;
    }

    private void check(MethodRef source, List<MethodRef> path, Set<MethodRef> visited, List<String> violations) {
        MethodRef caller = path.get(path.size() - 1);
        Layer from = layers.get(source.type());
        for (MethodRef target : calls.getOrDefault(caller, Set.of())) {
            Layer to = layers.get(target.type());
            if (from == to && layers.owner(source.type()).equals(layers.owner(target.type()))) continue;
            boolean bypass = (from == Layer.SERVICE && to == Layer.FACADE)
                    || (from == Layer.FACADE && to == Layer.REPOSITORY && caller.equals(source));
            if (from == to || bypass) {
                violations.add(path.stream().map(MethodRef::label).collect(Collectors.joining(" -> ")) + " -> " + target.label());
            } else if (to == Layer.OTHER && visited.add(target)) {
                path.add(target);
                check(source, path, visited, violations);
                path.remove(path.size() - 1);
            }
        }
    }

    private void read(ClassReader reader) {
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                MethodRef caller = new MethodRef(reader.getClassName(), name, descriptor);
                Set<MethodRef> targets = new LinkedHashSet<>();
                calls.put(caller, targets);
                return new MethodVisitor(Opcodes.ASM9) {
                    private void add(String owner, String method, String descriptor) {
                        if (owner.startsWith("spring/study/")) targets.add(new MethodRef(owner, method, descriptor));
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String method, String descriptor, boolean isInterface) {
                        add(owner, method, descriptor);
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrap, Object... args) {
                        // Java compiles method references and lambda bodies into bootstrap method handles.
                        for (Object arg : args) {
                            if (arg instanceof Handle handle && handle.getTag() >= Opcodes.H_INVOKEVIRTUAL) {
                                add(handle.getOwner(), handle.getName(), handle.getDesc());
                            }
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }
}

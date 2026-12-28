package spring.study.regression;

import org.springframework.core.io.Resource;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

enum Layer {
    FACADE, SERVICE, CONTROLLER, REPOSITORY, OTHER;

    record Index(Map<String, Layer> types, Map<String, String> enclosingTypes) {
        String owner(String name) {
            while (enclosingTypes.containsKey(name)) name = enclosingTypes.get(name);
            return name;
        }

        Layer get(String name) {
            return types.getOrDefault(owner(name), OTHER);
        }
    }

    static Index index(Resource[] classes) throws IOException {
        CachingMetadataReaderFactory readers = new CachingMetadataReaderFactory();
        Map<String, Layer> layers = new HashMap<>();
        Map<String, String> enclosingTypes = new HashMap<>();
        for (Resource resource : classes) {
            AnnotationMetadata metadata = readers.getMetadataReader(resource).getAnnotationMetadata();
            String name = metadata.getClassName();
            String enclosing = metadata.getEnclosingClassName();
            // Records and helpers belong to their enclosing type. Nested beans have their own boundary.
            if (enclosing != null && !metadata.isAnnotated(Component.class.getName())
                    && !name.endsWith("Facade") && !name.endsWith("Service")) {
                enclosingTypes.put(name, enclosing);
            } else {
                layers.put(name, classify(metadata));
            }
        }
        return new Index(layers, enclosingTypes);
    }

    private static Layer classify(AnnotationMetadata metadata) {
        String name = metadata.getClassName();
        // Facades are also Spring @Service beans. Check their role before the stereotype.
        if (name.contains(".facade.") || name.endsWith("Facade")) return FACADE;
        if (name.contains(".service.") || name.endsWith("Service") || metadata.isAnnotated(Service.class.getName())) return SERVICE;
        if (metadata.isAnnotated(Controller.class.getName())) return CONTROLLER;
        if (name.contains(".repository.")) return REPOSITORY;
        return OTHER;
    }
}

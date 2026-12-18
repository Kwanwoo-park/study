package spring.study.regression;

import org.springframework.core.io.Resource;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

enum Layer {
    FACADE, SERVICE, CONTROLLER, REPOSITORY, OTHER;

    static Map<String, Layer> index(Resource[] classes) throws IOException {
        var readers = new CachingMetadataReaderFactory();
        Map<String, Layer> layers = new HashMap<>();
        for (var resource : classes) {
            var metadata = readers.getMetadataReader(resource).getAnnotationMetadata();
            layers.put(metadata.getClassName(), classify(metadata));
        }
        return layers;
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

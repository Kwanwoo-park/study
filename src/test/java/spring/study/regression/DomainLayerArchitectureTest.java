package spring.study.regression;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.ResponseEntity;
import org.springframework.ui.Model;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import spring.study.StudyApplication;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DomainLayerArchitectureTest {
    private static final Set<String> HTTP_ADAPTERS = Set.of(
            "spring.study.common.service.JwtManager",
            "spring.study.jwt.service.JwtCookieService");

    private Resource[] mainClasses;
    private Layer.Index layers;

    @BeforeAll
    void discoverApplicationTypes() throws IOException {
        URL packageRoot = new URL(StudyApplication.class.getResource("StudyApplication.class"), ".");
        mainClasses = new PathMatchingResourcePatternResolver().getResources(packageRoot.toExternalForm() + "**/*.class");
        layers = Layer.index(mainClasses);
    }

    @Test
    void springWiresAllRealControllersAndFacades() throws Exception {
        List<Class<?>> controllers = classes(Layer.CONTROLLER);
        List<Class<?>> facades = classes(Layer.FACADE);
        assertThat(controllers).isNotEmpty();
        assertThat(facades).isNotEmpty();
        List<Class<?>> applicationTypes = new ArrayList<>(controllers);
        applicationTypes.addAll(facades);

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(applicationTypes.toArray(Class<?>[]::new));
            // Only lower services/infrastructure are mocked, never a controller or facade.
            applicationTypes.stream()
                    .flatMap(type -> Arrays.stream(type.getDeclaredConstructors()))
                    .flatMap(constructor -> Arrays.stream(constructor.getParameters()))
                    .filter(parameter -> !applicationTypes.contains(parameter.getType()))
                    .forEach(parameter -> registerDependency(context, parameter));
            context.refresh();
            for (Class<?> type : applicationTypes) {
                assertThat(mockingDetails(context.getBean(type)).isMock()).as(type.getName()).isFalse();
            }
        }
    }

    @Test
    void controllersAndFacadesRespectLayerBoundaries() throws Exception {
        for (Layer layer : List.of(Layer.CONTROLLER, Layer.FACADE)) {
            for (Class<?> type : classes(layer)) {
                if (layer == Layer.CONTROLLER) {
                    assertThat(Arrays.stream(type.getDeclaredFields()).map(field -> field.getType().getName()))
                            .as(type.getName()).doesNotContain("jakarta.persistence.EntityManager");
                }
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) continue;
                    String dependency = field.getType().getName();
                    assertThat(dependency).as(type.getName() + "." + field.getName()).doesNotContain(".repository.");
                    if (layer == Layer.FACADE) {
                        assertThat(dependencyLayer(field)).as(type.getName() + "." + field.getName()).isNotEqualTo(Layer.FACADE);
                    }
                    if (layer == Layer.CONTROLLER && !HTTP_ADAPTERS.contains(dependency)) {
                        assertThat(dependency).as(type.getName() + "." + field.getName()).doesNotContain(".service.");
                    }
                }
            }
        }
    }

    @Test
    void viewAndApiFacadesKeepTheirOwnPresentationTypes() throws Exception {
        for (Class<?> type : classes(Layer.FACADE)) {
            for (Method method : type.getDeclaredMethods()) {
                Class<?> result = method.getReturnType();
                if (isViewType(result) || Arrays.stream(method.getParameterTypes()).anyMatch(this::isViewType)) {
                    assertThat(type.getSimpleName()).as(method.toGenericString()).endsWith("ViewFacade");
                }
                if (ResponseEntity.class.isAssignableFrom(result) || ResponseBodyEmitter.class.isAssignableFrom(result)) {
                    assertThat(type.getSimpleName()).as(method.toGenericString()).endsWith("ApiFacade");
                }
            }
        }
        for (Class<?> type : classes(Layer.CONTROLLER)) {
            for (Field field : type.getDeclaredFields()) {
                if (type.isAnnotationPresent(RestController.class)) {
                    assertThat(field.getType().getSimpleName()).as(field.toString()).doesNotEndWith("ViewFacade");
                }
                if (type.getSimpleName().endsWith("ViewController")) {
                    assertThat(field.getType().getSimpleName()).as(field.toString()).doesNotEndWith("ApiFacade");
                }
            }
        }
    }

    private boolean isViewType(Class<?> type) {
        return Model.class.isAssignableFrom(type) || ModelMap.class.isAssignableFrom(type)
                || ModelAndView.class.isAssignableFrom(type);
    }

    @Test
    void servicesAvoidFacadesAndHttpResponses() throws Exception {
        for (Class<?> type : classes(Layer.SERVICE)) {
            for (Field field : type.getDeclaredFields()) {
                assertThat(dependencyLayer(field)).as(type.getName() + "." + field.getName())
                        .isNotIn(Layer.FACADE, Layer.SERVICE);
            }
            long repositories = Arrays.stream(type.getDeclaredFields())
                    .filter(field -> !Modifier.isStatic(field.getModifiers()))
                    .filter(field -> field.getType().getName().contains(".repository."))
                    .count();
            assertThat(repositories).as(type.getName() + " repository dependencies").isLessThanOrEqualTo(1L);
            for (Method method : type.getDeclaredMethods()) {
                if (!Modifier.isPublic(method.getModifiers())) continue;
                assertThat(ResponseEntity.class.isAssignableFrom(method.getReturnType())).as(method.toGenericString()).isFalse();
                if (!HTTP_ADAPTERS.contains(type.getName())) {
                    assertThat(Arrays.stream(method.getParameterTypes()).map(Class::getName))
                            .as(method.toGenericString()).noneMatch(name -> name.startsWith("jakarta.servlet."));
                }
            }
        }
    }

    @Test
    void bytecodeRespectsLayerBoundaries() throws IOException {
        assertThat(LayerCalls.violations(mainClasses, layers)).isEmpty();
    }

    private Layer dependencyLayer(Field field) {
        String target = field.getType().getName();
        String owner = layers.owner(target);
        // A bean can store its own nested data without injecting another bean.
        if (!target.equals(owner) && owner.equals(field.getDeclaringClass().getName())) return Layer.OTHER;
        return layers.get(target);
    }

    private List<Class<?>> classes(Layer layer) throws ClassNotFoundException {
        List<Class<?>> classes = new ArrayList<>();
        for (Map.Entry<String, Layer> entry : layers.types().entrySet()) {
            if (entry.getValue() == layer) classes.add(Class.forName(entry.getKey()));
        }
        return classes;
    }

    private void registerDependency(AnnotationConfigApplicationContext context, Parameter parameter) {
        Class<?> type = parameter.getType();
        Qualifier qualifier = parameter.getAnnotation(Qualifier.class);
        String beanName = qualifier == null || qualifier.value().isBlank() ? type.getName() : qualifier.value();
        if (!context.getBeanFactory().containsSingleton(beanName)) {
            context.getBeanFactory().registerSingleton(beanName, mock(type));
        }
    }
}

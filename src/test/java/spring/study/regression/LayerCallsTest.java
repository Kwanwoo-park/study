package spring.study.regression;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import spring.study.chat.facade.ChatPollFacade;
import spring.study.studio.ops.Maintenance;

import java.io.IOException;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

class LayerCallsTest {
    @Test
    void detectsPeersOutsideConventionalPackagesIncludingMethodReferences() throws IOException {
        Resource[] classes = {resource(FeatureActions.class), resource(Helper.class), resource(FeatureFacade.class),
                resource(Maintenance.class), resource(ChatPollFacade.class)};
        var layers = Layer.index(classes);

        assertThat(layers.get(FeatureActions.class.getName())).isEqualTo(Layer.SERVICE);
        assertThat(layers.get(FeatureFacade.class.getName())).isEqualTo(Layer.FACADE);
        assertThat(LayerCalls.violations(classes, layers)).containsExactlyInAnyOrder(
                FeatureActions.class.getName() + ".direct -> " + Maintenance.class.getName() + ".current",
                FeatureActions.class.getName() + ".indirect -> " + Helper.class.getName() + ".read -> "
                        + Maintenance.class.getName() + ".current",
                FeatureFacade.class.getName() + ".peer -> " + ChatPollFacade.class.getName() + ".list");
    }

    @Test
    void distinguishesSeparateBeansFromTheirOwnNestedTypes() throws IOException {
        Resource[] classes = {resource(Reader.class), resource(Writer.class), resource(Writer.Result.class),
                resource(ReadFacade.class), resource(WriteFacade.class)};

        assertThat(LayerCalls.violations(classes, Layer.index(classes))).containsExactlyInAnyOrder(
                Reader.class.getName() + ".peer -> " + Writer.class.getName() + ".write",
                Reader.class.getName() + ".read -> " + Writer.Result.class.getName() + ".value",
                Reader.class.getName() + ".upstream -> " + WriteFacade.class.getName() + ".save",
                ReadFacade.class.getName() + ".peer -> " + WriteFacade.class.getName() + ".save");
    }

    private Resource resource(Class<?> type) {
        return new ClassPathResource(type.getName().replace('.', '/') + ".class");
    }

    @Service
    class FeatureActions {
        void direct(Maintenance maintenance) {
            maintenance.current();
        }

        Supplier<?> indirect(Maintenance maintenance) {
            return Helper.read(maintenance);
        }
    }

    static class Helper {
        static Supplier<?> read(Maintenance maintenance) {
            return maintenance::current;
        }
    }

    @Service
    class FeatureFacade {
        void peer(ChatPollFacade polls) {
            polls.list("room", null);
        }

        void allowed(FeatureActions actions, Maintenance maintenance) {
            actions.direct(maintenance);
        }
    }

    @Service
    static class Reader {
        void peer(Writer writer) { writer.write(); }
        int read(Writer.Result result) { return result.value(); }
        Runnable upstream(WriteFacade facade) { return facade::save; }
    }

    @Service
    static class Writer {
        record Result(int value) {}
        Result write() { return new Result(1); }
    }

    static class ReadFacade {
        void peer(WriteFacade facade) { facade.save(); }
        int allowed(Writer writer) { return writer.write().value(); }
    }

    static class WriteFacade {
        void save() {}
    }
}

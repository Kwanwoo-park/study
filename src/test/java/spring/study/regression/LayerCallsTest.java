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
}

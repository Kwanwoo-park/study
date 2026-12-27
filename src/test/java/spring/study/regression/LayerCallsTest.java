package spring.study.regression;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class LayerCallsTest {
    @Test
    void distinguishesSeparateBeansFromTheirOwnNestedTypes() throws IOException {
        Resource[] classes = {resource(Reader.class), resource(Writer.class), resource(Writer.Result.class),
                resource(ReadFacade.class), resource(WriteFacade.class), resource(Helper.class)};

        assertThat(LayerCalls.violations(classes, Layer.index(classes))).containsExactlyInAnyOrder(
                Reader.class.getName() + ".peer -> " + Writer.class.getName() + ".write",
                Reader.class.getName() + ".read -> " + Writer.Result.class.getName() + ".value",
                Reader.class.getName() + ".upstream -> " + Helper.class.getName() + ".save -> " + WriteFacade.class.getName() + ".save",
                ReadFacade.class.getName() + ".peer -> " + WriteFacade.class.getName() + ".save");
    }

    private Resource resource(Class<?> type) {
        return new ClassPathResource(type.getName().replace('.', '/') + ".class");
    }

    static class Helper {
        static Runnable save(WriteFacade facade) { return facade::save; }
    }

    @Service
    static class Reader {
        void peer(Writer writer) { writer.write(); }
        int read(Writer.Result result) { return result.value(); }
        Runnable upstream(WriteFacade facade) { return Helper.save(facade); }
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

package spring.study;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import java.util.Map;

@EnableJpaAuditing
@SpringBootApplication
public class StudyApplication {

	public static void main(String[] args) {
		SpringApplication application = new SpringApplication(StudyApplication.class);
		application.setDefaultProperties(Map.of(
				"spring.servlet.multipart.max-file-size", "100MB",
				"spring.servlet.multipart.max-request-size", "1GB",
				"spring.http.converters.preferred-json-mapper", "jackson2",
				"spring.websocket.messaging.preferred-json-mapper", "jackson2"));
		application.run(args);
	}

}

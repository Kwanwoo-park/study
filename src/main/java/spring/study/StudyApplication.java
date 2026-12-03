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
				"spring.http.converters.preferred-json-mapper", "jackson2",
				"spring.websocket.messaging.preferred-json-mapper", "jackson2"));
		application.run(args);
	}

}

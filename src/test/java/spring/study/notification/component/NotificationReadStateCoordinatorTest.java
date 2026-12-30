package spring.study.notification.component;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import spring.study.common.service.EmitterService;
import spring.study.member.entity.Member;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.entity.Status;
import spring.study.notification.repository.NotificationRepository;
import spring.study.notification.service.NotificationService;

import java.time.LocalDateTime;

import static org.mockito.Mockito.*;

@SpringJUnitConfig
class NotificationReadStateCoordinatorTest {
    // Exercise Spring's real AFTER_COMMIT listener without bootstrapping the application JPA model.
    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @Import({NotificationService.class, NotificationReadStateCoordinator.class})
    static class Config {
        @Bean
        PlatformTransactionManager transactionManager() {
            return new JdbcTransactionManager(new DriverManagerDataSource("jdbc:h2:mem:"));
        }
    }

    @Autowired NotificationService notifications;
    @Autowired NotificationReadStateCoordinator coordinator;
    @Autowired PlatformTransactionManager manager;
    @MockitoBean NotificationRepository records;
    @MockitoBean EmitterService emitters;
    @MockitoBean NotificationRealtimePublisher publisher;

    @Test
    void readStateUpdatesAfterCommitAndRetriesRedis() {
        TransactionTemplate transactions = new TransactionTemplate(manager);
        Member member = Member.builder().id(7L).build();
        LocalDateTime cutoff = LocalDateTime.now();
        NotificationReadState read = new NotificationReadState(member.getId(), null, null, null, cutoff);
        doThrow(new IllegalStateException("offline")).doNothing().when(publisher).publishReadState(read);

        transactions.executeWithoutResult(status -> {
            notifications.updateAllRead(member, cutoff);
            status.setRollbackOnly();
        });
        verifyNoInteractions(emitters, publisher);

        transactions.executeWithoutResult(status -> {
            notifications.updateAllRead(member, cutoff);
            verifyNoInteractions(emitters, publisher);
        });
        verify(records, times(2)).updateAll(member.getId(), Status.READ, cutoff);
        verify(emitters).applyReadState(read);
        verify(publisher).publishReadState(read);

        coordinator.retryPending();
        verify(publisher, times(2)).publishReadState(read);
        coordinator.retryPending();
        verify(publisher, times(2)).publishReadState(read);
        verify(emitters).applyReadState(read);
    }
}

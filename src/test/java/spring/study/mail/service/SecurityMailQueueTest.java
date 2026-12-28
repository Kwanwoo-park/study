package spring.study.mail.service;

import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import spring.study.mail.entity.SecurityMail;
import spring.study.mail.repository.SecurityMailRepository;
import spring.study.member.entity.Member;

import java.time.Instant;
import java.util.Optional;

import static org.mockito.Mockito.*;

class SecurityMailQueueTest {
    @Test
    void onlyLeaseHolderSendsAndRetriesAreBounded() {
        SecurityMailRepository jobs = mock(SecurityMailRepository.class);
        JavaMailSender sender = mock(JavaMailSender.class);
        SecurityMailQueue service = new SecurityMailQueue(jobs, sender);
        ReflectionTestUtils.setField(service, "from", "service@example.test");
        SecurityMail job = new SecurityMail(10L, SecurityMail.Kind.PASSWORD);
        ReflectionTestUtils.setField(job, "id", 1L);
        when(jobs.findRecipient(eq(1L), anyString())).thenReturn(Optional.of(Member.builder().email("account@example.test").build()));
        when(jobs.claim(eq(1L), anyInt(), any(), anyString(), any())).thenReturn(0, 1);
        service.deliver(job);
        verify(jobs, never()).findRecipient(anyLong(), anyString());
        verifyNoInteractions(sender);
        doThrow(new MailSendException("offline")).doThrow(new MailSendException("offline"))
                .doNothing().when(sender).send(any(SimpleMailMessage.class));
        service.deliver(job);
        verify(jobs).retry(eq(1L), anyString(), argThat(t -> t != null && t.isAfter(Instant.now().plusSeconds(50))));
        ReflectionTestUtils.setField(job, "attempts", 4);
        service.deliver(job);
        verify(jobs).retry(eq(1L), anyString(), isNull());
        verify(jobs, never()).complete(anyLong(), anyString());
        service.deliver(job);
        verify(jobs).complete(eq(1L), anyString());
        service.shutdown();
    }
}

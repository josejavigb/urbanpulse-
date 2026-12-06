package com.urbanpulse.backend.lifecycle.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Correos atascados en SENDING contra PostgreSQL real (issue #260, deuda D-L20). Si la aplicación cae entre la reserva
 * y el resultado, el correo se queda en SENDING para siempre: la tarea lo pasa a FAILED cuando la reserva supera el
 * umbral (urbanpulse.mail.sending-timeout, 10 min por defecto), sin reenviarlo. La tarea se llama directamente, sin
 * esperar al cron. Otros tests dejan notificaciones en la misma base de datos, así que se comprueban solo las de este.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class StuckSendingEmailTaskIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(260_000);
    private static final String ADDRESS = "ciudadano260@urbanpulse.dev";

    @Autowired
    private StuckSendingEmailTask task;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @Tag("regression")
    void failStuck_marksOnlyOldSendingAsFailed(CapturedOutput output) {
        // given: reservas de hace 30 min (más que el umbral) y de hace 1 min (menos)
        long stuck = notification("SENDING", "now() - interval '30 minutes'");
        long recent = notification("SENDING", "now() - interval '1 minute'");
        long sent = notification("SENT", "now() - interval '30 minutes'");
        long failed = notification("FAILED", "now() - interval '30 minutes'");
        long pending = notification("PENDING", "null");

        // when
        task.failStuck();

        // then: solo el atascado pasa a FAILED, con una línea de log que da su id
        assertThat(emailStatusOf(stuck)).isEqualTo("FAILED");
        assertThat(emailStatusOf(recent)).isEqualTo("SENDING");
        assertThat(emailStatusOf(sent)).isEqualTo("SENT");
        assertThat(emailStatusOf(failed)).isEqualTo("FAILED");
        assertThat(emailStatusOf(pending)).isEqualTo("PENDING");
        assertThat(output).contains("Correo de la notificacion " + stuck + " atascado en SENDING");
        assertThat(output).doesNotContain("Correo de la notificacion " + recent + " atascado");
    }

    @Test
    @Tag("regression")
    void claimEmail_recordsWhenItWasClaimed() {
        // given
        long pending = notification("PENDING", "null");

        // when: la reserva del listener (PENDING -> SENDING)
        int claimed = new TransactionTemplate(transactionManager)
                .execute(status -> notificationRepository.claimEmail(pending));

        // then: la tarea puede saber cuánto lleva en SENDING
        assertThat(claimed).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select email_claimed_at > now() - interval '1 minute' from notifications
                where id = ? and email_status = 'SENDING'""", Boolean.class, pending)).isTrue();
    }

    @Test
    @Tag("regression")
    void lateSentResult_afterTheTaskFailedTheEmail_keepsFailedAndLogsIt(CapturedOutput output) {
        // given: mientras el envío está en curso, otra parte (la tarea) pasa el correo de SENDING a FAILED
        long notificationId = notification("PENDING", "null");
        JavaMailSender mailSender = mock(JavaMailSender.class);
        doAnswer(invocation -> failWhileSending(notificationId)).when(mailSender).send(any(SimpleMailMessage.class));

        // when: el envío termina bien después
        assertThatNoException().isThrownBy(() -> listener(mailSender).on(new NotificationCreated(notificationId)));

        // then: sigue en FAILED, con una línea de log que da el id y nunca la dirección
        assertThat(emailStatusOf(notificationId)).isEqualTo("FAILED");
        assertThat(output).contains("Correo de la notificacion " + notificationId
                + " enviado aunque ya constaba como fallido").doesNotContain(ADDRESS);
    }

    @Test
    @Tag("regression")
    void lateFailedResult_afterTheTaskFailedTheEmail_keepsFailed() {
        // given: igual, pero el envío termina en fallo
        long notificationId = notification("PENDING", "null");
        JavaMailSender mailSender = mock(JavaMailSender.class);
        doAnswer(invocation -> {
            failWhileSending(notificationId);
            throw new MailSendException("SMTP caído");
        }).when(mailSender).send(any(SimpleMailMessage.class));

        // when / then
        assertThatNoException().isThrownBy(() -> listener(mailSender).on(new NotificationCreated(notificationId)));
        assertThat(emailStatusOf(notificationId)).isEqualTo("FAILED");
    }

    /** El listener con la base real; se llama directamente, sin @Async, para ver si lanza. */
    private EmailNotificationListener listener(JavaMailSender mailSender) {
        UserDirectory userDirectory = mock(UserDirectory.class);
        when(userDirectory.emailOf(any())).thenReturn(Optional.of(ADDRESS));
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mailSender);
        return new EmailNotificationListener(notificationRepository, userDirectory, provider, transactionManager,
                "no-reply@urbanpulse.dev", 3, Duration.ZERO);
    }

    /** Lo que hace la tarea con un correo atascado: de SENDING a FAILED, en su propia transacción. */
    private Object failWhileSending(long notificationId) {
        int failed = new TransactionTemplate(transactionManager)
                .execute(status -> notificationRepository.failSendingEmail(notificationId));
        assertThat(failed).isEqualTo(1);
        return null;
    }

    /** Inserta una notificación con su entrega por correo y el instante de la reserva (una expresión SQL). */
    private long notification(String emailStatus, String claimedAt) {
        long recipient = NEXT_USER.incrementAndGet();
        jdbc.update("""
                insert into notifications (recipient_id, incident_id, message, read, event_key, created_at,
                                           email_status, email_claimed_at)
                values (?, 1, 'Aviso', false, ?, now(), ?, %s)""".formatted(claimedAt),
                recipient, "issue260:" + recipient, emailStatus);
        return jdbc.queryForObject("select id from notifications where recipient_id = ?", Long.class, recipient);
    }

    private String emailStatusOf(long notificationId) {
        return jdbc.queryForObject("select email_status from notifications where id = ?", String.class,
                notificationId);
    }
}

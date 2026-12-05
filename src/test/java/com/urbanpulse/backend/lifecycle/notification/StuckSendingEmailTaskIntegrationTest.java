package com.urbanpulse.backend.lifecycle.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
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

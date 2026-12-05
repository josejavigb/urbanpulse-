package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;

/**
 * Pasa a FAILED los correos que llevan en SENDING más que el umbral (issue #260, D-L20): la aplicación cayó, o hubo un
 * error inesperado, entre la reserva y el resultado. No los reenvía: no se sabe si salieron y podrían duplicarse. Si el
 * envío termina después, su resultado no cambia la entrega, que ya está decidida. Los logs llevan el id de la
 * notificación, nunca la dirección.
 */
@Component
class StuckSendingEmailTask {

    private static final Logger log = LoggerFactory.getLogger(StuckSendingEmailTask.class);

    private final NotificationRepository notificationRepository;
    private final Duration sendingTimeout;

    StuckSendingEmailTask(NotificationRepository notificationRepository,
                          @Value("${urbanpulse.mail.sending-timeout}") Duration sendingTimeout) {
        if (sendingTimeout.isNegative() || sendingTimeout.isZero()) {
            throw new IllegalArgumentException("urbanpulse.mail.sending-timeout debe ser positivo: " + sendingTimeout);
        }
        this.notificationRepository = notificationRepository;
        this.sendingTimeout = sendingTimeout;
    }

    /**
     * Marca como fallidos los correos atascados en SENDING.
     *
     * @return cuántos correos se han marcado
     */
    @Scheduled(cron = "${urbanpulse.mail.sending-timeout-cron}")
    @Transactional
    public int failStuck() {

        List<Long> stuck = notificationRepository.findEmailIdsSendingLongerThan(sendingTimeout.toSeconds());
        int failed = 0;
        for (Long notificationId : stuck) {
            if (notificationRepository.failSendingEmail(notificationId) == 1) {
                log.warn("Correo de la notificacion {} atascado en SENDING mas de {}: se marca FAILED sin reenviarlo",
                        notificationId, sendingTimeout);
                failed++;
            }
        }
        return failed;
    }
}

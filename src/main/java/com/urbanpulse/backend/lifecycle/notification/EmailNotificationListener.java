package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.lifecycle.domain.EmailStatus;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.ConnectException;
import java.time.Duration;
import java.util.Optional;

/**
 * Envía por correo las notificaciones pendientes (spec lifecycle/005, ADR-0013), con reintentos limitados solo cuando
 * no se pudo conectar con el servidor (spec lifecycle/008, D-L12). Los logs llevan el id de la notificación, nunca la
 * dirección.
 * Sin transacción propia: la reserva (PENDING -> SENDING) y el resultado van cada uno en una transacción corta, y los
 * intentos y sus esperas, fuera de ellas, para no retener una conexión de la base de datos.
 */
@Component
class EmailNotificationListener {

    /** Asunto fijo de los correos. */
    static final String SUBJECT = "UrbanPulse: novedades en tu incidencia";

    private static final Logger log = LoggerFactory.getLogger(EmailNotificationListener.class);

    private final NotificationRepository notificationRepository;
    private final UserDirectory userDirectory;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final TransactionTemplate transactions;
    private final String from;
    private final int maxAttempts;
    private final Duration retryDelay;

    /** El JavaMailSender es opcional: sin servidor de correo configurado, los envíos quedan en FAILED. */
    EmailNotificationListener(NotificationRepository notificationRepository, UserDirectory userDirectory,
                              ObjectProvider<JavaMailSender> mailSender, PlatformTransactionManager transactionManager,
                              @Value("${urbanpulse.mail.from}") String from,
                              @Value("${urbanpulse.mail.max-attempts}") int maxAttempts,
                              @Value("${urbanpulse.mail.retry-delay}") Duration retryDelay) {
        this.notificationRepository = notificationRepository;
        this.userDirectory = userDirectory;
        this.mailSender = mailSender;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.from = from;
        this.maxAttempts = maxAttempts;
        this.retryDelay = retryDelay;
    }

    /**
     * Reserva el correo, lo envía y deja la entrega en SENT o FAILED. Un evento repetido, o un envío ya reservado por
     * otro proceso, no lo reenvía (spec 005, criterios 4 y 6; spec 008, criterio 8).
     */
    @Async
    @TransactionalEventListener
    void on(NotificationCreated event) {

        Optional<Notification> claimed = transactions.execute(status -> claim(event.notificationId()));
        if (claimed == null || claimed.isEmpty()) {
            // Ya reservada, enviada o fallida: un evento repetido no la vuelve a intentar
            return;
        }
        Notification notification = claimed.get();
        EmailStatus result = deliver(notification);
        transactions.executeWithoutResult(status -> saveResult(notification.getId(), result));
    }

    /**
     * Guarda el resultado solo si el correo sigue en SENDING. Si otra parte ya decidió la entrega (la tarea de los
     * correos atascados lo pasó a FAILED, issue #260), el resultado se ignora sin error.
     */
    private void saveResult(Long notificationId, EmailStatus result) {
        if (result == EmailStatus.SENT) {
            if (notificationRepository.markSendingEmailSent(notificationId) == 0) {
                log.warn("Correo de la notificacion {} enviado aunque ya constaba como fallido", notificationId);
            }
        } else {
            notificationRepository.failSendingEmail(notificationId);
        }
    }

    /** Pasa la entrega de PENDING a SENDING y devuelve la notificación, o nada si otro proceso ya la tiene. */
    private Optional<Notification> claim(Long notificationId) {
        if (notificationRepository.claimEmail(notificationId) == 0) {
            return Optional.empty();
        }
        return notificationRepository.findById(notificationId);
    }

    /** Busca la dirección y el servidor de correo y envía; devuelve SENT o FAILED. */
    private EmailStatus deliver(Notification notification) {

        Optional<String> address = userDirectory.emailOf(notification.getRecipientId());
        if (address.isEmpty()) {
            log.warn("Correo de la notificacion {}: el destinatario no tiene correo", notification.getId());
            return EmailStatus.FAILED;
        }
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) {
            log.warn("Correo de la notificacion {}: el correo no esta configurado (SPRING_MAIL_HOST)",
                    notification.getId());
            return EmailStatus.FAILED;
        }
        return send(notification, sender, address.get());
    }

    /**
     * Envía el correo hasta maxAttempts veces. Solo reintenta si no se pudo conectar con el servidor: el mensaje no
     * llegó, así que reintentar no lo duplica. Cualquier otro fallo es FAILED sin reintentar (spec 008, decisión 3).
     */
    private EmailStatus send(Notification notification, JavaMailSender sender, String address) {

        SimpleMailMessage message = mailMessage(address, notification.getMessage());
        for (int attempt = 1; ; attempt++) {
            try {
                sender.send(message);
                log.info("Correo de la notificacion {} enviado (intento {})", notification.getId(), attempt);
                return EmailStatus.SENT;
            } catch (RuntimeException e) {
                if (!isConnectionFailure(e) || attempt >= maxAttempts) {
                    log.warn("Correo de la notificacion {} no enviado tras {} intento(s) ({})", notification.getId(),
                            attempt, e.getClass().getSimpleName());
                    return EmailStatus.FAILED;
                }
                log.info("Correo de la notificacion {}: sin conexion con el servidor, se reintenta (intento {})",
                        notification.getId(), attempt);
                if (!waitBeforeRetry()) {
                    return EmailStatus.FAILED;
                }
            }
        }
    }

    /**
     * Si el servidor SMTP rechazó la conexión: la cadena de causas lleva un ConnectException (también dentro del
     * MailConnectException de Angus Mail). Un timeout al conectar no cuenta, por prudencia.
     */
    private static boolean isConnectionFailure(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException) {
                return true;
            }
        }
        return false;
    }

    /** Espera retryDelay; si interrumpen el hilo, no reintenta. */
    private boolean waitBeforeRetry() {
        try {
            Thread.sleep(retryDelay.toMillis());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Mensaje de texto plano, con el mismo texto de la notificación (decisión 5). */
    private SimpleMailMessage mailMessage(String to, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(SUBJECT);
        message.setText(text);
        return message;
    }
}

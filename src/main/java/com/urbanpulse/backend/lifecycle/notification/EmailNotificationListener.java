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
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Envía por correo las notificaciones pendientes, con un solo intento (spec lifecycle/005, ADR-0013).
 * Los logs llevan el id de la notificación, nunca la dirección.
 */
@Component
class EmailNotificationListener {

    /** Asunto fijo de los correos. */
    static final String SUBJECT = "UrbanPulse: novedades en tu incidencia";

    private static final Logger log = LoggerFactory.getLogger(EmailNotificationListener.class);

    private final NotificationRepository notificationRepository;
    private final UserDirectory userDirectory;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final String from;

    /** El JavaMailSender es opcional: sin servidor de correo configurado, los envíos quedan en FAILED. */
    EmailNotificationListener(NotificationRepository notificationRepository, UserDirectory userDirectory,
                              ObjectProvider<JavaMailSender> mailSender,
                              @Value("${urbanpulse.mail.from}") String from) {
        this.notificationRepository = notificationRepository;
        this.userDirectory = userDirectory;
        this.mailSender = mailSender;
        this.from = from;
    }

    /**
     * Envía el correo de una notificación pendiente y deja la entrega en SENT o FAILED. Un evento repetido no la
     * reenvía (criterios 4 y 6).
     */
    @ApplicationModuleListener
    void on(NotificationCreated event) {

        Optional<Notification> found = notificationRepository.findById(event.notificationId());
        if (found.isEmpty() || found.get().getEmailStatus() != EmailStatus.PENDING) {
            // Ya enviada o fallida: un evento repetido no la vuelve a intentar (criterios 4 y 6)
            return;
        }
        Notification notification = found.get();
        Optional<String> address = userDirectory.emailOf(notification.getRecipientId());
        if (address.isEmpty()) {
            notification.markEmailFailed();
            log.warn("Correo de la notificacion {}: el destinatario no tiene correo", notification.getId());
            return;
        }
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) {
            notification.markEmailFailed();
            log.warn("Correo de la notificacion {}: el correo no esta configurado (SPRING_MAIL_HOST)",
                    notification.getId());
            return;
        }
        send(notification, sender, address.get());
    }

    /** Envía el correo y deja la entrega en SENT, o en FAILED si el envío falla, sin reintentar (decisión 4). */
    private void send(Notification notification, JavaMailSender sender, String address) {

        try {
            sender.send(mailMessage(address, notification.getMessage()));
            notification.markEmailSent();
            log.info("Correo de la notificacion {} enviado", notification.getId());
        } catch (RuntimeException e) {
            notification.markEmailFailed();
            log.warn("Correo de la notificacion {} no enviado ({})", notification.getId(),
                    e.getClass().getSimpleName());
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

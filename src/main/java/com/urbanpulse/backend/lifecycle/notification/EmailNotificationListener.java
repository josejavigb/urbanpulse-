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
 * Envia por correo las notificaciones cuyo destinatario lo ha pedido (spec lifecycle/005, ADR-0013). Va despues del
 * commit de la notificacion, en otro hilo y en su propia transaccion: un fallo de envio no revierte ni la accion ni el
 * aviso en la app. Un solo intento: solo actua sobre una notificacion en PENDING y la deja en SENT o FAILED, sin
 * relanzar nada; si el fallo saliera de aqui, el registro de eventos lo reenviaria al arrancar y seria un segundo
 * intento. No usa CurrentUserService: la direccion sale de UserDirectory. Los logs llevan el id de la notificacion,
 * nunca la direccion ni el mensaje de la excepcion, que puede llevarla.
 */
@Component
class EmailNotificationListener {

    static final String SUBJECT = "UrbanPulse: novedades en tu incidencia";

    private static final Logger log = LoggerFactory.getLogger(EmailNotificationListener.class);

    private final NotificationRepository notificationRepository;
    private final UserDirectory userDirectory;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final String from;

    // Spring Boot solo crea JavaMailSender con spring.mail.host: sin SMTP configurado la aplicacion arranca igual
    EmailNotificationListener(NotificationRepository notificationRepository, UserDirectory userDirectory,
                              ObjectProvider<JavaMailSender> mailSender,
                              @Value("${urbanpulse.mail.from}") String from) {
        this.notificationRepository = notificationRepository;
        this.userDirectory = userDirectory;
        this.mailSender = mailSender;
        this.from = from;
    }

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

    // Texto plano, con el mismo mensaje de la notificacion (decision 5)
    private SimpleMailMessage mailMessage(String to, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(SUBJECT);
        message.setText(text);
        return message;
    }
}

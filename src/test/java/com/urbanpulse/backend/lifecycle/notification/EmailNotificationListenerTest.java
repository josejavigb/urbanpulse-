package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.lifecycle.domain.EmailStatus;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import org.eclipse.angus.mail.util.MailConnectException;
import org.eclipse.angus.mail.util.SocketConnectException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Envío del correo de una notificación (spec lifecycle/005, criterios 1, 3, 4 y 6; spec lifecycle/008, criterios 5 a
 * 8). JavaMailSender y UserDirectory están simulados; el envío de verdad se prueba con Mailpit en local. La reserva
 * (claimEmail) y el resultado se simulan como en la base: solo reserva una entrega en PENDING y solo guarda el
 * resultado si sigue en SENDING.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class EmailNotificationListenerTest {

    private static final String FROM = "no-reply@urbanpulse.dev";
    private static final String ADDRESS = "ciudadano@urbanpulse.dev";
    private static final String MESSAGE = "Tu incidencia «Farola apagada» está validada.";
    private static final int MAX_ATTEMPTS = 3;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private UserDirectory userDirectory;

    @Mock
    private ObjectProvider<JavaMailSender> mailSenderProvider;

    @Mock
    private JavaMailSender mailSender;

    @Test
    void on_pendingWithEmail_sendsPlainTextMessageAndMarksSent() {
        // given (criterio 1)
        Notification notification = pending();
        givenStored(notification);
        when(userDirectory.emailOf(8L)).thenReturn(Optional.of(ADDRESS));
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);

        // when
        listener().on(new NotificationCreated(55L));

        // then
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        SimpleMailMessage sent = captor.getValue();
        assertThat(sent.getFrom()).isEqualTo(FROM);
        assertThat(sent.getTo()).containsExactly(ADDRESS);
        assertThat(sent.getSubject()).isEqualTo("UrbanPulse: novedades en tu incidencia");
        assertThat(sent.getText()).isEqualTo(MESSAGE);
        assertThat(notification.getEmailStatus()).isEqualTo(EmailStatus.SENT);
    }

    @Test
    void on_whenSendingFails_marksFailedWithoutRethrowing() {
        // given (criterio 3): si la excepción saliera, la publicación se reenviaría y sería un segundo intento
        Notification notification = pending();
        givenStored(notification);
        when(userDirectory.emailOf(8L)).thenReturn(Optional.of(ADDRESS));
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        doThrow(new MailSendException("SMTP caído")).when(mailSender).send(any(SimpleMailMessage.class));

        // when / then
        assertThatNoException().isThrownBy(() -> listener().on(new NotificationCreated(55L)));
        assertThat(notification.getEmailStatus()).isEqualTo(EmailStatus.FAILED);
    }

    @Test
    void on_withoutEmailInIdentity_marksFailedWithoutSending() {
        // given (spec, "Validación"): identity no da correo para el destinatario
        Notification notification = pending();
        givenStored(notification);
        when(userDirectory.emailOf(8L)).thenReturn(Optional.empty());

        // when
        listener().on(new NotificationCreated(55L));

        // then
        assertThat(notification.getEmailStatus()).isEqualTo(EmailStatus.FAILED);
        verifyNoInteractions(mailSenderProvider, mailSender);
    }

    @Test
    void on_withoutMailSenderConfigured_marksFailed() {
        // given: sin SPRING_MAIL_HOST no hay JavaMailSender, y la aplicación arranca igual
        Notification notification = pending();
        givenStored(notification);
        when(userDirectory.emailOf(8L)).thenReturn(Optional.of(ADDRESS));
        when(mailSenderProvider.getIfAvailable()).thenReturn(null);

        // when
        listener().on(new NotificationCreated(55L));

        // then
        assertThat(notification.getEmailStatus()).isEqualTo(EmailStatus.FAILED);
    }

    @ParameterizedTest
    @EnumSource(value = EmailStatus.class, names = {"SENDING", "SENT", "FAILED"})
    @NullSource
    void on_notPending_doesNothing(EmailStatus status) {
        // given (spec 005, criterios 4 y 6; spec 008, criterio 8): reservada por otro proceso (o por uno que cayó
        // durante el envío), ya enviada, ya fallida o sin correo pedido; un evento repetido no la reintenta
        Notification notification = withStatus(status);
        givenStored(notification);

        // when
        listener().on(new NotificationCreated(55L));

        // then
        assertThat(notification.getEmailStatus()).isEqualTo(status);
        verifyNoInteractions(userDirectory, mailSenderProvider, mailSender);
    }

    @Test
    void on_missingNotification_doesNothing() {
        // given: no hay fila que reservar
        when(notificationRepository.claimEmail(55L)).thenReturn(0);

        // when
        listener().on(new NotificationCreated(55L));

        // then
        verifyNoInteractions(userDirectory, mailSenderProvider, mailSender);
    }

    @Test
    void on_logs_carryTheNotificationIdButNeverTheAddress(CapturedOutput output) {
        // given (ADR-0013): la excepción lleva la dirección en su mensaje, y no debe acabar en el log
        Notification sentOne = pending();
        Notification failedOne = pending();
        ReflectionTestUtils.setField(failedOne, "id", 56L);
        givenStored(sentOne);
        givenStored(failedOne);
        when(userDirectory.emailOf(8L)).thenReturn(Optional.of(ADDRESS));
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);

        // when
        listener().on(new NotificationCreated(55L));
        doThrow(new MailSendException("No se pudo enviar a " + ADDRESS)).when(mailSender)
                .send(any(SimpleMailMessage.class));
        listener().on(new NotificationCreated(56L));

        // then
        assertThat(output).contains("notificacion 55 enviado").contains("notificacion 56 no enviado")
                .doesNotContain(ADDRESS);
    }

    @Test
    void on_claimsTheDeliveryBeforeSending() {
        // given (spec 008, decisión 3): la reserva se confirma antes del primer intento
        Notification notification = pending();
        givenStored(notification);
        when(userDirectory.emailOf(8L)).thenReturn(Optional.of(ADDRESS));
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);

        // when
        listener().on(new NotificationCreated(55L));

        // then
        var order = inOrder(notificationRepository, mailSender);
        order.verify(notificationRepository).claimEmail(55L);
        order.verify(mailSender).send(any(SimpleMailMessage.class));
    }

    @ParameterizedTest
    @EnumSource(ConnectionFailure.class)
    void on_connectionRefusedThenAccepted_sendsOnceAndMarksSent(ConnectionFailure failure) {
        // given (spec 008, criterio 5): el servidor rechaza la conexión dos veces y la acepta en el tercer intento
        Notification notification = pending();
        givenStored(notification);
        when(userDirectory.emailOf(8L)).thenReturn(Optional.of(ADDRESS));
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        doThrow(failure.exception()).doThrow(failure.exception()).doNothing()
                .when(mailSender).send(any(SimpleMailMessage.class));

        // when
        listener().on(new NotificationCreated(55L));

        // then
        verify(mailSender, times(3)).send(any(SimpleMailMessage.class));
        assertThat(notification.getEmailStatus()).isEqualTo(EmailStatus.SENT);
    }

    @Test
    void on_connectionFailsEveryAttempt_marksFailedAfterMaxAttempts() {
        // given (spec 008, criterio 6)
        Notification notification = pending();
        givenStored(notification);
        when(userDirectory.emailOf(8L)).thenReturn(Optional.of(ADDRESS));
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        doThrow(ConnectionFailure.REFUSED.exception()).when(mailSender).send(any(SimpleMailMessage.class));

        // when / then
        assertThatNoException().isThrownBy(() -> listener().on(new NotificationCreated(55L)));
        verify(mailSender, times(MAX_ATTEMPTS)).send(any(SimpleMailMessage.class));
        assertThat(notification.getEmailStatus()).isEqualTo(EmailStatus.FAILED);
    }

    @Test
    void on_failureThatIsNotAConnection_isNotRetried() {
        // given (spec 008, criterio 7): un timeout de lectura tras conectar; el servidor pudo recibir el mensaje
        Notification notification = pending();
        givenStored(notification);
        when(userDirectory.emailOf(8L)).thenReturn(Optional.of(ADDRESS));
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        doThrow(new MailSendException("Fallo al enviar", new SocketTimeoutException("Read timed out")))
                .when(mailSender).send(any(SimpleMailMessage.class));

        // when
        listener().on(new NotificationCreated(55L));

        // then
        verify(mailSender, times(1)).send(any(SimpleMailMessage.class));
        assertThat(notification.getEmailStatus()).isEqualTo(EmailStatus.FAILED);
    }

    private EmailNotificationListener listener() {
        return new EmailNotificationListener(notificationRepository, userDirectory, mailSenderProvider,
                mock(PlatformTransactionManager.class), FROM, MAX_ATTEMPTS, Duration.ZERO);
    }

    // Reserva y resultado como la base: la reserva pasa de PENDING a SENDING, y el resultado solo se guarda si sigue
    // en SENDING
    private void givenStored(Notification notification) {
        Long id = notification.getId();
        lenient().when(notificationRepository.findById(id)).thenReturn(Optional.of(notification));
        when(notificationRepository.claimEmail(id))
                .thenAnswer(invocation -> decideIf(notification, EmailStatus.PENDING, EmailStatus.SENDING));
        lenient().when(notificationRepository.markSendingEmailSent(id))
                .thenAnswer(invocation -> decideIf(notification, EmailStatus.SENDING, EmailStatus.SENT));
        lenient().when(notificationRepository.failSendingEmail(id))
                .thenAnswer(invocation -> decideIf(notification, EmailStatus.SENDING, EmailStatus.FAILED));
    }

    // Como un update ... where email_status = from: devuelve las filas cambiadas
    private static int decideIf(Notification notification, EmailStatus from, EmailStatus to) {
        if (notification.getEmailStatus() != from) {
            return 0;
        }
        ReflectionTestUtils.setField(notification, "emailStatus", to);
        return 1;
    }

    private static Notification pending() {
        return withStatus(EmailStatus.PENDING);
    }

    // La notificación 55 del ciudadano 8, con la entrega en el estado pedido (null: sin correo pedido)
    private static Notification withStatus(EmailStatus status) {
        Notification notification = Notification.create(8L, 42L, MESSAGE, "IncidentStatusChanged:42:VALIDATED:x",
                Instant.parse("2026-10-30T10:00:00Z"));
        ReflectionTestUtils.setField(notification, "id", 55L);
        if (status != null) {
            notification.requestEmail();
            if (status == EmailStatus.SENDING) {
                ReflectionTestUtils.setField(notification, "emailStatus", EmailStatus.SENDING);
            } else if (status == EmailStatus.SENT) {
                notification.markEmailSent();
            } else if (status == EmailStatus.FAILED) {
                notification.markEmailFailed();
            }
        }
        return notification;
    }

    /** Fallos de conexión que se reintentan: el de Angus Mail y un ConnectException envuelto. */
    enum ConnectionFailure {
        ANGUS {
            @Override
            RuntimeException exception() {
                return new MailSendException("Mail server connection failed", new MailConnectException(
                        new SocketConnectException("Connection refused", new ConnectException(), "smtp", 25, 5000)));
            }
        },
        REFUSED {
            @Override
            RuntimeException exception() {
                return new MailSendException("Mail server connection failed", new ConnectException("Connection refused"));
            }
        };

        abstract RuntimeException exception();
    }
}

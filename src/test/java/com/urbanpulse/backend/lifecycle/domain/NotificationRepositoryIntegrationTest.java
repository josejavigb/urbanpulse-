package com.urbanpulse.backend.lifecycle.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Notificaciones contra PostgreSQL real (spec lifecycle/003): inserción idempotente (decisión 6, criterio 5) y
 * listado por destinatario (criterio 6). insertIfAbsent modifica datos, así que va dentro de una transacción, como
 * en identity.audit.AuditLogListenerIntegrationTest.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NotificationRepositoryIntegrationTest {

    // Sin FK, los ids no tienen que existir: cada test usa un destinatario propio para no ver filas de otros
    private static final AtomicLong NEXT_RECIPIENT = new AtomicLong(80_000);

    @Autowired
    private NotificationRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void insertIfAbsent_sameKeyAndRecipientTwice_insertsOnceWithoutFailing() {
        // given
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // when: el mismo evento entregado dos veces
        Integer first = transaction.execute(status -> repository.insertIfAbsent(notification(recipient, "CommentAdded:1")));
        Integer second = transaction.execute(status -> repository.insertIfAbsent(notification(recipient, "CommentAdded:1")));

        // then
        assertThat(first).isEqualTo(1);
        assertThat(second).isZero();
        assertThat(countFor(recipient)).isEqualTo(1);
    }

    @Test
    void insertIfAbsent_sameKeyForAnotherRecipient_insertsBoth() {
        // given
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        long other = NEXT_RECIPIENT.incrementAndGet();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // when
        transaction.execute(status -> repository.insertIfAbsent(notification(recipient, "CommentAdded:2")));
        transaction.execute(status -> repository.insertIfAbsent(notification(other, "CommentAdded:2")));

        // then
        assertThat(countFor(recipient)).isEqualTo(1);
        assertThat(countFor(other)).isEqualTo(1);
    }

    @Test
    void insertIfAbsent_newRow_startsUnreadWithAllFields() {
        // given
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // when
        transaction.execute(status -> repository.insertIfAbsent(Notification.create(recipient, 42L, "Mensaje",
                "CommentAdded:3", Instant.parse("2026-10-29T10:00:00Z"))));

        // then
        List<Notification> page = repository.findByRecipientIdOrderByCreatedAtDescIdDesc(recipient, Limit.of(1));
        assertThat(page).singleElement().satisfies(notification -> {
            assertThat(notification.getIncidentId()).isEqualTo(42L);
            assertThat(notification.getMessage()).isEqualTo("Mensaje");
            assertThat(notification.getEventKey()).isEqualTo("CommentAdded:3");
            assertThat(notification.isRead()).isFalse();
            assertThat(notification.getCreatedAt()).isEqualTo(Instant.parse("2026-10-29T10:00:00Z"));
        });
    }

    @Test
    void findFirstPageAndAfter_withSeveralNotifications_returnNewestFirst() {
        // given (criterio 6)
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        Notification first = save(recipient, "k1", "2026-10-29T10:00:00Z");
        Notification second = save(recipient, "k2", "2026-10-29T11:00:00Z");
        Notification third = save(recipient, "k3", "2026-10-29T12:00:00Z");
        save(NEXT_RECIPIENT.incrementAndGet(), "k4", "2026-10-29T13:00:00Z");

        // when
        List<Notification> page = repository.findByRecipientIdOrderByCreatedAtDescIdDesc(recipient, Limit.of(2));
        Notification last = page.get(1);
        List<Notification> next = repository.findByRecipientIdAfter(recipient, last.getCreatedAt(), last.getId(),
                Limit.of(2));

        // then
        assertThat(page).extracting(Notification::getId).containsExactly(third.getId(), second.getId());
        assertThat(next).extracting(Notification::getId).containsExactly(first.getId());
    }

    @Test
    void findFirstPageAndAfter_withSameCreatedAt_breakTiesById() {
        // given
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        Notification older = save(recipient, "k1", "2026-10-29T10:00:00Z");
        Notification newer = save(recipient, "k2", "2026-10-29T10:00:00Z");

        // when
        List<Notification> page = repository.findByRecipientIdOrderByCreatedAtDescIdDesc(recipient, Limit.of(1));
        List<Notification> next = repository.findByRecipientIdAfter(recipient, newer.getCreatedAt(), newer.getId(),
                Limit.of(1));

        // then
        assertThat(page).extracting(Notification::getId).containsExactly(newer.getId());
        assertThat(next).extracting(Notification::getId).containsExactly(older.getId());
    }

    @Test
    void findInRange_includesFromExcludesToAndKeepsTheOrderAndTheRecipient() {
        // given (spec lifecycle/019, criterios 1 y 6): el rango [from, to) de un día
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        save(recipient, "before", "2026-12-05T22:59:59Z");
        Notification atFrom = save(recipient, "atFrom", "2026-12-05T23:00:00Z");
        Notification inside = save(recipient, "inside", "2026-12-06T12:00:00Z");
        save(recipient, "atTo", "2026-12-06T23:00:00Z");
        save(NEXT_RECIPIENT.incrementAndGet(), "other", "2026-12-06T12:00:00Z");
        Instant from = Instant.parse("2026-12-05T23:00:00Z");
        Instant to = Instant.parse("2026-12-06T23:00:00Z");

        // when
        List<Notification> page = repository.findByRecipientIdInRange(recipient, from, to, Limit.of(10));

        // then
        assertThat(page).extracting(Notification::getId).containsExactly(inside.getId(), atFrom.getId());
    }

    @Test
    void findInRangeAfter_pagesWithinTheRangeAndBreaksTiesById() {
        // given (spec lifecycle/019, criterios 4 y 5)
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        save(recipient, "outside", "2026-12-01T10:00:00Z");
        Notification older = save(recipient, "k1", "2026-12-06T10:00:00Z");
        Notification tieOlder = save(recipient, "k2", "2026-12-06T11:00:00Z");
        Notification tieNewer = save(recipient, "k3", "2026-12-06T11:00:00Z");
        Instant from = Instant.parse("2026-12-05T23:00:00Z");
        Instant to = Instant.parse("2026-12-06T23:00:00Z");

        // when
        List<Notification> first = repository.findByRecipientIdInRange(recipient, from, to, Limit.of(1));
        List<Notification> second = repository.findByRecipientIdInRangeAfter(recipient, from, to,
                tieNewer.getCreatedAt(), tieNewer.getId(), Limit.of(1));
        List<Notification> third = repository.findByRecipientIdInRangeAfter(recipient, from, to,
                tieOlder.getCreatedAt(), tieOlder.getId(), Limit.of(5));

        // then
        assertThat(first).extracting(Notification::getId).containsExactly(tieNewer.getId());
        assertThat(second).extracting(Notification::getId).containsExactly(tieOlder.getId());
        assertThat(third).extracting(Notification::getId).containsExactly(older.getId());
    }

    @Test
    void findByIdAndRecipientId_onlyFindsOwnNotification() {
        // given (criterio 7: la de otra persona no se encuentra)
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        Notification saved = save(recipient, "k1", "2026-10-29T10:00:00Z");

        // when / then
        assertThat(repository.findByIdAndRecipientId(saved.getId(), recipient)).isPresent();
        assertThat(repository.findByIdAndRecipientId(saved.getId(), NEXT_RECIPIENT.incrementAndGet())).isEmpty();
    }

    @Test
    void insertIfAbsent_withEmailRequested_storesPendingStatus() {
        // given (spec lifecycle/005, decisión 3)
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        Notification notification = notification(recipient, "CommentAdded:email");
        notification.requestEmail();

        // when
        new TransactionTemplate(transactionManager).execute(status -> repository.insertIfAbsent(notification));

        // then
        assertThat(emailStatusOf(recipient)).isEqualTo("PENDING");
    }

    @Test
    void insertIfAbsent_withoutEmailRequested_storesNullStatus() {
        // given (criterio 2)
        long recipient = NEXT_RECIPIENT.incrementAndGet();

        // when
        new TransactionTemplate(transactionManager)
                .execute(status -> repository.insertIfAbsent(notification(recipient, "CommentAdded:no-email")));

        // then
        assertThat(emailStatusOf(recipient)).isNull();
    }

    @Test
    void findByEventKeyAndRecipientId_returnsTheInsertedNotification() {
        // given (spec lifecycle/005, decisión 1 del plan): insertIfAbsent no devuelve el id
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        long other = NEXT_RECIPIENT.incrementAndGet();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.execute(status -> repository.insertIfAbsent(notification(recipient, "CommentAdded:find")));
        transaction.execute(status -> repository.insertIfAbsent(notification(other, "CommentAdded:find")));

        // when
        var found = repository.findByEventKeyAndRecipientId("CommentAdded:find", recipient);

        // then
        assertThat(found).hasValueSatisfying(n -> {
            assertThat(n.getRecipientId()).isEqualTo(recipient);
            assertThat(n.getId()).isEqualTo(jdbc.queryForObject(
                    "select id from notifications where recipient_id = ?", Long.class, recipient));
        });
        assertThat(repository.findByEventKeyAndRecipientId("CommentAdded:otra", recipient)).isEmpty();
    }

    @Test
    void countByRecipientIdAndReadFalse_countsOnlyOwnUnread() {
        // given (spec lifecycle/009, criterio 1): 3 sin leer y 2 leídos, y uno sin leer de otro usuario
        long recipient = NEXT_RECIPIENT.incrementAndGet();
        save(recipient, "k1", "2026-10-29T10:00:00Z");
        save(recipient, "k2", "2026-10-29T11:00:00Z");
        save(recipient, "k3", "2026-10-29T12:00:00Z");
        saveRead(recipient, "k4", "2026-10-29T13:00:00Z");
        saveRead(recipient, "k5", "2026-10-29T14:00:00Z");
        save(NEXT_RECIPIENT.incrementAndGet(), "k6", "2026-10-29T15:00:00Z");

        // when / then
        assertThat(repository.countByRecipientIdAndReadFalse(recipient)).isEqualTo(3);
    }

    @Test
    void countByRecipientIdAndReadFalse_withoutUnread_returnsZero() {
        // given (criterio 2): uno sin avisos y otro con todos leídos
        long withoutNotifications = NEXT_RECIPIENT.incrementAndGet();
        long allRead = NEXT_RECIPIENT.incrementAndGet();
        saveRead(allRead, "k1", "2026-10-29T10:00:00Z");

        // when / then
        assertThat(repository.countByRecipientIdAndReadFalse(withoutNotifications)).isZero();
        assertThat(repository.countByRecipientIdAndReadFalse(allRead)).isZero();
    }

    private Notification saveRead(long recipient, String eventKey, String createdAt) {
        Notification notification = Notification.create(recipient, 42L, "Mensaje", eventKey, Instant.parse(createdAt));
        notification.markRead();
        return repository.save(notification);
    }

    private Notification save(long recipient, String eventKey, String createdAt) {
        return repository.save(Notification.create(recipient, 42L, "Mensaje", eventKey, Instant.parse(createdAt)));
    }

    private static Notification notification(long recipient, String eventKey) {
        return Notification.create(recipient, 42L, "Mensaje", eventKey, Instant.parse("2026-10-29T10:00:00Z"));
    }

    private String emailStatusOf(long recipient) {
        return jdbc.queryForObject("select email_status from notifications where recipient_id = ?", String.class,
                recipient);
    }

    private int countFor(long recipient) {
        return jdbc.queryForObject("select count(*) from notifications where recipient_id = ?", Integer.class,
                recipient);
    }
}

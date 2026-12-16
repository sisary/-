package edu.campus;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
public class StudentNotifications {
    public record Message(long id, long activityId, String activityTitle, String kind, String title,
                          String message, LocalDateTime createdAt, LocalDateTime readAt) {}
    public record Inbox(List<Message> messages, int unread, Long nextBefore) {}
    record Changed(List<Long> recipients) {}

    private static final int PAGE_SIZE = 30;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final Map<Long, CopyOnWriteArraySet<SseEmitter>> streams = new ConcurrentHashMap<>();

    public StudentNotifications(JdbcTemplate jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    void notifyStudents(List<Long> recipients, long activity, String kind, String title, String message) {
        if (recipients.isEmpty()) return;
        var now = ActivityService.now();
        jdbc.batchUpdate("""
                INSERT INTO student_notifications(recipient_id,activity_id,kind,title,message,created_at)
                VALUES (?,?,?,?,?,?)
                """, recipients.stream().map(recipient ->
                new Object[]{recipient, activity, kind, title, message, now}).toList());
        events.publishEvent(new Changed(List.copyOf(recipients)));
    }

    public Inbox inbox(long student, Long before) {
        var messages = jdbc.query("""
                SELECT n.*, a.title AS activity_title FROM student_notifications n
                JOIN activities a ON a.id=n.activity_id
                WHERE n.recipient_id=? AND n.id<? ORDER BY n.id DESC LIMIT 31
                """, (row, index) -> new Message(row.getLong("id"), row.getLong("activity_id"),
                row.getString("activity_title"), row.getString("kind"), row.getString("title"),
                row.getString("message"), row.getTimestamp("created_at").toLocalDateTime(),
                row.getObject("read_at", LocalDateTime.class)), student, before == null ? Long.MAX_VALUE : before);
        int unread = jdbc.queryForObject(
                "SELECT COUNT(*) FROM student_notifications WHERE recipient_id=? AND read_at IS NULL",
                Integer.class, student);
        Long next = messages.size() > PAGE_SIZE ? messages.get(PAGE_SIZE - 1).id() : null;
        return new Inbox(List.copyOf(messages.subList(0, Math.min(PAGE_SIZE, messages.size()))), unread, next);
    }

    public void read(long student, long id) {
        jdbc.update("UPDATE student_notifications SET read_at=? WHERE recipient_id=? AND id=? AND read_at IS NULL",
                ActivityService.now(), student, id);
    }

    public void readAll(long student) {
        jdbc.update("UPDATE student_notifications SET read_at=? WHERE recipient_id=? AND read_at IS NULL",
                ActivityService.now(), student);
    }

    public SseEmitter stream(long student) {
        var emitter = new SseEmitter(75_000L);
        emitter.onCompletion(() -> forget(student, emitter));
        emitter.onTimeout(() -> forget(student, emitter));
        emitter.onError(error -> forget(student, emitter));
        streams.compute(student, (key, listeners) -> {
            var current = listeners == null ? new CopyOnWriteArraySet<SseEmitter>() : listeners;
            current.add(emitter);
            return current;
        });
        signal(student, emitter);
        return emitter;
    }

    @TransactionalEventListener
    public void afterCommit(Changed event) {
        for (long student : new HashSet<>(event.recipients())) {
            var listeners = streams.get(student);
            if (listeners != null) listeners.forEach(emitter -> signal(student, emitter));
        }
    }

    private void signal(long student, SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().name("changed").data(1));
        } catch (IOException | IllegalStateException error) {
            forget(student, emitter);
            emitter.complete();
        }
    }

    private void forget(long student, SseEmitter emitter) {
        streams.computeIfPresent(student, (key, listeners) -> {
            listeners.remove(emitter);
            return listeners.isEmpty() ? null : listeners;
        });
    }
}

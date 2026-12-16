package edu.campus;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ActivityService {
    public record Activity(long id, long ownerId, String title, String description, String location,
                           int capacity, LocalDateTime deadline, LocalDateTime startsAt, boolean published) {}
    public record Draft(String title, String description, String location, int capacity,
                        LocalDateTime deadline, LocalDateTime startsAt, boolean published) {}
    public record Entry(long id, String name, String status, LocalDateTime signedAt, String username, boolean removed) {}
    public record Listing(Activity activity, int remaining, String status, boolean open,
                          Integer queuePosition, LocalDateTime signedAt, boolean removed) {}
    public record Managed(Activity activity, int confirmed, int waiting, int signed) {}
    public record Winner(String name, String username, String drawId, LocalDateTime drawnAt) {}
    public record Lottery(int eligible, List<Winner> winners) {}
    private record RemovalTarget(long student, String status) {}

    private final JdbcTemplate jdbc;
    private final StudentNotifications notifications;
    private final SecureRandom random = new SecureRandom();

    public ActivityService(JdbcTemplate jdbc, StudentNotifications notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications;
    }

    static LocalDateTime now() { return LocalDateTime.now(ZoneId.of("Asia/Shanghai")); }

    List<Activity> activities(String filter, Object... args) {
        return jdbc.query("SELECT * FROM activities " + filter, (row, index) -> readActivity(row), args);
    }

    private Activity readActivity(ResultSet row) throws SQLException {
        return new Activity(
                row.getLong("id"), row.getLong("owner_id"), row.getString("title"), row.getString("description"),
                row.getString("location"), row.getInt("capacity"), row.getTimestamp("deadline").toLocalDateTime(),
                row.getTimestamp("starts_at").toLocalDateTime(), row.getBoolean("published"));
    }

    public List<Managed> overview(long owner) {
        return jdbc.query("""
                SELECT a.*, COALESCE(s.confirmed,0) AS confirmed,
                    COALESCE(s.waiting,0) AS waiting, COALESCE(s.signed,0) AS signed_count
                FROM activities a
                LEFT JOIN (
                    SELECT activity_id, SUM(CASE WHEN status='CONFIRMED' THEN 1 ELSE 0 END) AS confirmed,
                        SUM(CASE WHEN status='WAITLISTED' THEN 1 ELSE 0 END) AS waiting,
                        SUM(CASE WHEN status='CONFIRMED' AND signed_at IS NOT NULL THEN 1 ELSE 0 END) AS signed
                    FROM registrations GROUP BY activity_id
                ) s ON s.activity_id=a.id
                WHERE a.owner_id=? ORDER BY a.starts_at
                """, (row, index) -> new Managed(readActivity(row), row.getInt("confirmed"),
                row.getInt("waiting"), row.getInt("signed_count")), owner);
    }

    private Activity find(long id, boolean lock) {
        return activities(lock ? "WHERE id=? FOR UPDATE" : "WHERE id=?", id).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "活动不存在"));
    }

    private Activity owned(long id, long organizer, boolean lock) {
        Activity activity = find(id, lock);
        if (activity.ownerId() != organizer) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只能管理自己创建的活动");
        }
        return activity;
    }

    private void validate(Draft draft) {
        if (invalid(draft.title(), 100) || invalid(draft.description(), 2000) || invalid(draft.location(), 150)
                || draft.capacity() < 1 || draft.capacity() > 10000 || draft.deadline() == null
                || draft.startsAt() == null || !draft.deadline().isBefore(draft.startsAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写完整信息，名额为 1–10000，报名截止须早于活动开始");
        }
    }

    private boolean invalid(String value, int length) {
        return value == null || value.isBlank() || value.length() > length;
    }

    @Transactional
    public void create(long owner, Draft draft) {
        validate(draft);
        jdbc.update("INSERT INTO activities(owner_id,title,description,location,capacity,deadline,starts_at,published) VALUES (?,?,?,?,?,?,?,?)",
                owner, draft.title().trim(), draft.description().trim(), draft.location().trim(), draft.capacity(),
                draft.deadline(), draft.startsAt(), draft.published());
    }

    @Transactional
    public void edit(long id, long owner, Draft draft) {
        Activity previous = owned(id, owner, true);
        validate(draft);
        int total = jdbc.queryForObject("SELECT COUNT(*) FROM registrations WHERE activity_id=?", Integer.class, id);
        if (total > 0 && (draft.capacity() != previous.capacity() || !draft.published()
                || !draft.deadline().equals(previous.deadline()))) {
            throw conflict("有报名记录后，名额、报名截止时间和发布状态已锁定");
        }
        jdbc.update("UPDATE activities SET title=?,description=?,location=?,capacity=?,deadline=?,starts_at=?,published=? WHERE id=?",
                draft.title().trim(), draft.description().trim(), draft.location().trim(), draft.capacity(),
                draft.deadline(), draft.startsAt(), draft.published(), id);
    }

    private int confirmed(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM registrations WHERE activity_id=? AND status='CONFIRMED'", Integer.class, id);
    }

    private String status(long id, long student) {
        return jdbc.query("SELECT status FROM registrations WHERE activity_id=? AND student_id=?",
                (row, index) -> row.getString(1), id, student).stream().findFirst().orElse(null);
    }

    Listing listing(Activity activity, long student) {
        return jdbc.queryForObject("""
                SELECT me.status, CASE WHEN me.status='CONFIRMED' THEN me.signed_at END AS signed_at,
                    EXISTS (SELECT 1 FROM student_notifications n WHERE n.activity_id=a.id
                    AND n.recipient_id=me.student_id AND n.kind='REMOVAL') AS removed,
                    (SELECT COUNT(*) FROM registrations r WHERE r.activity_id=a.id AND r.status='CONFIRMED') AS confirmed,
                    CASE WHEN me.status='WAITLISTED' THEN (
                        SELECT COUNT(*) FROM registrations r WHERE r.activity_id=a.id
                        AND r.status='WAITLISTED' AND r.queue_no<=me.queue_no
                    ) ELSE NULL END AS queue_position
                FROM activities a LEFT JOIN registrations me ON me.activity_id=a.id AND me.student_id=?
                WHERE a.id=?
                """, (row, index) -> {
                    Number position = (Number) row.getObject("queue_position");
                    var signed = row.getTimestamp("signed_at");
                    return new Listing(activity, Math.max(activity.capacity() - row.getInt("confirmed"), 0),
                            row.getString("status"), now().isBefore(activity.deadline()),
                            position == null ? null : position.intValue(), signed == null ? null : signed.toLocalDateTime(),
                            row.getBoolean("removed"));
                }, student, activity.id());
    }

    public Listing detail(long id, long student) {
        Activity activity = find(id, false);
        if (!activity.published()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "活动尚未发布");
        return listing(activity, student);
    }

    public List<Listing> mine(long student) {
        return activities("WHERE id IN (SELECT activity_id FROM registrations WHERE student_id=?) ORDER BY starts_at", student)
                .stream().map(activity -> listing(activity, student)).toList();
    }

    public List<Entry> roster(long id, long owner) {
        owned(id, owner, false);
        return jdbc.query("""
                SELECT r.id, u.display_name, r.status,
                    CASE WHEN r.status='CONFIRMED' THEN r.signed_at END AS signed_at, u.username,
                    EXISTS (SELECT 1 FROM student_notifications n WHERE n.activity_id=r.activity_id
                    AND n.recipient_id=r.student_id AND n.kind='REMOVAL') AS removed
                FROM registrations r
                JOIN users u ON u.id=r.student_id WHERE r.activity_id=? ORDER BY r.queue_no
                """, (row, index) -> new Entry(row.getLong(1), row.getString(2), row.getString(3),
                row.getObject(4, LocalDateTime.class), row.getString(5), row.getBoolean(6)), id);
    }

    @Transactional
    public void sign(long id, long entry, long owner) {
        owned(id, owner, true);
        int changed = jdbc.update("""
                UPDATE registrations SET signed_at=COALESCE(signed_at, ?) WHERE activity_id=? AND id=? AND status='CONFIRMED'
                """, now(), id, entry);
        if (changed == 0) throw conflict("只有已报名的学生可以签到");
    }

    private Activity lockOpen(long id) {
        Activity activity = find(id, true);
        if (!activity.published() || !now().isBefore(activity.deadline())) throw conflict("活动当前未开放报名");
        return activity;
    }

    @Transactional
    public void register(long id, long student) {
        Activity activity = lockOpen(id);
        String previous = status(id, student);
        if (previous != null && !previous.equals("CANCELLED")) throw conflict("你已有有效报名");
        if (previous != null && jdbc.queryForObject("""
                SELECT COUNT(*) FROM student_notifications WHERE activity_id=? AND recipient_id=? AND kind='REMOVAL'
                """, Integer.class, id, student) > 0) {
            throw conflict("你的报名已被负责人移除，请在通知中查看原因");
        }
        String next = confirmed(id) < activity.capacity() ? "CONFIRMED" : "WAITLISTED";
        long sequence = jdbc.queryForObject("SELECT COALESCE(MAX(queue_no),0)+1 FROM registrations WHERE activity_id=?",
                Long.class, id);
        if (previous == null) {
            jdbc.update("INSERT INTO registrations(activity_id,student_id,status,queue_no) VALUES (?,?,?,?)",
                    id, student, next, sequence);
        } else {
            jdbc.update("UPDATE registrations SET status=?,queue_no=?,signed_at=NULL WHERE activity_id=? AND student_id=?",
                    next, sequence, id, student);
        }
    }

    @Transactional
    public void cancel(long id, long student) {
        lockOpen(id);
        String previous = status(id, student);
        if (previous == null || previous.equals("CANCELLED")) throw conflict("当前没有有效报名");
        int changed = jdbc.update("UPDATE registrations SET status='CANCELLED' WHERE activity_id=? AND student_id=? AND signed_at IS NULL",
                id, student);
        if (changed == 0) throw conflict("已签到的报名不能取消");
        if (previous.equals("CONFIRMED")) promoteNext(id);
    }

    private void promoteNext(long activity) {
        jdbc.query("""
                SELECT student_id FROM registrations WHERE activity_id=? AND status='WAITLISTED'
                ORDER BY queue_no LIMIT 1
                """, (row, index) -> row.getLong(1), activity).stream().findFirst().ifPresent(student -> {
            jdbc.update("UPDATE registrations SET status='CONFIRMED' WHERE activity_id=? AND student_id=?", activity, student);
            notifications.notifyStudents(List.of(student), activity, "PROMOTION", "候补已递补",
                    "活动已有空余名额，你的报名已确认。请查看活动时间和地点。");
        });
    }

    @Transactional
    public void remove(long id, long entry, long owner, String reason) {
        if (invalid(reason, 500)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写移除理由，最多 500 字");
        }
        Activity activity = owned(id, owner, true);
        var target = jdbc.query("SELECT student_id,status FROM registrations WHERE activity_id=? AND id=?",
                (row, index) -> new RemovalTarget(row.getLong(1), row.getString(2)), id, entry)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "报名记录不存在"));
        if (target.status().equals("CANCELLED")) throw conflict("该报名已经取消");
        jdbc.update("UPDATE registrations SET status='CANCELLED' WHERE id=?", entry);
        notifications.notifyStudents(List.of(target.student()), id, "REMOVAL", "你的报名已被移除", reason.strip());
        if (target.status().equals("CONFIRMED") && now().isBefore(activity.deadline())) promoteNext(id);
    }

    @Transactional
    public int announce(long id, long owner, String title, String message, boolean includeWaitlisted) {
        if (invalid(title, 100) || invalid(message, 500)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写通知标题和正文，长度上限分别是 100 字和 500 字");
        }
        owned(id, owner, true);
        var recipients = jdbc.queryForList("""
                SELECT student_id FROM registrations WHERE activity_id=?
                AND (status='CONFIRMED' OR (status='WAITLISTED' AND ?=TRUE))
                """, Long.class, id, includeWaitlisted);
        if (recipients.isEmpty()) throw conflict("当前没有符合条件的收件人");
        notifications.notifyStudents(recipients, id, "ANNOUNCEMENT", title.strip(), message.strip());
        return recipients.size();
    }

    private List<Long> eligible(long activity) {
        return jdbc.queryForList("""
                SELECT r.student_id FROM registrations r
                WHERE r.activity_id=? AND r.status='CONFIRMED'
                AND NOT EXISTS (SELECT 1 FROM lottery_winners w WHERE w.activity_id=r.activity_id AND w.student_id=r.student_id)
                """, Long.class, activity);
    }

    public Lottery lottery(long id, long owner) {
        owned(id, owner, false);
        return new Lottery(eligible(id).size(), jdbc.query("""
                SELECT u.display_name,u.username,w.draw_id,w.drawn_at FROM lottery_winners w
                JOIN users u ON u.id=w.student_id WHERE w.activity_id=? ORDER BY w.id DESC
                """, (row, index) -> new Winner(row.getString(1), row.getString(2), row.getString(3),
                row.getObject(4, LocalDateTime.class)), id));
    }

    @Transactional
    public Lottery draw(long id, long owner, int count) {
        if (count < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "抽奖人数至少为 1");
        owned(id, owner, true);
        var candidates = new ArrayList<>(eligible(id));
        if (count > candidates.size()) throw conflict("抽奖人数超过当前可抽人数");
        Collections.shuffle(candidates, random);
        var winners = List.copyOf(candidates.subList(0, count));
        String drawId = UUID.randomUUID().toString();
        var time = now();
        jdbc.batchUpdate("INSERT INTO lottery_winners(activity_id,student_id,draw_id,drawn_at) VALUES (?,?,?,?)",
                winners.stream().map(student -> new Object[]{id, student, drawId, time}).toList());
        notifications.notifyStudents(winners, id, "LOTTERY", "你在活动抽奖中获奖",
                "你已被抽中，请联系活动负责人确认领奖方式。");
        return lottery(id, owner);
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}

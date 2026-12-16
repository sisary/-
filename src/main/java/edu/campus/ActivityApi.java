package edu.campus;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class ActivityApi {
    private static final String LIST_KEY = "campus:v1:published";
    private static final Logger log = LoggerFactory.getLogger(ActivityApi.class);
    private final ActivityService service;
    private final StudentNotifications notifications;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final boolean cacheEnabled;

    public ActivityApi(ActivityService service, StudentNotifications notifications, StringRedisTemplate redis, ObjectMapper json,
                       @Value("${app.redis}") boolean cacheEnabled) {
        this.service = service;
        this.notifications = notifications;
        this.redis = redis;
        this.json = json;
        this.cacheEnabled = cacheEnabled;
    }

    @GetMapping("/activities")
    public List<ActivityService.Listing> list(HttpServletRequest request) {
        long student = Accounts.require(request, "STUDENT", false).id();
        return published().stream().map(activity -> service.listing(activity, student)).toList();
    }

    private List<ActivityService.Activity> published() {
        if (cacheEnabled) {
            try {
                String cached = redis.opsForValue().get(LIST_KEY);
                if (cached != null) return json.readValue(cached, new TypeReference<>() {});
            } catch (Exception error) {
                log.debug("Redis cache read failed", error);
            }
        }
        var activities = service.activities("WHERE published=TRUE ORDER BY starts_at");
        if (cacheEnabled) {
            try {
                redis.opsForValue().set(LIST_KEY, json.writeValueAsString(activities), Duration.ofSeconds(30));
            } catch (Exception error) {
                log.debug("Redis cache write failed", error);
            }
        }
        return activities;
    }

    private void invalidateList() {
        if (!cacheEnabled) return;
        try {
            redis.delete(LIST_KEY);
        } catch (RuntimeException error) {
            log.debug("Redis cache invalidation failed", error);
        }
    }

    @GetMapping("/activities/{id}")
    public ActivityService.Listing detail(@PathVariable long id, HttpServletRequest request) {
        return service.detail(id, Accounts.require(request, "STUDENT", false).id());
    }

    @GetMapping("/me/registrations")
    public List<ActivityService.Listing> mine(HttpServletRequest request) {
        return service.mine(Accounts.require(request, "STUDENT", false).id());
    }

    @PostMapping("/activities/{id}/registrations")
    public ActivityService.Listing register(@PathVariable long id, HttpServletRequest request) {
        long student = Accounts.require(request, "STUDENT", true).id();
        service.register(id, student);
        return service.detail(id, student);
    }

    @DeleteMapping("/activities/{id}/registrations")
    public ActivityService.Listing cancel(@PathVariable long id, HttpServletRequest request) {
        long student = Accounts.require(request, "STUDENT", true).id();
        service.cancel(id, student);
        return service.detail(id, student);
    }

    @GetMapping("/manage/activities")
    public List<ActivityService.Activity> managed(HttpServletRequest request) {
        return service.activities("WHERE owner_id=? ORDER BY starts_at",
                Accounts.require(request, "ORGANIZER", false).id());
    }

    @GetMapping("/manage/overview")
    public List<ActivityService.Managed> overview(HttpServletRequest request) {
        return service.overview(Accounts.require(request, "ORGANIZER", false).id());
    }

    @PostMapping("/manage/activities")
    public void create(@RequestBody ActivityService.Draft draft, HttpServletRequest request) {
        service.create(Accounts.require(request, "ORGANIZER", true).id(), draft);
        invalidateList();
    }

    @PutMapping("/manage/activities/{id}")
    public void edit(@PathVariable long id, @RequestBody ActivityService.Draft draft, HttpServletRequest request) {
        service.edit(id, Accounts.require(request, "ORGANIZER", true).id(), draft);
        invalidateList();
    }

    @GetMapping("/manage/activities/{id}/roster")
    public List<ActivityService.Entry> roster(@PathVariable long id, HttpServletRequest request) {
        return service.roster(id, Accounts.require(request, "ORGANIZER", false).id());
    }

    @PutMapping("/manage/activities/{id}/roster/{entry}/sign")
    public void sign(@PathVariable long id, @PathVariable long entry, HttpServletRequest request) {
        service.sign(id, entry, Accounts.require(request, "ORGANIZER", true).id());
    }

    public record Removal(String reason) {}
    public record Announcement(String title, String message, boolean includeWaitlisted) {}
    public record Draw(int count) {}

    @PostMapping("/manage/activities/{id}/roster/{entry}/remove")
    public void remove(@PathVariable long id, @PathVariable long entry, @RequestBody Removal body,
                       HttpServletRequest request) {
        service.remove(id, entry, Accounts.require(request, "ORGANIZER", true).id(), body.reason());
    }

    @PostMapping("/manage/activities/{id}/announcements")
    public Map<String, Integer> announce(@PathVariable long id, @RequestBody Announcement body,
                                          HttpServletRequest request) {
        long owner = Accounts.require(request, "ORGANIZER", true).id();
        return Map.of("sent", service.announce(id, owner, body.title(), body.message(), body.includeWaitlisted()));
    }

    @GetMapping("/manage/activities/{id}/lottery")
    public ActivityService.Lottery lottery(@PathVariable long id, HttpServletRequest request) {
        return service.lottery(id, Accounts.require(request, "ORGANIZER", false).id());
    }

    @PostMapping("/manage/activities/{id}/lottery")
    public ActivityService.Lottery draw(@PathVariable long id, @RequestBody Draw body, HttpServletRequest request) {
        return service.draw(id, Accounts.require(request, "ORGANIZER", true).id(), body.count());
    }

    @GetMapping("/me/notifications")
    public StudentNotifications.Inbox inbox(@RequestParam(required = false) Long before, HttpServletRequest request) {
        return notifications.inbox(Accounts.require(request, "STUDENT", false).id(), before);
    }

    @GetMapping(value = "/me/notifications/stream", produces = "text/event-stream")
    public SseEmitter notificationStream(HttpServletRequest request, HttpServletResponse response) {
        long student = Accounts.require(request, "STUDENT", false).id();
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");
        return notifications.stream(student);
    }

    @PutMapping("/me/notifications/{id}/read")
    public void read(@PathVariable long id, HttpServletRequest request) {
        notifications.read(Accounts.require(request, "STUDENT", true).id(), id);
    }

    @PutMapping("/me/notifications/read")
    public void readAll(HttpServletRequest request) {
        notifications.readAll(Accounts.require(request, "STUDENT", true).id());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> failure(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", error.getReason()));
    }
}

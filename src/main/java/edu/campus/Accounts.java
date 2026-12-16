package edu.campus;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class Accounts {
    public record Account(long id, String name, String role) {}
    public record Credentials(String username, String password) {}
    public record NewStudent(String username, String name, String password) {}

    private final JdbcTemplate jdbc;
    private final ActivityService activities;
    private final boolean showcase;
    private final boolean seed;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public Accounts(JdbcTemplate jdbc, ActivityService activities, @Value("${app.showcase:false}") boolean showcase, @Value("${app.seed:false}") boolean seed) {
        this.jdbc = jdbc;
        this.activities = activities;
        this.showcase = showcase;
        this.seed = seed;
    }

    @Bean
    ApplicationRunner seedAccounts(@Value("${app.seed}") boolean seed) {
        return args -> {
            if (!seed) return;
            addDemoAccount("organizer", "活动负责人", "ORGANIZER");
            addDemoAccount("student1", "林同学", "STUDENT");
            addDemoAccount("student2", "陈同学", "STUDENT");
            addDemoAccount("student3", "周同学", "STUDENT");
            if (showcase && jdbc.queryForObject("SELECT COUNT(*) FROM activities", Integer.class) == 0) {
                long owner = jdbc.queryForObject("SELECT id FROM users WHERE username=? AND role='ORGANIZER'",
                        Long.class, "organizer");
                LocalDateTime evening = ActivityService.now().toLocalDate().atTime(18, 30);
                addSample(owner, "校园人像摄影工作坊", "大学生活动中心 · 204 室", 12, evening.plusDays(3),
                        "带上手机或相机，在校园里练习构图和自然光人像。现场会分组拍摄，并一起交流作品。");
                addSample(owner, "AI 与未来学习公开课", "图书馆 · 一楼报告厅", 30, evening.plusDays(5),
                        "从检索、写作到编程实践，现场演示如何用人工智能辅助学习，并讨论如何核查生成结果。");
                addSample(owner, "旧书交换与阅读分享", "图书馆 · 东门连廊", 16, evening.plusDays(7),
                        "带一本想推荐给同学的书，写下读书卡，参加交换和交流。");
            }
        };
    }

    private void addSample(long owner, String title, String location, int capacity, LocalDateTime starts,
                           String description) {
        activities.create(owner, new ActivityService.Draft(title, description, location, capacity,
                starts.minusHours(2), starts, true));
    }

    @GetMapping("/options")
    public Map<String, Boolean> options() {
        return Map.of("demoAccounts", seed && showcase);
    }

    private void addDemoAccount(String username, String name, String role) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username=?", Integer.class, username);
        if (count == 0) {
            jdbc.update("INSERT INTO users(username,display_name,password_hash,role) VALUES (?,?,?,?)",
                    username, name, encoder.encode("CampusDemo123!"), role);
        }
    }

    @PostMapping(value = "/login", consumes = "application/json")
    public SessionView login(@RequestBody Credentials input, HttpServletRequest request) {
        String username = input.username();
        String password = input.password();
        if (username == null || password == null || username.length() > 32 ||
                password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码错误");
        }
        List<Account> matches = jdbc.query("SELECT * FROM users WHERE username=?", (row, index) -> {
            if (!encoder.matches(password, row.getString("password_hash"))) return null;
            return new Account(row.getLong("id"), row.getString("display_name"), row.getString("role"));
        }, username);
        if (matches.isEmpty() || matches.get(0) == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码错误");
        }
        return openSession(request, matches.get(0));
    }

    @PostMapping(value = "/register", consumes = "application/json")
    @ResponseStatus(HttpStatus.CREATED)
    public SessionView register(@RequestBody NewStudent input, HttpServletRequest request) {
        String username = input.username() == null ? "" : input.username().strip();
        String name = input.name() == null ? "" : input.name().strip();
        String password = input.password();
        if (!username.matches("[a-z0-9_]{3,32}") || name.isBlank() || name.length() > 60 ||
                password == null || password.isBlank() || password.length() < 8 ||
                password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "账号须为 3–32 位小写字母、数字或下划线，姓名不超过 60 字，密码至少 8 字符且不超过 72 字节");
        }
        try {
            jdbc.update("INSERT INTO users(username,display_name,password_hash,role) VALUES (?,?,?,'STUDENT')",
                    username, name, encoder.encode(password));
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该账号已被使用");
        }
        return login(new Credentials(username, password), request);
    }

    private SessionView openSession(HttpServletRequest request, Account account) {
        HttpSession session = request.getSession();
        request.changeSessionId();
        session.setAttribute("account", account);
        session.setAttribute("csrf", UUID.randomUUID().toString());
        return current(request);
    }

    public record SessionView(Account account, String csrf) {}

    @GetMapping("/session")
    public SessionView current(HttpServletRequest request) {
        return new SessionView(require(request, null, false), (String) request.getSession(false).getAttribute("csrf"));
    }

    @PostMapping("/logout")
    public void logout(HttpServletRequest request) {
        require(request, null, true);
        request.getSession(false).invalidate();
    }

    static Account require(HttpServletRequest request, String role, boolean mutation) {
        HttpSession session = request.getSession(false);
        if (session == null || !(session.getAttribute("account") instanceof Account account)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        if ((role != null && !role.equals(account.role())) ||
                (mutation && !java.util.Objects.equals(request.getHeader("X-CSRF-Token"), session.getAttribute("csrf")))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权执行此操作");
        }
        return account;
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> failure(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", error.getReason()));
    }
}

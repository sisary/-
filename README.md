# 校园活动报名与候补管理系统

学生可在 PC 或手机浏览器浏览活动、报名、取消及查看候补结果。负责人可创建和发布活动、查看名单、登记签到及查看人数。活动时间按北京时间填写。

## 本机演示

前端为 Vue 3 + Vite，后端为 Spring Boot REST API。默认配置使用单独的 H2 文件数据库（`data/campus.mv.db`），适合演示完整流程。课程交付配置使用 MySQL 和 Redis。

需要 Java 17 或以上、Maven 和 Node.js。在项目根目录执行：

```powershell
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend run build
mvn.cmd package
java -jar target/campus-events-1.3.0.jar
```

打开 [校园活动系统](http://127.0.0.1:8080)。这台电脑可运行 `powershell -ExecutionPolicy Bypass -File .\start-demo.ps1`，脚本会优先使用项目内的 Maven 和 PyCharm 自带的 JDK。

| 演示账号 | 身份 |
|---|---|
| organizer | 活动负责人 |
| student1 / student2 / student3 | 学生 |

默认演示密码均为 `CampusDemo123!`。负责人登录后创建一个限额为 2、报名截止在未来的活动，点击「发布活动」。三个学生可依次登录报名，也可用不同浏览器会话同时登录。一个已报名学生取消后，候补学生刷新「我的报名」即可查看递补结果。

本地演示首页提供账号快捷登录。空的演示数据库会添加三场示例活动。学生可搜索活动名称或地点，并按可报名、可候补和已截止筛选。候补时可查看当前排位。负责人工作台汇总发布、报名、候补及签到人次，活动名单支持按姓名和状态筛选，点击「导出全部名单」可下载 CSV。

学生可以在登录页注册，注册账号具有学生权限。负责人可在工作台选择「活动抽奖」，指定人数，从该活动已报名且尚未中奖的同学中随机抽取。系统保留历次抽奖记录，并通知中奖者。

负责人可在报名名单中填写理由并移除有效报名。报名截止前腾出的名额会按候补顺序递补。通知中会显示移除理由和递补结果。工作台的「发活动通知」可向该活动已报名的学生发送消息，也可选中候补学生。在线学生会看到站内未读提示，离线学生可在下次登录后查看消息。

在另一个终端执行 `node scripts/smoke.mjs`，会在当前演示数据库创建验收用活动，并通过 HTTP 验证登录、角色权限、并发报名、递补、签到和截止规则。

如需用同一局域网内的手机访问，启动前设置 `$env:APP_BIND='0.0.0.0'`，手机打开电脑局域网 IP 的 8080 端口。若 Windows 防火墙阻止访问，使用已有许可的端口规则。演示账号供本地课堂演示使用。

## 公网演示

本机已配置 ngrok。在项目目录打开 PowerShell 后执行：

```powershell
powershell -ExecutionPolicy Bypass -File .\start-demo.ps1 -PublicDemo
```

把终端里 ngrok 输出的 HTTPS 地址发给同学。首次打开如果出现提示页，点击「Visit Site」。保持电脑联网及终端运行，结束演示时按 Ctrl+C。公网演示默认将活动、报名和签到保存到 `data/public-demo.mv.db`。重新执行同一命令会继续读取这个文件。首次创建空库时会添加示例活动。本机模式使用另一个文件 `data/campus.mv.db`。

## MySQL 与 Redis 模式

### 使用已有账号启动公网演示

沿用 VS Code 连接本机 MySQL 时使用的用户名和密码。库名相当于在同一个 MySQL 服务里给项目选一组表的存放位置，项目启动时会创建 `users`、`activities` 和 `registrations`。已有空库可直接选用。如果还没有项目库，在 VS Code 的 MySQL 查询窗口执行：

```sql
CREATE DATABASE IF NOT EXISTS campus_events_public CHARACTER SET utf8mb4;
```

回到 VS Code 的 PowerShell，运行：

```powershell
$env:CAMPUS_REDIS_ENABLED='false'
powershell -ExecutionPolicy Bypass -File .\start-demo.ps1 -PublicDemo -MySql
```

1. 出现 `Public MySQL database name` 时输入你选的库名。使用 `campus_events_public` 时直接回车。
2. 出现 `MySQL user` 时输入 VS Code 连接所用的用户名。只有实际使用 `campus_public` 时才在这里直接回车。
3. 出现 `MySQL password` 时输入该账号现有的密码。输入时屏幕上不会显示字符。

下次想在 VS Code 查看活动，刷新连接后展开该库的 `Tables → activities`。原来在 H2 创建的数据仍保存在 H2 文件中，切换数据库后如需沿用这些记录，需要先迁移。

### 可选的连接配置

想把应用账号的权限限定在公网演示库时，可以另外创建一个账号。下面的 SQL 由有创建账号和授权权限的 MySQL 用户执行，密码替换成自己的值。使用已有账号时可以跳过此步骤。

```sql
CREATE USER 'campus_public'@'localhost' IDENTIFIED BY 'REPLACE_WITH_YOUR_PASSWORD';
GRANT CREATE, REFERENCES, SELECT, INSERT, UPDATE ON campus_events_public.* TO 'campus_public'@'localhost';
```

只在本机运行时，可以创建 `campus_events` 库，再使用 `-MySql`。该模式默认连接 `campus_events`，可用 `CAMPUS_DB_URL` 指定其他库。新库需要示例账号时，启动前设置 `$env:CAMPUS_SEED='true'`。启动后访问 `http://127.0.0.1:8080`。

已有环境变量会优先使用。用户名为 `CAMPUS_DB_USER`，密码为 `CAMPUS_DB_PASSWORD`，公网连接地址为 `CAMPUS_PUBLIC_DB_URL`。公网默认连接本机 3306 端口。

需要使用 Redis 时启用 `CAMPUS_REDIS_ENABLED=true`，默认地址为 `localhost:6379`。可用 `SPRING_DATA_REDIS_HOST`、`SPRING_DATA_REDIS_PORT`、`SPRING_DATA_REDIS_PASSWORD` 配置连接。活动目录缓存 30 秒，发布或编辑后清理。

如果登录 MySQL 时出现 `1045`，先核对用户名和密码。收到明确的密码过期提示后，可使用 MySQL 客户端的过期密码处理流程。

## 两人答辩的代码入口

- **成员 A**负责报名与候补。讲解 `ActivityService.register`、`cancel` 和 `lockOpen`。同一活动的报名与取消先锁活动行，再检查名额、更新报名和递补。队列号在锁内生成，重新报名排到队尾。
- **成员 B**负责登录、活动管理、名单、签到与 Redis。讲解 `Accounts`、`ActivityApi.published`，以及 `ActivityService.create`、`edit`、`roster` 和 `sign`。管理名单和签到会检查活动所有权，负责人页面只拉取本人创建的活动。
- 页面与交互代码在 `frontend/src/App.vue`。签到规则允许负责人对已确认的学生提前登记，已签到的报名不能取消。有报名记录后会锁定活动名额、截止时间和发布状态。

## 校园封面

摄影工作坊、AI 公开课及旧书交换使用内置 ImageGen 生成的活动封面，位于 `frontend/src/assets/`。学生报名确认后，可从详情页下载日历文件。

- `photography.jpg` — Wide 16:9 candid editorial photograph for a Chinese university activity website event thumbnail. Campus photography workshop: a university student in a light sage jacket with a mirrorless camera lifted to their eye, viewed in medium profile looking to the right, a female friend blurred behind, sunlit steps of a campus building and warm late-afternoon trees. Hunter green, beige and honey gold. Contemporary student magazine, tactile natural light. Main subject a little right of center, clear subject at a small crop. No logos, words, text, poster typography or watermark.
- `lecture.jpg` — Wide 16:9 cinematic editorial photograph for a Chinese university website event thumbnail. AI and future learning public lecture: rear silhouettes of a small room of university students with a young lecturer gesturing in front of a dark teal projection with a subtle luminous abstract cyan network of connected points, real auditorium architecture, indigo and midnight teal ambience, bright blue light on the right. Realistic student magazine photography, high visual clarity when cropped. No readable text, numbers, logos, recognizable corporate UI or watermarks.
- `books.jpg` — Wide 16:9 natural editorial photograph for a Chinese university activity website event thumbnail. An overhead diagonal view of hands of two university students exchanging a worn olive-green paperback across a library table scattered with well-loved scholarly paperbacks, sunlight and deep warm shadows, wine-red and amber accent colors, quiet tactile paper texture. Tight, visually clear composition with central action. No visible letters, text, logos or watermarks.

`frontend/src/assets/campus.jpg` 由内置 ImageGen 生成，登录页和学生端活动广场共用。

> Photorealistic editorial campus photograph, wide landscape hero for a Chinese university activity portal. Golden late-afternoon sun across a modern brick library, leafy courtyard, several Chinese university students walking or sitting in small groups, bicycles, warm sunlight, natural candid subjects, quiet rich olive and warm ochre palette. Keep people and modern school architecture across center and right, balanced realistic composition, no signs, text, logos or watermarks.


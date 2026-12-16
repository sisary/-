CREATE TABLE IF NOT EXISTS users (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(32) NOT NULL UNIQUE,
  display_name VARCHAR(60) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(16) NOT NULL CHECK (role IN ('STUDENT', 'ORGANIZER'))
);
CREATE TABLE IF NOT EXISTS activities (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  owner_id BIGINT NOT NULL,
  title VARCHAR(100) NOT NULL,
  description VARCHAR(2000) NOT NULL,
  location VARCHAR(150) NOT NULL,
  capacity INT NOT NULL CHECK (capacity > 0),
  deadline TIMESTAMP NOT NULL,
  starts_at TIMESTAMP NOT NULL,
  published BOOLEAN NOT NULL DEFAULT FALSE,
  CHECK (deadline < starts_at),
  FOREIGN KEY (owner_id) REFERENCES users(id)
);
CREATE TABLE IF NOT EXISTS registrations (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  activity_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL CHECK (status IN ('CONFIRMED', 'WAITLISTED', 'CANCELLED')),
  queue_no BIGINT NOT NULL,
  signed_at TIMESTAMP NULL,
  UNIQUE (activity_id, student_id),
  UNIQUE (activity_id, queue_no),
  FOREIGN KEY (activity_id) REFERENCES activities(id),
  FOREIGN KEY (student_id) REFERENCES users(id)
);
CREATE TABLE IF NOT EXISTS student_notifications (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  recipient_id BIGINT NOT NULL,
  activity_id BIGINT NOT NULL,
  kind VARCHAR(20) NOT NULL,
  title VARCHAR(100) NOT NULL,
  message VARCHAR(500) NOT NULL,
  created_at TIMESTAMP NOT NULL,
  read_at TIMESTAMP NULL,
  FOREIGN KEY (recipient_id) REFERENCES users(id),
  FOREIGN KEY (activity_id) REFERENCES activities(id),
  KEY student_notifications_recipient (recipient_id, id)
);
CREATE TABLE IF NOT EXISTS lottery_winners (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  activity_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  draw_id VARCHAR(36) NOT NULL,
  drawn_at TIMESTAMP NOT NULL,
  UNIQUE (activity_id, student_id),
  FOREIGN KEY (activity_id) REFERENCES activities(id),
  FOREIGN KEY (student_id) REFERENCES users(id)
);

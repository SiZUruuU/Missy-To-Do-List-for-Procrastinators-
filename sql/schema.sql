
DROP TABLE IF EXISTS project_tasks CASCADE;
DROP TABLE IF EXISTS project_members CASCADE;
DROP TABLE IF EXISTS projects CASCADE;
DROP TABLE IF EXISTS gacha_pulls CASCADE;
DROP TABLE IF EXISTS user_cosmetics CASCADE;
DROP TABLE IF EXISTS cosmetics CASCADE;
DROP TABLE IF EXISTS gacha_banners CASCADE;
DROP TABLE IF EXISTS user_streaks CASCADE;
DROP TABLE IF EXISTS point_transactions CASCADE;
DROP TABLE IF EXISTS mini_tasks CASCADE;
DROP TABLE IF EXISTS tasks CASCADE;
DROP TABLE IF EXISTS task_groups CASCADE;
DROP TABLE IF EXISTS audit_logs CASCADE;
DROP TABLE IF EXISTS users CASCADE;
DROP TABLE IF EXISTS roles CASCADE;


CREATE TABLE roles (
    role_id     INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    role_name   VARCHAR(20) NOT NULL UNIQUE
                CHECK (role_name IN ('MEMBER', 'ADMIN'))
);

CREATE TABLE users (
    user_id       INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    role_id       INTEGER NOT NULL REFERENCES roles(role_id) ON DELETE RESTRICT,
    username      VARCHAR(50)  NOT NULL UNIQUE,
    email         VARCHAR(120) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    is_active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE audit_logs (
    log_id        INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_user_id INTEGER REFERENCES users(user_id) ON DELETE SET NULL,
    action_type   VARCHAR(50)  NOT NULL,
    target_entity VARCHAR(50)  NOT NULL,
    target_id     INTEGER,
    details       VARCHAR(255) NOT NULL DEFAULT '',
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);


CREATE TABLE task_groups (
    group_id    INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     INTEGER     NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    group_name  VARCHAR(60) NOT NULL,
    color_hex   VARCHAR(7)  NOT NULL DEFAULT '#5E60CE'
                CHECK (color_hex ~ '^#[0-9A-Fa-f]{6}$'),
    created_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (user_id, group_name)
);

CREATE TABLE tasks (
    task_id       INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id       INTEGER      NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    group_id      INTEGER      REFERENCES task_groups(group_id) ON DELETE SET NULL,
    title         VARCHAR(120) NOT NULL,
    description   VARCHAR(500) NOT NULL DEFAULT '',
    deadline      TIMESTAMP    NOT NULL,
    priority      VARCHAR(10)  NOT NULL DEFAULT 'MEDIUM'
                  CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH')),
    status        VARCHAR(15)  NOT NULL DEFAULT 'PENDING'
                  CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED')),
    reward_points INTEGER      NOT NULL DEFAULT 25
                  CHECK (reward_points >= 0),
    completed_at  TIMESTAMP,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_tasks_completed_at CHECK (
        (status = 'COMPLETED' AND completed_at IS NOT NULL)
        OR (status <> 'COMPLETED' AND completed_at IS NULL)
    )
);

CREATE TABLE mini_tasks (
    mini_task_id INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    task_id      INTEGER      NOT NULL REFERENCES tasks(task_id) ON DELETE CASCADE,
    title        VARCHAR(120) NOT NULL,
    is_done      BOOLEAN      NOT NULL DEFAULT FALSE,
    sort_order   INTEGER      NOT NULL DEFAULT 0
                 CHECK (sort_order >= 0)
);


CREATE TABLE point_transactions (
    tx_id        INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id      INTEGER      NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    task_id      INTEGER      REFERENCES tasks(task_id) ON DELETE SET NULL,
    points_delta INTEGER      NOT NULL CHECK (points_delta <> 0),
    reason       VARCHAR(40)  NOT NULL
                 CHECK (reason IN (
                     'TASK_COMPLETED',
                     'GACHA_PULL',
                     'STREAK_BONUS',
                     'OVERDUE_PENALTY',
                     'ADMIN_ADJUSTMENT'
                 )),
    note         VARCHAR(200) NOT NULL DEFAULT '',
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE user_streaks (
    user_id             INTEGER PRIMARY KEY REFERENCES users(user_id) ON DELETE CASCADE,
    current_streak      INTEGER   NOT NULL DEFAULT 0 CHECK (current_streak >= 0),
    longest_streak      INTEGER   NOT NULL DEFAULT 0
                        CHECK (longest_streak >= 0 AND longest_streak >= current_streak),
    last_completed_date DATE,
    updated_at          TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE gacha_banners (
    banner_id       INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name            VARCHAR(80) NOT NULL UNIQUE,
    pull_cost       INTEGER     NOT NULL CHECK (pull_cost > 0),
    remaining_pulls INTEGER     NOT NULL CHECK (remaining_pulls >= 0),
    is_active       BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE cosmetics (
    cosmetic_id INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    banner_id   INTEGER     NOT NULL REFERENCES gacha_banners(banner_id) ON DELETE RESTRICT,
    name        VARCHAR(80) NOT NULL UNIQUE,
    category    VARCHAR(30) NOT NULL
                CHECK (category IN ('HAT', 'OUTFIT', 'ACCESSORY', 'THEME', 'BADGE')),
    rarity      VARCHAR(20) NOT NULL
                CHECK (rarity IN ('COMMON', 'RARE', 'EPIC', 'LEGENDARY')),
    is_active   BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE user_cosmetics (
    user_id     INTEGER   NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    cosmetic_id INTEGER   NOT NULL REFERENCES cosmetics(cosmetic_id) ON DELETE RESTRICT,
    quantity    INTEGER   NOT NULL DEFAULT 1 CHECK (quantity >= 1),
    is_equipped BOOLEAN   NOT NULL DEFAULT FALSE,
    acquired_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, cosmetic_id)
);

CREATE TABLE gacha_pulls (
    pull_id      INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id      INTEGER   NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    banner_id    INTEGER   NOT NULL REFERENCES gacha_banners(banner_id) ON DELETE RESTRICT,
    cosmetic_id  INTEGER   NOT NULL REFERENCES cosmetics(cosmetic_id) ON DELETE RESTRICT,
    points_spent INTEGER   NOT NULL CHECK (points_spent > 0),
    pulled_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE projects (
    project_id   INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_code VARCHAR(20)  NOT NULL UNIQUE,
    name         VARCHAR(100) NOT NULL,
    description  VARCHAR(500) NOT NULL DEFAULT '',
    is_active    BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE project_members (
    project_id   INTEGER     NOT NULL REFERENCES projects(project_id) ON DELETE CASCADE,
    user_id      INTEGER     NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    project_role VARCHAR(20) NOT NULL DEFAULT 'MEMBER'
                 CHECK (project_role IN ('LEADER', 'MEMBER')),
    joined_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_active    BOOLEAN     NOT NULL DEFAULT TRUE,
    PRIMARY KEY (project_id, user_id)
);

CREATE UNIQUE INDEX uq_one_leader_per_project
    ON project_members (project_id)
    WHERE project_role = 'LEADER' AND is_active = TRUE;

CREATE TABLE project_tasks (
    project_task_id INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id      INTEGER      NOT NULL REFERENCES projects(project_id) ON DELETE CASCADE,
    created_by      INTEGER      REFERENCES users(user_id) ON DELETE SET NULL,
    assigned_to     INTEGER      REFERENCES users(user_id) ON DELETE SET NULL,
    title           VARCHAR(120) NOT NULL,
    description     VARCHAR(500) NOT NULL DEFAULT '',
    deadline        TIMESTAMP    NOT NULL,
    priority        VARCHAR(10)  NOT NULL DEFAULT 'MEDIUM'
                    CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH')),
    status          VARCHAR(15)  NOT NULL DEFAULT 'OPEN'
                    CHECK (status IN ('OPEN', 'IN_PROGRESS', 'COMPLETED')),
    reward_points   INTEGER      NOT NULL DEFAULT 25
                    CHECK (reward_points >= 0),
    completed_at    TIMESTAMP,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_project_tasks_completed_at CHECK (
        (status = 'COMPLETED' AND completed_at IS NOT NULL)
        OR (status <> 'COMPLETED' AND completed_at IS NULL)
    )
);


CREATE INDEX idx_tasks_user_status_deadline
    ON tasks (user_id, status, deadline);

CREATE INDEX idx_point_transactions_user_created
    ON point_transactions (user_id, created_at);

CREATE INDEX idx_audit_logs_created_at
    ON audit_logs (created_at DESC);

CREATE INDEX idx_cosmetics_banner_active
    ON cosmetics (banner_id, is_active);

CREATE INDEX idx_project_tasks_project_status
    ON project_tasks (project_id, status, deadline);

INSERT INTO roles (role_name) VALUES
    ('MEMBER'),
    ('ADMIN');

INSERT INTO gacha_banners (name, pull_cost, remaining_pulls, is_active) VALUES
    ('Starter Missy Capsule', 50, 20, TRUE),
    ('Limited Midnight Crown Capsule', 100, 1, TRUE);

INSERT INTO cosmetics (banner_id, name, category, rarity, is_active) VALUES
    ((SELECT banner_id FROM gacha_banners WHERE name = 'Starter Missy Capsule'), 'Cozy Study Beanie', 'HAT', 'COMMON', TRUE),
    ((SELECT banner_id FROM gacha_banners WHERE name = 'Starter Missy Capsule'), 'Pixel Hoodie', 'OUTFIT', 'COMMON', TRUE),
    ((SELECT banner_id FROM gacha_banners WHERE name = 'Starter Missy Capsule'), 'Round Reading Glasses', 'ACCESSORY', 'RARE', TRUE),
    ((SELECT banner_id FROM gacha_banners WHERE name = 'Starter Missy Capsule'), 'Lavender Desk Theme', 'THEME', 'EPIC', TRUE),
    ((SELECT banner_id FROM gacha_banners WHERE name = 'Limited Midnight Crown Capsule'), 'Midnight Procrastination Slayer Crown', 'HAT', 'LEGENDARY', TRUE);

-- =============================================================================

GRANT CONNECT ON DATABASE missydb TO missyapp;
GRANT USAGE ON SCHEMA public TO missyapp;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM missyapp;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO missyapp;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO missyapp;

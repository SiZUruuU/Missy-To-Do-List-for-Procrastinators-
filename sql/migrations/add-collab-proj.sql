

BEGIN;

-- 1. Collaborative project workspaces
CREATE TABLE IF NOT EXISTS projects (
    project_id   INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_code VARCHAR(20)  NOT NULL UNIQUE,
    name         VARCHAR(100) NOT NULL,
    description  VARCHAR(500) NOT NULL DEFAULT '',
    is_active    BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 2. Project membership & project-scoped role (resolves M:N users <-> projects)
--    System role in users.role_id stays MEMBER; LEADER/MEMBER per project lives here.
CREATE TABLE IF NOT EXISTS project_members (
    project_id   INTEGER     NOT NULL REFERENCES projects(project_id) ON DELETE CASCADE,
    user_id      INTEGER     NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    project_role VARCHAR(20) NOT NULL DEFAULT 'MEMBER'
                 CHECK (project_role IN ('LEADER', 'MEMBER')),
    joined_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_active    BOOLEAN     NOT NULL DEFAULT TRUE,
    PRIMARY KEY (project_id, user_id)
);

-- Guardrail: guarantees at most ONE active LEADER per project
CREATE UNIQUE INDEX IF NOT EXISTS uq_one_leader_per_project
    ON project_members (project_id)
    WHERE project_role = 'LEADER' AND is_active = TRUE;

-- 3. Collaborative project tasks (CRUD by LEADER; claimed/completed by MEMBERs)
CREATE TABLE IF NOT EXISTS project_tasks (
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

-- Speeds up project board queries & filtering by status/deadline
CREATE INDEX IF NOT EXISTS idx_project_tasks_project_status
    ON project_tasks (project_id, status, deadline);

-- 4. Least-privilege DML grants for the application DB role (`missyapp`)
GRANT SELECT, INSERT, UPDATE, DELETE ON projects, project_members, project_tasks TO missyapp;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO missyapp;

COMMIT;

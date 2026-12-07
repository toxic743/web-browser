CREATE TABLE IF NOT EXISTS history (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    url         TEXT    NOT NULL,
    title       TEXT,
    status_code INTEGER NOT NULL,
    visited_at  TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS resources (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    history_id  INTEGER NOT NULL REFERENCES history (id) ON DELETE CASCADE,
    url         TEXT    NOT NULL,
    type        TEXT    NOT NULL CHECK (type IN ('IMAGE', 'STYLESHEET', 'SCRIPT')),
    status_code INTEGER NOT NULL,
    size        INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS bookmarks (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    title      TEXT NOT NULL,
    url        TEXT NOT NULL UNIQUE,
    created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_resources_history ON resources (history_id);

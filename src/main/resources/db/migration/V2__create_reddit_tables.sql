-- Data imported from the reddit-search SQLite file. Post authors are left out on purpose (personal data).

CREATE TABLE posts (
    id            text PRIMARY KEY,
    subreddit     text NOT NULL,
    title         text,
    body          text,                 -- NULL = removed or deleted on Reddit
    created_at    timestamptz NOT NULL,
    score         integer,
    comment_count integer,
    url           text,
    -- deferred: a post can be inserted before the post it duplicates
    duplicate_of  text REFERENCES posts (id) DEFERRABLE INITIALLY DEFERRED
);

CREATE TABLE comments (
    id                text PRIMARY KEY,
    post_id           text NOT NULL REFERENCES posts (id),
    -- NULL = top-level comment. No foreign key: the source does not contain every parent comment.
    parent_comment_id text,
    body              text,             -- NULL = removed or deleted on Reddit
    score             integer,
    created_at        timestamptz
);

CREATE INDEX comments_post_id_idx ON comments (post_id);

CREATE TABLE problems (
    id          bigint PRIMARY KEY,
    name        text NOT NULL,
    description text,
    merged_into bigint REFERENCES problems (id) DEFERRABLE INITIALLY DEFERRED
);

-- post_id alone is the key, as in the source: a post belongs to at most one problem
CREATE TABLE problem_posts (
    post_id    text PRIMARY KEY REFERENCES posts (id),
    problem_id bigint NOT NULL REFERENCES problems (id)
);

CREATE INDEX problem_posts_problem_id_idx ON problem_posts (problem_id);

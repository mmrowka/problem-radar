-- Pieces of post text for search. Filled by the "chunk" profile; embedding is computed in a later step.
CREATE TABLE chunks (
    id           uuid PRIMARY KEY,
    post_id      text NOT NULL REFERENCES posts (id) ON DELETE CASCADE,
    chunk_type   text NOT NULL CHECK (chunk_type IN ('POST', 'COMMENTS')),
    order_number integer NOT NULL,
    content      text NOT NULL,
    embedding    vector(768),          -- NULL until computed, and again after content changes
    UNIQUE (post_id, chunk_type, order_number)
);

CREATE INDEX chunks_post_id_idx ON chunks (post_id);

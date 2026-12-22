-- Full-text search over chunk content, for hybrid search. The 'english' config is fixed so the expression is IMMUTABLE.
ALTER TABLE chunks ADD COLUMN search tsvector GENERATED ALWAYS AS (to_tsvector('english', content)) STORED;

CREATE INDEX chunks_search_idx ON chunks USING gin (search);

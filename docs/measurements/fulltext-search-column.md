# Full-text search column on chunks (V4)

Measured on 2026-12-22. Question: how much space and time does the generated `search` tsvector column with its GIN index (`V4__add_chunks_fulltext_search.sql`) cost on the full data?

## Results

| | Before V4 | After V4 |
|---|---|---|
| `pg_table_size('chunks')` | 1020 MB | TODO |
| `pg_indexes_size('chunks')` | 21 MB | TODO |
| `pg_relation_size('chunks_search_idx')` | – | TODO |
| V4 execution time (Flyway log) | – | TODO |

## Setup

| | |
|---|---|
| Machine | "Legion" (see [ollama-legion.md](../setup/ollama-legion.md)) |
| Postgres | 17.12 (`pgvector/pgvector:pg17`), `maintenance_work_mem` 64MB (default) |
| Data | 194,867 chunks, all with embeddings; whole database 1240 MB before V4 |

## How it was measured

Sizes, before and after:

```sql
SELECT pg_size_pretty(pg_table_size('chunks')),
       pg_size_pretty(pg_indexes_size('chunks')),
       pg_size_pretty(pg_relation_size('chunks_search_idx'));  -- after V4 only
```

V4 runs when the app starts (Flyway), with no other session holding a transaction open on `chunks`:

```bash
SPRING_PROFILES_ACTIVE=legion ./gradlew bootRun
```

The time is from the Flyway log line `Successfully applied 1 migration ... (execution time ...)`,
and the same in `SELECT execution_time FROM flyway_schema_history WHERE version = '4'` (ms).

# problem-radar

A Spring Boot app that will answer questions about what people complain about on Reddit, based on posts I have collected.

It is also how I learn to build AI **into** a product, not just use AI to write code. I build it in stages and write about each one in a series called *Sink or Swim: A Java Developer Learns AI Engineering* (articles coming soon).

## Status

**Stage 1: data and search (in progress).** There is one chat endpoint. It talks to a local model through Ollama, and the model can call one Java method as a tool. That tool (`countPosts`) counts posts in PostgreSQL by a keyword in the title. Next: embeddings and hybrid search.

## Plan

| Stage | What I build | What I want to understand |
|---|---|---|
| **0** | **Setup, local model, first tool call** | **how a model uses my code** |
| 1 | Hybrid search in plain Postgres | embeddings, vector vs full-text search |
| 2 | RAG with citations | how to make a model cite sources or say "I don't know" |
| 3 | Evals in JUnit | how to measure an AI feature before "improving" it |
| 4 | MCP server | how to give an agent tools, and why a tool description is a prompt |
| 5 | Agent loop from scratch | when you need an agent, and how to put the brakes on |
| 6 | Cost and observability | tokens, caching, choosing a model with numbers |
| 7 | Prompt injection | attacking my own system, then defending it |
| 8 | Deployment and summary | what actually mattered |

## Stack

- Java 21, Spring Boot 3.5, Gradle
- Spring AI 1.1 with Ollama (`qwen3:4b-instruct-2507-q4_K_M`)
- PostgreSQL 17 with pgvector, Flyway
- Testcontainers, GitHub Actions

## Run it

You need Java 21, Docker and [Ollama](https://ollama.com).

1. Download the model (about 2.5 GB):

   ```bash
   ollama pull qwen3:4b-instruct-2507-q4_K_M
   ```

2. Create your config and set `DB_PASSWORD` in it:

   ```bash
   cp .env.example .env
   ```

3. Start the database and the app:

   ```bash
   docker compose up -d
   ./gradlew bootRun
   ```

### Profiles

Set `SPRING_PROFILES_ACTIVE` in `.env`:

| Profile | Where Ollama and PostgreSQL run |
|---|---|
| `local` (default) | on the same machine as the app |
| `legion` | on my old work laptop, over the home network |

To use a database on another machine, set `DB_HOST`. For example, `DB_HOST=localhost` with the `legion` profile uses Ollama on the Legion and the database on your own machine.

To use Ollama on another machine, set `OLLAMA_BASE_URL`. Ollama has no authentication, so never expose its port to the internet. My server setup is described in [docs/setup/ollama-legion.md](docs/setup/ollama-legion.md).

## Try it

```bash
curl -X POST http://localhost:8080/chat/ask \
  -H "Content-Type: application/json" \
  -d '{"question": "How many posts mention n8n?"}'
```

The model should call `countPosts`, and you should see this in the app log:

```text
Counting posts for phrase: n8n
```

Now ask `What is n8n?`. The model should answer without calling the tool.

## Import Reddit data

The posts come from my `reddit-search` tool, which keeps them in a SQLite file. Set `REDDIT_SQLITE_PATH` in `.env`, start the database and run the app with the `import` profile:

```bash
SPRING_PROFILES_ACTIVE=import ./gradlew bootRun
```

It copies posts, comments and problems to Postgres, prints a summary and exits. The file is opened read-only, and post authors are not imported. You can run it again: existing rows are updated, not duplicated. A normal start never runs the import.

## Split posts into chunks

Search works on chunks: pieces of a post (title plus up to 350 words of the body, with a 50-word overlap) and of its comments. After an import, run the app with the `chunk` profile:

```bash
SPRING_PROFILES_ACTIVE=chunk ./gradlew bootRun
```

It saves the chunks to the `chunks` table, prints a summary and exits. Duplicate posts are skipped. You can run it again after a new import: a chunk with the same text keeps its embedding, a changed chunk gets its embedding cleared, and chunks that are no longer needed are deleted. A normal start never runs it.

## Compute embeddings

After chunking, run the app with the `embed` profile together with `local` or `legion`, which say where Ollama is:

```bash
SPRING_PROFILES_ACTIVE=legion,embed ./gradlew bootRun
```

It sends every chunk without an embedding to `nomic-embed-text`, `EMBEDDING_BATCH_SIZE` chunks per call (default 32), and saves each batch as soon as it comes back. Progress is logged every 10 seconds. At the end it prints a summary with the number of chunks with and without an embedding and the size of the `chunks` table, then exits. A stopped run keeps the batches it finished: run it again and it goes on with the rest. If a batch fails, the error names its chunk ids. A normal start never runs it.

## Tests

```bash
./gradlew build
```

The tests start PostgreSQL in Docker through Testcontainers. They do not need Ollama.

## License

[Apache 2.0](LICENSE)
# Embedding batch size: 8 vs 32 vs 128

Measured on 2026-12-17. Question: does sending more chunks per call to the embedding model make the `embed` profile faster?

**Answer: barely.** From 8 to 32 chunks per call the speed went up by about 7%. Above 32 it did not change. The limit is the model's compute on the GPU, not the number of HTTP calls. The default stays at 32.

## Results

| Batch size | Chunks/s | Time per call | Estimated time for all chunks |
|---|---|---|---|
| 8 | 15.7 | ~0.5 s | ~3 h 32 min |
| 32 | **16.9** | ~1.9 s | **~3 h 17 min** |
| 128 | 16.5 (still rising) | ~7.8 s | ~3 h 20 min |

Chunks/s is the last stable value from the progress log. Time per call is the batch size divided by chunks/s.

## Setup

| | |
|---|---|
| Machine | "Legion" (Lenovo Legion Y530-15, see [ollama-legion.md](../setup/ollama-legion.md)): i7-8750H, 32 GB RAM, GTX 1050 4 GB |
| App and Postgres | on the same machine, profile `local` |
| Ollama | 0.40.19, model on 100% GPU |
| Model | `nomic-embed-text` (nomic-bert, 137M, F16), 768 dimensions, context 2048 tokens |
| Data | 201,576 chunks from 152,963 posts, at most 408 words each |

Each size was run like this, stopped after about one minute with Ctrl+C, then the next size was started:

```bash
EMBEDDING_BATCH_SIZE=8 SPRING_PROFILES_ACTIVE=local,embed ./gradlew bootRun
```

## Raw progress logs

Batch size 8 (201,576 chunks to embed at start):

```text
Embedded  160/201576 chunks (0.1%), 15.6 chunks/s
Embedded  320/201576 chunks (0.2%), 15.6 chunks/s
Embedded  488/201576 chunks (0.2%), 15.9 chunks/s
Embedded  640/201576 chunks (0.3%), 15.7 chunks/s
Embedded  800/201576 chunks (0.4%), 15.7 chunks/s
Embedded  968/201576 chunks (0.5%), 15.8 chunks/s
Embedded 1120/201576 chunks (0.6%), 15.7 chunks/s
```

Batch size 32 (200,440 at start):

```text
Embedded  192/200440 chunks (0.1%), 16.5 chunks/s
Embedded  384/200440 chunks (0.2%), 16.7 chunks/s
Embedded  576/200440 chunks (0.3%), 16.9 chunks/s
Embedded  768/200440 chunks (0.4%), 16.8 chunks/s
Embedded  960/200440 chunks (0.5%), 16.9 chunks/s
Embedded 1152/200440 chunks (0.6%), 16.9 chunks/s
```

Batch size 128 (199,288 at start):

```text
Embedded  256/199288 chunks (0.1%), 15.1 chunks/s
Embedded  512/199288 chunks (0.3%), 16.0 chunks/s
Embedded  768/199288 chunks (0.4%), 16.4 chunks/s
Embedded 1024/199288 chunks (0.5%), 16.5 chunks/s
```

## What it means

- The time per call grows almost in step with the batch size (0.5 s, 1.9 s, 7.8 s). The model does the same work per chunk whatever the batch, so a bigger batch saves only the small per-call cost.
- The model already runs fully on the GPU. A faster run needs a faster GPU, a smaller model or fewer chunks, not a different batch size.
- 32 is the better choice than 128 even at the same speed: progress is logged more often, and a stopped run loses at most 32 unsaved chunks instead of 128.

## Limits of this measurement

- Each sample is about one minute and 1,000–1,150 chunks, one run per size. The difference between 32 and 128 is within the noise.
- The 128 run was still speeding up after its first, slower batch, so its final value may be a little higher.
- Each run started where the previous one stopped, so the chunks differ between runs. They come from the same data, so their length should be similar, but this was not checked.
- Nothing else was measured: GPU load, CPU load and Postgres write time are unknown.

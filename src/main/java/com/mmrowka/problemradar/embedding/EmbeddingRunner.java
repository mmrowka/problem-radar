package com.mmrowka.problemradar.embedding;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Embeds every chunk without a vector once when the app starts with the "embed" profile, then logs a summary
 * with the size of the chunks table. The app exits afterwards: the profile starts no web server.
 */
@Component
@Profile("embed")
@RequiredArgsConstructor
@Slf4j
public class EmbeddingRunner implements ApplicationRunner {

    private final EmbeddingService embeddingService;
    private final EmbeddingRepository embeddingRepository;

    @Override
    public void run(ApplicationArguments args) {
        log.info("{}", embed().format());
    }

    EmbeddingSummary embed() {
        long start = System.nanoTime();
        long embedded = embeddingService.process();
        Duration duration = Duration.ofNanos(System.nanoTime() - start);
        return new EmbeddingSummary(embedded, duration, embeddingRepository.tableState());
    }
}

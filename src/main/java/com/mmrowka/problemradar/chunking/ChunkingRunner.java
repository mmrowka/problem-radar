package com.mmrowka.problemradar.chunking;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Runs chunking once when the app starts with the "chunk" profile. */
@Component
@Profile("chunk")
@RequiredArgsConstructor
@Slf4j
public class ChunkingRunner implements ApplicationRunner {

    private final ChunkingJob chunkingJob;

    @Override
    public void run(ApplicationArguments args) {
        log.info("{}", chunkingJob.run().format());
    }
}

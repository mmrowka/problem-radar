package com.mmrowka.problemradar.importer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Runs the import once when the app starts with the "import" profile. */
@Component
@Profile("import")
@RequiredArgsConstructor
@Slf4j
public class RedditImportRunner implements ApplicationRunner {

    private final RedditImporter importer;

    @Override
    public void run(ApplicationArguments args) {
        log.info("{}", importer.run().format());
    }
}

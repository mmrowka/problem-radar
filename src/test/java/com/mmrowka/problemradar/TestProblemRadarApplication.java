package com.mmrowka.problemradar;

import org.springframework.boot.SpringApplication;

/** Run the app locally against a Testcontainers-managed PostgreSQL. */
public class TestProblemRadarApplication {

    public static void main(String[] args) {
        SpringApplication.from(ProblemRadarApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(args);
    }
}

package com.mmrowka.problemradar.posts;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class PostsRepository {

    private final JdbcClient jdbcClient;

    private static final String COUNT_POST_QUERY = """
            SELECT COUNT(*)
            FROM posts
            WHERE LOWER(title) LIKE :phrase ESCAPE '!'
              AND duplicate_of IS NULL
            """;

    public long countPosts(String phrase) {
        log.info("Counting posts for phrase: {}", phrase);

        String escaped = phrase.toLowerCase()
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        String pattern = "%" + escaped + "%";

        Long result = jdbcClient.sql(COUNT_POST_QUERY)
                .param("phrase", pattern)
                .query(Long.class)
                .single();

        log.info("Found in database: {} for {}", result, phrase);

        return result;
    }
}

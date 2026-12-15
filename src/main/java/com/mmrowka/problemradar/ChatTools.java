package com.mmrowka.problemradar;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Slf4j
public class ChatTools {

    private static final Map<String, Integer> countPostData =
            Map.of(
                    "n8n", 1,
                    "zapier", 2
            );

    @Tool(description = """
            Counts Reddit posts whose title contains the given keyword (case-insensitive).
            Use it when the user asks how many posts mention a tool, product or topic.
            Do not use it for general questions about what something is.
            Returns only the number of matching posts.""")
    public int countPosts(@ToolParam(description = "A single keyword or short phrase to search for in post titles, e.g. 'n8n' or 'zapier'") String keyword) {
        String word = keyword.toLowerCase();
        log.info("Tool countPosts: {}", word);

        for (String element : countPostData.keySet()) {
            if (word.contains(element)) {
                return countPostData.get(element);
            }
        }
        return 0;
    }
}

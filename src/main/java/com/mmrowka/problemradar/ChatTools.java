package com.mmrowka.problemradar;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class ChatTools {

    private final PostsService postsService;

    @Tool(description = """
            Counts Reddit posts whose title contains the given keyword (case-insensitive).
            Use it when the user asks how many posts mention a tool, product or topic.
            Do not use it for general questions about what something is.
            Returns only the number of matching posts.
            Duplicates are not included.""")
    public Long countPosts(@ToolParam(description = "A single keyword or short phrase to search for in post titles, e.g. 'n8n' or 'zapier'") String keyword) {
        if (StringUtils.hasText(keyword)) {
            return postsService.countPosts(keyword);
        }

        throw new IllegalArgumentException("Empty keyword.");
    }
}

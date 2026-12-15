package com.mmrowka.problemradar;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class ChatConfiguration {

    private final ChatTools chatTools;

    @Bean
    ChatClient localClient(ChatClient.Builder builder) {
        return builder
                .defaultTools(chatTools)
                .build();
    }
}

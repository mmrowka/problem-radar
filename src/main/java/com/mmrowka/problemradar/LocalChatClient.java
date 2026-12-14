package com.mmrowka.problemradar;


import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;


@Service
@RequiredArgsConstructor
public class LocalChatClient {

    private final ChatClient chatClient;

    public String askQuestion(String question) {
        ChatClient.ChatClientRequestSpec prompt = chatClient.prompt(question);
        ChatClient.CallResponseSpec call = prompt.call();

        return call.content();
    }
}

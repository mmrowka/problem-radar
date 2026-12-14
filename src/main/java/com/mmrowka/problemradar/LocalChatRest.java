package com.mmrowka.problemradar;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/chat")
public class LocalChatRest {

    private final LocalChatClient localChatClient;

    @PostMapping(value = "/ask")
    public String ask(@RequestBody String question) {
        return localChatClient.askQuestion(question);
    }

}

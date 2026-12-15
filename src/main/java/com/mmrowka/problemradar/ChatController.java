package com.mmrowka.problemradar;

import com.mmrowka.problemradar.model.AskRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
@RequiredArgsConstructor
@RequestMapping("/chat")
public class ChatController {

    private final ChatService chatService;

    @PostMapping(value = "/ask")
    public String ask(@RequestBody @Valid AskRequest askRequest) {
        return chatService.askQuestion(askRequest.question());
    }

}

package com.mmrowka.problemradar.model;

import jakarta.validation.constraints.NotBlank;

public record AskRequest(@NotBlank String question) {
}

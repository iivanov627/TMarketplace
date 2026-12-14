package com.example.auth_service.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ConfirmRegistrationRequest(
        @Schema(example = "user@example.com")
        @NotBlank
        String login,

        @Schema(example = "123456")
        @NotBlank
        @Pattern(regexp = "^\\d{6}$", message = "code must be 6 digits")
        String code) {
}

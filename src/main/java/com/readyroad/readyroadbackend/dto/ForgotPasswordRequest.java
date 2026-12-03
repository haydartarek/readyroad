package com.readyroad.readyroadbackend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ForgotPasswordRequest {

    @NotBlank(message = "Email is required")
    @Email(message = "Invalid email address")
    private String email;

    /**
     * Optional site language (en, nl, fr, ar) used to localize the reset email.
     * Unknown values are ignored and the account's preferred language is used.
     */
    @Size(max = 10, message = "Language is too long")
    private String language;
}

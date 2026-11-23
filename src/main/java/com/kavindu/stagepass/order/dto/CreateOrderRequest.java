package com.kavindu.stagepass.order.dto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * POST /api/orders
 * { "holdId": "...", "contact": { "name": "...", "email": "...", "phone": "..." },
 *   "attendees": [ { "seat": "C7", "name": "Nimal" } ] }
 */
public record CreateOrderRequest(
        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F-]{36}$", message = "must be a hold id")
        String holdId,

        @NotNull @Valid Contact contact,

        @Size(max = 20) List<@Valid Attendee> attendees
) {

    public record Contact(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Email @Size(max = 255) String email,
            @Size(max = 20) String phone
    ) {
    }

    public record Attendee(
            @NotBlank @Size(max = 10) String seat,
            @Size(max = 120) String name
    ) {
    }
}


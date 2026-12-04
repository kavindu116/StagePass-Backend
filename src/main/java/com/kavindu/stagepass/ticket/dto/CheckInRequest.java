package com.kavindu.stagepass.ticket.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param token  the text read from the QR code
 * @param showId optional: the show this gate is scanning for ("wrong night" tickets are refused)
 */
public record CheckInRequest(@NotBlank @Size(max = 2048) String token, Long showId) {
}

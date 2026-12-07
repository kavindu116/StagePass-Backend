package com.kavindu.stagepass.user.dto;

/** Partial update: only the switches that are sent (non-null) change. */
public record UpdateNotificationsRequest(Boolean booking, Boolean onSale, Boolean reminder) {
}

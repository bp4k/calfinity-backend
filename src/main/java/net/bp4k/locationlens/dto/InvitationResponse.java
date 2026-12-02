package net.bp4k.locationlens.dto;

import java.time.Instant;
import net.bp4k.locationlens.enums.CalendarRole;

public record InvitationResponse(String calendarId, String calendarName,
        CalendarRole role, Instant createdAt) {
}

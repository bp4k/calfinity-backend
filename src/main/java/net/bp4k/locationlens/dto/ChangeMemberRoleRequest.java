package net.bp4k.locationlens.dto;

import net.bp4k.locationlens.enums.CalendarRole;

/**
 * Body of {@code PUT /api/v1/calendars/{calendarId}/members/{memberId}}.
 *
 * @param role the new role: {@code EDITOR} or {@code VIEWER}. {@code OWNER}
 *             is rejected with 400, because ownership transfer is not
 *             supported.
 */
public record ChangeMemberRoleRequest(CalendarRole role) {
}

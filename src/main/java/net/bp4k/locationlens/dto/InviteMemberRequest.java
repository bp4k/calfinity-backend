package net.bp4k.locationlens.dto;

import net.bp4k.locationlens.enums.CalendarRole;

/**
 * Body of {@code POST /api/v1/calendars/{calendarId}/members}.
 *
 * @param email email of the user to invite; trimmed and matched
 *              case-insensitively against known users
 * @param role  {@code EDITOR} or {@code VIEWER}; {@code OWNER} is rejected
 *              with 400
 */
public record InviteMemberRequest(String email, CalendarRole role) {
}

package net.bp4k.locationlens.dto;

import java.time.Instant;

import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.MembershipStatus;

/**
 * One person with access to (or invited to) a calendar.
 *
 * @param userId   Keycloak subject of the member
 * @param role     OWNER, EDITOR or VIEWER
 * @param status   ACTIVE, or PENDING for an invitation not yet accepted
 * @param joinedAt when the membership was created (calendar creation for
 *                 the owner)
 */
public record MembershipResponse(
        String userId,
        CalendarRole role,
        MembershipStatus status,
        Instant joinedAt, String email) {
    public MembershipResponse(String userId, CalendarRole role, MembershipStatus status, Instant joinedAt) {
        this(userId, role, status, joinedAt, null);
    }
}

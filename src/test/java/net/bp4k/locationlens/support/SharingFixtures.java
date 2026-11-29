package net.bp4k.locationlens.support;

import java.time.Instant;

import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.CalendarType;
import net.bp4k.locationlens.enums.MembershipStatus;
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;

/**
 * Test-data setup for sharing tests.
 *
 * <p>The sharing API currently only has the read endpoint
 * ({@code GET /api/v1/calendars/{id}/members}), so the invite, accept and
 * remove steps are simulated by writing to the repositories directly. All of
 * these shortcuts are kept here, so that when the real endpoints arrive only
 * the method bodies need to change. Tests call these methods and never touch
 * the repositories themselves. Each method's {@code TODO} names the endpoint
 * meant to replace it.
 */
public final class SharingFixtures {

    private final CalendarRepository calendarRepository;
    private final CalendarMembershipRepository membershipRepository;

    public SharingFixtures(
            CalendarRepository calendarRepository,
            CalendarMembershipRepository membershipRepository) {
        this.calendarRepository = calendarRepository;
        this.membershipRepository = membershipRepository;
    }

    /** Removes all sharing data; call from {@code @BeforeEach}. */
    public void clear() {
        membershipRepository.deleteAllInBatch();
        calendarRepository.deleteAllInBatch();
    }

    /**
     * Creates a group calendar owned by {@code ownerId}.
     *
     * <p>TODO: may be replaced with {@code POST /api/v1/calendars} as
     * {@code ownerId}, which already exists.
     */
    public CalendarEntity createCalendar(String ownerId) {
        return calendarRepository.save(new CalendarEntity(
                ownerId, "Shared calendar", CalendarType.GROUP, "#4285F4"));
    }

    /**
     * Soft-deletes a calendar.
     *
     * <p>TODO: may be replaced with {@code DELETE /api/v1/calendars/{id}} as
     * the owner, which already exists.
     */
    public void deleteCalendar(CalendarEntity calendar) {
        calendar.setDeletedAt(Instant.now());
        calendarRepository.save(calendar);
    }

    /**
     * Invites {@code userId}, leaving the membership {@code PENDING}.
     *
     * <p>TODO: replace with the invite endpoint (for example
     * {@code POST /api/v1/calendars/{id}/members}) once it exists.
     */
    public CalendarMembershipEntity invite(
            CalendarEntity calendar, String userId, CalendarRole role) {
        return membershipRepository.save(new CalendarMembershipEntity(
                calendar, userId, role, MembershipStatus.PENDING));
    }

    /**
     * Adds {@code userId} as an {@code ACTIVE} member, which is what invite
     * followed by accept should produce.
     *
     * <p>TODO: replace with the invite endpoint followed by the
     * accept-invitation endpoint once they exist.
     */
    public CalendarMembershipEntity addMember(
            CalendarEntity calendar, String userId, CalendarRole role) {
        return membershipRepository.save(new CalendarMembershipEntity(
                calendar, userId, role, MembershipStatus.ACTIVE));
    }

    /**
     * Removes a member by soft-deleting the membership.
     *
     * <p>TODO: replace with the remove-member endpoint (for example
     * {@code DELETE /api/v1/calendars/{id}/members/{userId}}) once it exists.
     */
    public void removeMember(CalendarMembershipEntity membership) {
        membership.setDeletedAt(Instant.now());
        membershipRepository.save(membership);
    }

    /** Reloads a calendar so its persisted timestamps can be compared. */
    public CalendarEntity reload(CalendarEntity calendar) {
        return calendarRepository.findById(calendar.getId()).orElseThrow();
    }
}

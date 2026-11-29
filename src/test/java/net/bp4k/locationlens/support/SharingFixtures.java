package net.bp4k.locationlens.support;

import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Component;

import net.bp4k.locationlens.dto.InviteMemberRequest;
import net.bp4k.locationlens.entity.CalendarEntity;
import net.bp4k.locationlens.entity.CalendarMembershipEntity;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.enums.CalendarType;
import net.bp4k.locationlens.enums.MembershipStatus;
import net.bp4k.locationlens.repository.CalendarMembershipRepository;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.repository.UserRepository;
import net.bp4k.locationlens.service.SharingService;
import net.bp4k.locationlens.service.UserDirectory;

/**
 * Test-data setup for sharing tests. Tests inject this with
 * {@code @Autowired}; it is picked up by component scanning from the test
 * classpath.
 *
 * <p>Where a real operation exists, the fixture uses it: {@link #invite}
 * goes through {@link SharingService#inviteMember}, {@link #removeMember}
 * through {@link SharingService#removeMember}, and {@link #registerUser}
 * through {@link UserDirectory#recordUser}, which is what the provisioning
 * filter calls. Operations without an endpoint yet are simulated by writing
 * to the repositories. Each such method has a {@code TODO} naming the
 * endpoint that should replace it. Tests never touch the repositories
 * themselves, so only the bodies here need to change.
 */
@Component
public class SharingFixtures {

    private final CalendarRepository calendarRepository;
    private final CalendarMembershipRepository membershipRepository;
    private final UserRepository userRepository;
    private final SharingService sharingService;
    private final UserDirectory userDirectory;

    public SharingFixtures(
            CalendarRepository calendarRepository,
            CalendarMembershipRepository membershipRepository,
            UserRepository userRepository,
            SharingService sharingService,
            UserDirectory userDirectory) {
        this.calendarRepository = calendarRepository;
        this.membershipRepository = membershipRepository;
        this.userRepository = userRepository;
        this.sharingService = sharingService;
        this.userDirectory = userDirectory;
    }

    /** Removes all sharing and user data; call from {@code @BeforeEach}. */
    public void clear() {
        membershipRepository.deleteAllInBatch();
        calendarRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    /** The email {@link #invite} registers for {@code userId}. */
    public static String emailOf(String userId) {
        return userId + "@example.com";
    }

    /**
     * Makes {@code userId} known with {@code email}, as if they had made an
     * authenticated API request. This uses the same code path as
     * {@code UserProvisioningFilter}.
     */
    public void registerUser(String userId, String email) {
        userDirectory.recordUser(userId, email);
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
     * Invites {@code userId} as the calendar's owner through the real
     * invite logic, leaving the membership {@code PENDING}. The user is first
     * registered with {@link #emailOf}.
     */
    public CalendarMembershipEntity invite(
            CalendarEntity calendar, String userId, CalendarRole role) {
        registerUser(userId, emailOf(userId));
        sharingService.inviteMember(calendar.getOwnerId(), calendar.getId(),
                new InviteMemberRequest(emailOf(userId), role));
        return membershipRepository
                .findByCalendar_IdAndUserId(calendar.getId(), userId)
                .orElseThrow();
    }

    /**
     * Adds {@code userId} as an {@code ACTIVE} member, which is what invite
     * followed by accept should produce.
     *
     * <p>TODO: replace with {@link #invite} followed by the
     * accept-invitation endpoint once it exists.
     */
    public CalendarMembershipEntity addMember(
            CalendarEntity calendar, String userId, CalendarRole role) {
        return membershipRepository.save(new CalendarMembershipEntity(
                calendar, userId, role, MembershipStatus.ACTIVE));
    }

    /**
     * Removes a member as the calendar's owner, through the real
     * {@link SharingService#removeMember} logic (a soft delete).
     */
    public void removeMember(CalendarMembershipEntity membership) {
        // getId() on the lazy calendar reference does not need a session.
        CalendarEntity calendar = calendarRepository
                .findById(membership.getCalendar().getId())
                .orElseThrow();
        sharingService.removeMember(
                calendar.getOwnerId(), calendar.getId(), membership.getUserId());
    }

    /** The membership row for a user, removed rows included, read fresh. */
    public Optional<CalendarMembershipEntity> findMembership(
            CalendarEntity calendar, String userId) {
        return membershipRepository.findByCalendar_IdAndUserId(
                calendar.getId(), userId);
    }

    /** Number of membership rows for a calendar, removed ones included. */
    public long membershipRowCount(CalendarEntity calendar) {
        return membershipRepository.findAll().stream()
                .filter(row -> row.getCalendar().getId()
                        .equals(calendar.getId()))
                .count();
    }

    /** Reloads a calendar so its persisted timestamps can be compared. */
    public CalendarEntity reload(CalendarEntity calendar) {
        return calendarRepository.findById(calendar.getId()).orElseThrow();
    }
}

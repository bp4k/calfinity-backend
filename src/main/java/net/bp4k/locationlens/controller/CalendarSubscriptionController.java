package net.bp4k.locationlens.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import net.bp4k.locationlens.calendar.ICalendarWriter;
import net.bp4k.locationlens.entity.CalendarSubscription;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.repository.CalendarRepository;
import net.bp4k.locationlens.repository.CalendarSubscriptionRepository;
import net.bp4k.locationlens.service.CalendarPermissionService;
import net.bp4k.locationlens.service.EventOccurrenceSource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class CalendarSubscriptionController {
    private static final String SUBSCRIPTIONS = "/calendars/{calendarId}/subscriptions";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CalendarPermissionService permissions;
    private final CalendarRepository calendars;
    private final CalendarSubscriptionRepository subscriptions;
    private final EventOccurrenceSource occurrences;

    public CalendarSubscriptionController(CalendarPermissionService permissions, CalendarRepository calendars,
            CalendarSubscriptionRepository subscriptions, EventOccurrenceSource occurrences) {
        this.permissions = permissions;
        this.calendars = calendars;
        this.subscriptions = subscriptions;
        this.occurrences = occurrences;
    }

    record Subscription(UUID id, Instant createdAt) { }

    record CreatedSubscription(UUID id, Instant createdAt, String feedPath) { }

    @GetMapping(SUBSCRIPTIONS)
    public List<Subscription> list(@AuthenticationPrincipal Jwt jwt, @PathVariable String calendarId) {
        permissions.requireRole(jwt.getSubject(), calendarId, CalendarRole.OWNER);
        return subscriptions.findAllByCalendarIdOrderByCreatedAtDesc(calendarId).stream()
                .map(subscription -> new Subscription(subscription.getId(), subscription.getCreatedAt()))
                .toList();
    }

    @PostMapping(SUBSCRIPTIONS)
    public ResponseEntity<CreatedSubscription> create(@AuthenticationPrincipal Jwt jwt,
            @PathVariable String calendarId) {
        permissions.requireRole(jwt.getSubject(), calendarId, CalendarRole.OWNER);
        byte[] entropy = new byte[32];
        RANDOM.nextBytes(entropy);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        CalendarSubscription subscription = subscriptions.save(new CalendarSubscription(calendarId, hash(token)));
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(new CreatedSubscription(subscription.getId(), subscription.getCreatedAt(),
                        "calendar-feeds/" + token + ".ics"));
    }

    @DeleteMapping(SUBSCRIPTIONS + "/{subscriptionId}")
    @Transactional
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal Jwt jwt,
            @PathVariable String calendarId, @PathVariable UUID subscriptionId) {
        permissions.requireRole(jwt.getSubject(), calendarId, CalendarRole.OWNER);
        subscriptions.deleteByIdAndCalendarId(subscriptionId, calendarId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping(value = "/calendar-feeds/{token}.ics", produces = "text/calendar;charset=UTF-8")
    public ResponseEntity<String> readFeed(@PathVariable String token) {
        if (!token.matches("[a-zA-Z0-9_-]{43}")) {
            return unavailableFeed();
        }
        var subscription = subscriptions.findByTokenHash(hash(token));
        if (subscription.isEmpty()) {
            return unavailableFeed();
        }
        String calendarId = subscription.get().getCalendarId();
        if (calendars.findByIdAndDeletedAtIsNull(calendarId).isEmpty()) {
            return unavailableFeed();
        }
        var events = occurrences.findOccurrences(calendarId, Instant.MIN, Instant.MAX);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ICalendarWriter.write(events, Instant.now()));
    }

    private static ResponseEntity<String> unavailableFeed() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).build();
    }

    private static String hash(String token) {
        try {
            byte[] bytes = token.getBytes(StandardCharsets.US_ASCII);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }
}

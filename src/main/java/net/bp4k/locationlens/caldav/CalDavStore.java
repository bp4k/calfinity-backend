package net.bp4k.locationlens.caldav;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Small protocol-specific store; events and permissions remain owned by their existing services. */
@Repository
public class CalDavStore {
    private final JdbcTemplate jdbc;
    public CalDavStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Credential(String id, Instant createdAt) { }
    public record Created(String id, Instant createdAt, String password, String serverPath) { }
    public record ObjectData(String name, String eventId, String uid, String data, long version) { }

    public List<Credential> credentials(String user) {
        return jdbc.query("SELECT id, created_at FROM caldav_credentials WHERE user_id=? ORDER BY created_at",
                (rs, n) -> new Credential(rs.getString(1), rs.getTimestamp(2).toInstant()), user);
    }
    public Created createCredential(String user) {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String password = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String id = UUID.randomUUID().toString();
        Instant now = Instant.now();
        jdbc.update("INSERT INTO caldav_credentials(id,user_id,password_hash,created_at) VALUES(?,?,?,?)",
                id, user, hash(password), java.sql.Timestamp.from(now));
        return new Created(id, now, password, "/caldav/");
    }
    public void revoke(String user, String id) {
        jdbc.update("DELETE FROM caldav_credentials WHERE id=? AND user_id=?", id, user);
    }
    public Optional<String> authenticate(String id, String password) {
        if (!id.matches("[a-f0-9-]{36}") || !password.matches("[A-Za-z0-9_-]{43}")) return Optional.empty();
        return jdbc.query("SELECT user_id FROM caldav_credentials WHERE id=? AND password_hash=?",
                (rs, n) -> rs.getString(1), id, hash(password)).stream().findFirst();
    }
    public List<ObjectData> objects(String calendar) {
        return jdbc.query("SELECT name,event_id,uid,data,event_version FROM caldav_objects WHERE calendar_id=?",
                (rs, n) -> new ObjectData(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5)), calendar);
    }
    public void save(String calendar, ObjectData object) {
        jdbc.update("DELETE FROM caldav_objects WHERE calendar_id=? AND name=?", calendar, object.name());
        jdbc.update("INSERT INTO caldav_objects(calendar_id,name,event_id,uid,data,event_version) VALUES(?,?,?,?,?,?)",
                calendar, object.name(), object.eventId(), object.uid(), object.data(), object.version());
    }
    public void lockCalendar(String calendar) {
        jdbc.queryForObject("SELECT id FROM calendars WHERE id=? FOR UPDATE", String.class, calendar);
    }
    public void removeDeletedUid(String calendar, String uid) {
        jdbc.update("DELETE FROM caldav_objects WHERE calendar_id=? AND uid=? AND event_id IN (SELECT id FROM events WHERE status='DELETED')", calendar, uid);
    }
    public static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
}

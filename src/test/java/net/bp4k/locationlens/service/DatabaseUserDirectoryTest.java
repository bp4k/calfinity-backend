package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import net.bp4k.locationlens.repository.UserRepository;

/**
 * Tests of the users table behind {@link UserDirectory}. Test IDs U1 to U6
 * match the approved plan. These tests read {@link UserRepository} directly
 * because the table itself is what is under test.
 */
@SpringBootTest
class DatabaseUserDirectoryTest {

    @Autowired
    private UserDirectory userDirectory;

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        userRepository.deleteAllInBatch();
    }

    private String storedEmail(String userId) {
        return userRepository.findById(userId).orElseThrow().getEmail();
    }

    // U1
    @Test
    void newUserIsStoredWithLowercasedEmail() {
        userDirectory.recordUser("bob", "Bob@Example.com");
        assertEquals("bob@example.com", storedEmail("bob"));
    }

    // U2
    @Test
    void changedEmailIsUpdated() {
        userDirectory.recordUser("bob", "bob@example.com");
        userDirectory.recordUser("bob", "robert@example.com");
        assertEquals("robert@example.com", storedEmail("bob"));
        assertEquals(1, userRepository.count());
    }

    // U3
    @Test
    void nullOrBlankEmailIsStoredAsNull() {
        userDirectory.recordUser("bob", null);
        assertNull(storedEmail("bob"));

        userDirectory.recordUser("alice", "alice@example.com");
        userDirectory.recordUser("alice", "   ");
        assertNull(storedEmail("alice"));
    }

    // U4
    @Test
    void emailMovesToTheNewestUserWhoLogsInWithIt() {
        userDirectory.recordUser("old-account", "bob@example.com");
        userDirectory.recordUser("new-account", "bob@example.com");

        assertEquals("bob@example.com", storedEmail("new-account"));
        assertNull(storedEmail("old-account"));
        assertEquals(Optional.of("new-account"),
                userDirectory.findUserIdByEmail("bob@example.com"));
    }

    // U5
    @Test
    void lookupIgnoresCaseAndSpaces() {
        userDirectory.recordUser("bob", "bob@example.com");
        assertEquals(Optional.of("bob"),
                userDirectory.findUserIdByEmail("  BOB@example.COM "));
    }

    // U6
    @Test
    void unknownEmailIsEmpty() {
        assertEquals(Optional.empty(),
                userDirectory.findUserIdByEmail("nobody@example.com"));
    }
}

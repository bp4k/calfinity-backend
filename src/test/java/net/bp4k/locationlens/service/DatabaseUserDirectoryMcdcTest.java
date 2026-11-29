package net.bp4k.locationlens.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import net.bp4k.locationlens.entity.UserEntity;
import net.bp4k.locationlens.repository.UserRepository;

/**
 * White-box MC/DC tests for {@link DatabaseUserDirectory#recordUser}.
 * Labels (R-D1 to R-D5) match the {@code // R-Dn} comments in the class.
 *
 * <p>The repository is mocked so each test can check which reads and
 * writes happen. That matters for R4: with a real database, skipping the
 * early return would cause no visible change, because Hibernate does not
 * write an unchanged row anyway. The real database behaviour is covered by
 * {@code DatabaseUserDirectoryTest}.
 *
 * <pre>
 * Test | Decision        | Values                | Outcome                    | Shows
 * -----+-----------------+-----------------------+----------------------------+-----------------
 * R1   | R-D1            | A=T B=-               | new user, email null       | A (R1/R3)
 * R2   | R-D1            | A=F B=T               | new user, email null       | B (R2/R3)
 * R3   | R-D1..R-D5      | A=F B=F P=F N=T H=F G=F | new user with email      | baseline
 * R4   | R-D2            | P=T Q=T               | early return, no write     | P (R3/R4), Q (R4/R5)
 * R5   | R-D2, R-D5      | P=T Q=F G=T           | existing user updated      | G (R5/R3)
 * R6   | R-D3            | N=F (existing user)   | no holder lookup; cleared  | N (R6/R5)
 * R7   | R-D4            | H=T                   | holder cleared, new owns it| H (R7/R3)
 * </pre>
 */
class DatabaseUserDirectoryMcdcTest {

    private UserRepository userRepository;
    private DatabaseUserDirectory directory;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        directory = new DatabaseUserDirectory(userRepository);
        // Mockito returns Optional.empty() for both lookups by default:
        // no stored user and no holder of the email.
    }

    private UserEntity savedUser() {
        ArgumentCaptor<UserEntity> saved = ArgumentCaptor.forClass(UserEntity.class);
        verify(userRepository).save(saved.capture());
        return saved.getValue();
    }

    /** R1. R-D1: A=T (null email), B not evaluated, so stored as null. */
    @Test
    void r1_rd1_nullEmail() {
        directory.recordUser("bob", null);
        assertNull(savedUser().getEmail());
        verify(userRepository, never()).findByEmail(any());
    }

    /** R2. R-D1: A=F, B=T (blank email), so stored as null. */
    @Test
    void r2_rd1_blankEmail() {
        directory.recordUser("bob", "   ");
        assertNull(savedUser().getEmail());
    }

    /**
     * R3. Baseline: a new user (P=F, G=F) with an email (N=T) nobody else
     * holds (H=F), so a new row is created with the lowercased email.
     */
    @Test
    void r3_baseline_newUserWithEmail() {
        directory.recordUser("bob", " Bob@Example.com ");
        UserEntity saved = savedUser();
        assertEquals("bob", saved.getId());
        assertEquals("bob@example.com", saved.getEmail());
        verify(userRepository, never()).saveAndFlush(any());
    }

    /**
     * R4. R-D2: P=T, Q=T (stored and unchanged), so the method returns early
     * with no further reads or writes. Pair for P: R3. Pair for Q: R5.
     */
    @Test
    void r4_rd2_unchangedUserIsNotWritten() {
        when(userRepository.findById("bob"))
                .thenReturn(Optional.of(new UserEntity("bob", "bob@example.com")));
        directory.recordUser("bob", "Bob@Example.com");
        verify(userRepository, never()).save(any());
        verify(userRepository, never()).findByEmail(any());
    }

    /**
     * R5. R-D2: P=T, Q=F (email changed). R-D5: G=T, so the stored row is
     * updated rather than a new one created.
     */
    @Test
    void r5_rd2_changedEmailUpdatesExistingUser() {
        UserEntity stored = new UserEntity("bob", "old@example.com");
        when(userRepository.findById("bob")).thenReturn(Optional.of(stored));
        directory.recordUser("bob", "new@example.com");
        UserEntity saved = savedUser();
        assertEquals(stored, saved);
        assertEquals("new@example.com", saved.getEmail());
    }

    /**
     * R6. R-D3: N=F. The existing user's token has no email any more, so no
     * holder lookup happens and the stored email is cleared. Pair for N: R5.
     */
    @Test
    void r6_rd3_existingUserEmailCleared() {
        UserEntity stored = new UserEntity("bob", "bob@example.com");
        when(userRepository.findById("bob")).thenReturn(Optional.of(stored));
        directory.recordUser("bob", null);
        verify(userRepository, never()).findByEmail(any());
        assertNull(savedUser().getEmail());
    }

    /**
     * R7. R-D4: H=T. Another account holds the email, so its email is
     * cleared and flushed first, then the new user takes it. Pair for H: R3.
     */
    @Test
    void r7_rd4_emailMovesFromHolder() {
        UserEntity holder = new UserEntity("old-account", "bob@example.com");
        when(userRepository.findByEmail("bob@example.com"))
                .thenReturn(Optional.of(holder));
        directory.recordUser("new-account", "bob@example.com");
        assertNull(holder.getEmail());
        verify(userRepository).saveAndFlush(holder);
        assertEquals("bob@example.com", savedUser().getEmail());
    }
}

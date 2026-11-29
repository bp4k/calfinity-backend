package net.bp4k.locationlens.service;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import net.bp4k.locationlens.entity.UserEntity;
import net.bp4k.locationlens.repository.UserRepository;

/**
 * {@link UserDirectory} backed by the {@code users} table. Rows are written
 * by {@code UserProvisioningFilter} on each authenticated API request, so a
 * user who has never used the API is unknown here.
 *
 * <p>Decisions in {@link #recordUser} (MC/DC labels, covered by
 * {@code DatabaseUserDirectoryMcdcTest}):
 * <ul>
 *   <li>R-D1: {@code A || B}, where A = {@code email == null} and
 *       B = {@code email.isBlank()}</li>
 *   <li>R-D2: {@code P && Q}, where P = user already stored and
 *       Q = stored email equals the new one</li>
 *   <li>R-D3: N = {@code normalized != null}</li>
 *   <li>R-D4: H = another account holds the email</li>
 *   <li>R-D5: G = user already stored ({@code orElseGet})</li>
 * </ul>
 */
@Service
public class DatabaseUserDirectory implements UserDirectory {

    private final UserRepository userRepository;

    public DatabaseUserDirectory(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> findUserIdByEmail(String email) {
        return userRepository.findByEmail(normalize(email))
                .map(UserEntity::getId);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Writes only when something changed, so the per-request cost is
     * normally a single read by primary key.
     */
    @Override
    @Transactional
    public void recordUser(String userId, String email) {
        // R-D1: A = email == null, B = email.isBlank(); null when A || B
        String normalized = email == null || email.isBlank()
                ? null
                : normalize(email);

        Optional<UserEntity> existing = userRepository.findById(userId);
        // R-D2: P = user stored, Q = email unchanged; return early when P && Q
        if (existing.isPresent()
                && Objects.equals(existing.get().getEmail(), normalized)) {
            return; // Nothing changed: the common case.
        }

        // R-D3: N = normalized != null; look for a holder only when N
        if (normalized != null) {
            // R-D4: H = another account holds the email; clear it when H.
            // Another account holds this email (for example, a Keycloak
            // user deleted and re-created). The newest login keeps it. The
            // flush releases the unique value before this user takes it.
            userRepository.findByEmail(normalized)
                    .ifPresent(holder -> {
                        holder.setEmail(null);
                        userRepository.saveAndFlush(holder);
                    });
        }

        // R-D5: G = user stored; update it when G, else create one
        UserEntity user = existing.orElseGet(
                () -> new UserEntity(userId, null));
        user.setEmail(normalized);
        userRepository.save(user);
    }

    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}

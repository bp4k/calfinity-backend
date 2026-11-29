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
        String normalized = email == null || email.isBlank()
                ? null
                : normalize(email);

        Optional<UserEntity> existing = userRepository.findById(userId);
        if (existing.isPresent()
                && Objects.equals(existing.get().getEmail(), normalized)) {
            return; // Nothing changed: the common case.
        }

        if (normalized != null) {
            // Another account holds this email (for example, a Keycloak
            // user deleted and re-created). The newest login keeps it. The
            // flush releases the unique value before this user takes it.
            userRepository.findByEmail(normalized)
                    .ifPresent(holder -> {
                        holder.setEmail(null);
                        userRepository.saveAndFlush(holder);
                    });
        }

        UserEntity user = existing.orElseGet(
                () -> new UserEntity(userId, null));
        user.setEmail(normalized);
        userRepository.save(user);
    }

    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}

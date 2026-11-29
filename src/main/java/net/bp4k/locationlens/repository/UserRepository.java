package net.bp4k.locationlens.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import net.bp4k.locationlens.entity.UserEntity;

public interface UserRepository extends JpaRepository<UserEntity, String> {

    /** Emails are stored lowercased, so pass a lowercased email. */
    Optional<UserEntity> findByEmail(String email);
}

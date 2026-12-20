package com.gunasotrack.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    /** Emails are stored in lower case: pass {@link User#normaliseEmail(String)} output. */
    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);
}

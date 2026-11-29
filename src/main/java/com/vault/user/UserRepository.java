package com.vault.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** Spring Data writes the SQL for these from the method names. */
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    Optional<User> findByPhone(String phone);

    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);
}

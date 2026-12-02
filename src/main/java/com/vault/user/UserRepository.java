package com.vault.user;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

/** Spring Data writes the SQL for these from the method names. */
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    Optional<User> findByPhone(String phone);

    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);

    /** Name, email or phone contains the (lower-case) text. */
    @Query("""
            select u from User u
            where lower(u.fullName) like concat('%', :text, '%')
               or u.email like concat('%', :text, '%')
               or u.phone like concat('%', :text, '%')""")
    Page<User> search(String text, Pageable pageable);

    /** Name contains the (lower-case) text. The public demo searches by name only. */
    @Query("select u from User u where lower(u.fullName) like concat('%', :text, '%')")
    Page<User> searchByName(String text, Pageable pageable);
}

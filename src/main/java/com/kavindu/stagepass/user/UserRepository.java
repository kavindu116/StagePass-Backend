package com.kavindu.stagepass.user;

import com.kavindu.stagepass.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    // matches the DB's unique index on lower(email)
    @Query("select u from User u where lower(u.email) = lower(:email)")
    Optional<User> findByEmailIgnoreCase(@Param("email") String email);

    /** Google's "sub" claim - stable for a Google account even if its email changes. */
    Optional<User> findByProviderId(String providerId);
}

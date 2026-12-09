package com.rideshare.rideservice.repository;

import com.rideshare.rideservice.model.UserAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {
    Optional<UserAccount> findByGoogleSubject(String googleSubject);
}

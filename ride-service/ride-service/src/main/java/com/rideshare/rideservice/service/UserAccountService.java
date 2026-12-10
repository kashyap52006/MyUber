package com.rideshare.rideservice.service;

import com.rideshare.rideservice.model.UserAccount;
import com.rideshare.rideservice.model.UserRole;
import com.rideshare.rideservice.repository.UserAccountRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UserAccountService {

    private final UserAccountRepository userAccountRepository;

    public UserAccountService(UserAccountRepository userAccountRepository) {
        this.userAccountRepository = userAccountRepository;
    }

    @Transactional
    public UserAccount getOrCreate(OidcUser principal) {
        return userAccountRepository.findByGoogleSubject(principal.getSubject())
                .orElseGet(() -> userAccountRepository.save(new UserAccount(
                        principal.getSubject(),
                        principal.getEmail(),
                        principal.getFullName()
                )));
    }

    @Transactional
    public UserAccount selectRole(OidcUser principal, UserRole role) {
        UserAccount user = getOrCreate(principal);
        if (user.getRole() != null && user.getRole() != role) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The account role has already been selected"
            );
        }
        user.setRole(role);
        return userAccountRepository.save(user);
    }

    @Transactional
    public UserAccount requireRole(OidcUser principal, UserRole requiredRole) {
        UserAccount user = getOrCreate(principal);
        if (user.getRole() != requiredRole) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "This action requires the " + requiredRole + " role"
            );
        }
        return user;
    }
}

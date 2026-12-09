package com.rideshare.rideservice.service;

import com.rideshare.rideservice.model.UserRole;
import com.rideshare.rideservice.repository.UserAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class UserAccountServiceTests {

    private final UserAccountRepository userAccountRepository;
    private UserAccountService userAccountService;

    @Autowired
    UserAccountServiceTests(UserAccountRepository userAccountRepository) {
        this.userAccountRepository = userAccountRepository;
    }

    @BeforeEach
    void setUp() {
        userAccountService = new UserAccountService(userAccountRepository);
    }

    @Test
    void createsAccountAndKeepsTheInitialRole() {
        OidcUser principal = principal();

        assertThat(userAccountService.getOrCreate(principal).getRole()).isNull();
        assertThat(userAccountService.selectRole(principal, UserRole.RIDER).getRole())
                .isEqualTo(UserRole.RIDER);

        assertThatThrownBy(() -> userAccountService.selectRole(principal, UserRole.DRIVER))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT)
                );
        assertThat(userAccountRepository.findByGoogleSubject(principal.getSubject()))
                .get()
                .extracting(account -> account.getRole())
                .isEqualTo(UserRole.RIDER);
    }

    private OidcUser principal() {
        Instant issuedAt = Instant.now();
        OidcIdToken idToken = new OidcIdToken(
                "test-token",
                issuedAt,
                issuedAt.plusSeconds(60),
                Map.of(
                        "sub", "google-subject-1",
                        "email", "rider@example.com",
                        "name", "Test Rider"
                )
        );
        return new DefaultOidcUser(
                List.of(new SimpleGrantedAuthority("ROLE_USER")),
                idToken
        );
    }
}

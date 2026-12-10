package com.rideshare.rideservice.service;

import com.rideshare.rideservice.model.UserRole;
import com.rideshare.rideservice.model.UserAccount;
import com.rideshare.rideservice.repository.UserAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.server.ResponseStatusException;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserAccountServiceTests {

    @Mock
    private UserAccountRepository userAccountRepository;

    private AtomicReference<UserAccount> storedAccount;
    private UserAccountService userAccountService;

    @BeforeEach
    void setUp() {
        storedAccount = new AtomicReference<>();
        when(userAccountRepository.findByGoogleSubject(anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(storedAccount.get()));
        when(userAccountRepository.save(any())).thenAnswer(invocation -> {
            UserAccount account = invocation.getArgument(0);
            storedAccount.set(account);
            return account;
        });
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
        assertThat(storedAccount.get().getRole()).isEqualTo(UserRole.RIDER);
    }

    @Test
    void roleGuardRejectsAnAccountThatIsNotADriver() {
        OidcUser principal = principal();
        userAccountService.selectRole(principal, UserRole.RIDER);

        assertThatThrownBy(() -> userAccountService.requireRole(principal, UserRole.DRIVER))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN)
                );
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

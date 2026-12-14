package com.rideshare.rideservice.e2e;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rideshare.rideservice.dto.RideUpdateNotification;
import com.rideshare.rideservice.event.DriverOffer;
import com.rideshare.rideservice.event.RideDispatchEvent;
import com.rideshare.rideservice.event.RideRequestedEvent;
import com.rideshare.rideservice.model.RideOffer;
import com.rideshare.rideservice.model.RideOfferStatus;
import com.rideshare.rideservice.model.UserAccount;
import com.rideshare.rideservice.model.UserRole;
import com.rideshare.rideservice.repository.RideOfferRepository;
import com.rideshare.rideservice.repository.RideRepository;
import com.rideshare.rideservice.repository.UserAccountRepository;
import com.rideshare.rideservice.service.RideEventStreamService;
import com.rideshare.rideservice.service.RideService;
import com.rideshare.rideservice.service.UserAccountService;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RideFlowIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private RideRepository rideRepository;

    @Autowired
    private RideOfferRepository rideOfferRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private UserAccountService userAccountService;

    @Autowired
    private RideService rideService;

    @MockitoBean
    private KafkaTemplate<String, RideRequestedEvent> kafkaTemplate;

    @MockitoBean
    private RideEventStreamService rideEventStreamService;

    private OidcUser rider;
    private OidcUser driver;
    private OidcUser otherDriver;
    private UserAccount riderAccount;
    private UserAccount driverAccount;
    private UserAccount otherDriverAccount;

    @BeforeEach
    void setUp() {
        rideOfferRepository.deleteAll();
        rideRepository.deleteAll();
        userAccountRepository.deleteAll();

        rider = principal("google-rider", "rider@example.com", "Rider");
        driver = principal("google-driver", "driver@example.com", "Driver");
        otherDriver = principal("google-other-driver", "other-driver@example.com", "Other Driver");
        riderAccount = userAccountService.selectRole(rider, UserRole.RIDER);
        driverAccount = userAccountService.selectRole(driver, UserRole.DRIVER);
        otherDriverAccount = userAccountService.selectRole(otherDriver, UserRole.DRIVER);

        when(kafkaTemplate.send(anyString(), anyString(), any(RideRequestedEvent.class)))
                .thenReturn(CompletableFuture.completedFuture(
                        new SendResult<>(null, (RecordMetadata) null)
                ));
    }

    @Test
    void riderAndDriverCompleteRideRequestOfferOtpAndCompletionOverHttp() throws Exception {
        String rideRequest = """
                {
                  "pickupLatitude": 37.5,
                  "pickupLongitude": -122.2,
                  "pickupAddress": "Current location",
                  "dropLatitude": 37.6,
                  "dropLongitude": -122.3,
                  "dropAddress": "Central Station"
                }
                """;

        MvcResult requestResult = mockMvc.perform(post("/api/v1/rides/request")
                        .with(oidcLogin().oidcUser(rider))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rideRequest))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.riderId").value(riderAccount.getId().toString()))
                .andExpect(jsonPath("$.status").value("MATCHING"))
                .andReturn();
        String rideId = objectMapper.readTree(requestResult.getResponse().getContentAsString())
                .get("id").asText();

        verify(kafkaTemplate).send(
                org.mockito.ArgumentMatchers.eq("ride.requested"),
                org.mockito.ArgumentMatchers.eq(rideId),
                any(RideRequestedEvent.class)
        );

        rideService.processDispatch(new RideDispatchEvent(rideId, List.of(
                new DriverOffer(driverAccount.getId().toString(), 37.51, -122.21, 1.1),
                new DriverOffer(otherDriverAccount.getId().toString(), 37.52, -122.22, 2.2)
        )));

        mockMvc.perform(get("/api/v1/drivers/me/offers")
                        .with(oidcLogin().oidcUser(driver)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rideId").value(rideId))
                .andExpect(jsonPath("$[0].pickupAddress").value("Current location"));

        mockMvc.perform(get("/api/v1/drivers/me/offers")
                        .with(oidcLogin().oidcUser(otherDriver)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rideId").value(rideId));

        mockMvc.perform(post("/api/v1/rides/{rideId}/accept", rideId)
                        .with(oidcLogin().oidcUser(driver))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.driverId").value(driverAccount.getId().toString()))
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        assertThat(rideOfferRepository.findByRideIdAndDriverId(
                rideId,
                otherDriverAccount.getId().toString()
        )).get().extracting(RideOffer::getStatus).isEqualTo(RideOfferStatus.EXPIRED);

        org.mockito.ArgumentCaptor<RideUpdateNotification> notificationCaptor =
                org.mockito.ArgumentCaptor.forClass(RideUpdateNotification.class);
        verify(rideEventStreamService).sendRideUpdate(
                org.mockito.ArgumentMatchers.eq(riderAccount.getId().toString()),
                notificationCaptor.capture()
        );
        String otp = notificationCaptor.getValue().startOtp();
        assertThat(otp).matches("\\d{6}");

        mockMvc.perform(post("/api/v1/rides/{rideId}/accept", rideId)
                        .with(oidcLogin().oidcUser(otherDriver))
                        .with(csrf()))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/rides/{rideId}/start", rideId)
                        .with(oidcLogin().oidcUser(driver))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"otp\":\"111111\"}"))
                .andExpect(status().isBadRequest());
        assertThat(rideRepository.findById(rideId).orElseThrow().getOtpFailedAttempts())
                .isEqualTo(1);

        mockMvc.perform(post("/api/v1/rides/{rideId}/start", rideId)
                        .with(oidcLogin().oidcUser(driver))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("otp", otp))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RIDE_STARTED"));

        mockMvc.perform(post("/api/v1/rides/{rideId}/complete", rideId)
                        .with(oidcLogin().oidcUser(rider))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(get("/api/v1/rides/mine")
                        .with(oidcLogin().oidcUser(rider)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(rideId))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"));
    }

    @Test
    void driverRoleCannotRequestRideAndRiderRoleCannotAcceptOffer() throws Exception {
        String rideRequest = """
                {
                  "pickupLatitude": 37.5,
                  "pickupLongitude": -122.2,
                  "pickupAddress": "Current location",
                  "dropLatitude": 37.6,
                  "dropLongitude": -122.3,
                  "dropAddress": "Central Station"
                }
                """;

        mockMvc.perform(post("/api/v1/rides/request")
                        .with(oidcLogin().oidcUser(driver))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rideRequest))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/rides/not-a-ride/accept")
                        .with(oidcLogin().oidcUser(rider))
                        .with(csrf()))
                .andExpect(status().isForbidden());
    }

    private OidcUser principal(String subject, String email, String name) {
        Instant issuedAt = Instant.now();
        OidcIdToken idToken = new OidcIdToken(
                "test-token-" + subject,
                issuedAt,
                issuedAt.plusSeconds(60),
                Map.of("sub", subject, "email", email, "name", name)
        );
        return new DefaultOidcUser(
                List.of(new SimpleGrantedAuthority("ROLE_USER")),
                idToken
        );
    }
}

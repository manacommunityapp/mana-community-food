package com.manacommunity.api;

import com.intuit.karate.junit5.Karate;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.notification.NotificationClient;
import com.manacommunity.common.security.JwtTokenProvider;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class FoodKarateTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private CommunityRepository communities;

    @Autowired
    private AppUserRepository users;

    @MockitoBean
    private NotificationClient notificationClient;

    @Karate.Test
    Karate foodApi() {
        long ts = System.nanoTime() % 1_000_000_000L;
        Community own = communities.save(Community.builder().name("Food Karate Own " + ts).type("APARTMENT").active(true).build());
        AppUser resident = users.save(AppUser.builder()
                .email("karate_res_" + ts + "@food.test")
                .fullName("Food Karate Resident")
                .passwordHash("x")
                .role("MEMBER")
                .isActive(true)
                .gender("OTHER")
                .phone("9" + ts)
                .dateOfBirth(LocalDate.of(1992, 1, 1))
                .community(own)
                .build());
        AppUser admin = users.save(AppUser.builder()
                .email("karate_adm_" + ts + "@food.test")
                .fullName("Food Karate Admin")
                .passwordHash("x")
                .role("ADMIN")
                .isActive(true)
                .gender("OTHER")
                .phone("8" + ts)
                .dateOfBirth(LocalDate.of(1990, 1, 1))
                .community(own)
                .build());

        System.setProperty("karate.baseUrl", "http://localhost:" + port);
        System.setProperty("karate.communityId", String.valueOf(own.getId()));
        System.setProperty("karate.residentToken", jwtTokenProvider.generateToken(resident));
        System.setProperty("karate.adminToken", jwtTokenProvider.generateToken(admin));

        return Karate.run("classpath:karate/food.feature");
    }
}

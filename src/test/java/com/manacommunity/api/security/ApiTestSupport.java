package com.manacommunity.api.security;

import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.notification.NotificationClient;
import com.manacommunity.common.security.JwtTokenProvider;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicLong;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sends real JWTs through the real security chain. Not transactional on purpose: commits and rollbacks
 * behave as they do in production, so every test seeds its own communities and users.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
abstract class ApiTestSupport {

    protected static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 1_000_000_000L);

    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider tokens;
    @Autowired AppUserRepository users;
    @Autowired CommunityRepository communities;
    /** Never contacts a real notification service; delivery fails unless a test says otherwise. */
    @MockitoBean NotificationClient notificationClient;

    protected Community community() {
        return communities.save(Community.builder().name("C" + SEQ.incrementAndGet()).type("APARTMENT").active(true).build());
    }

    protected AppUser user(String role, Community community) {
        long n = SEQ.incrementAndGet();
        return users.save(AppUser.builder().email("u" + n + "@food.test").fullName("User " + n).passwordHash("x")
                .role(role).isActive(true).gender("OTHER").phone("9" + n)
                .dateOfBirth(LocalDate.of(1990, 1, 1)).community(community).build());
    }

    protected ResultActions get(String path, AppUser as, int expected) throws Exception {
        return call(HttpMethod.GET, path, as, null, expected);
    }

    protected ResultActions post(String path, AppUser as, String body, int expected) throws Exception {
        return call(HttpMethod.POST, path, as, body, expected);
    }

    protected ResultActions call(HttpMethod method, String path, AppUser as, String body, int expected) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path);
        if (as != null) builder.header("Authorization", "Bearer " + tokens.generateToken(as));
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(builder).andExpect(status().is(expected));
    }
}

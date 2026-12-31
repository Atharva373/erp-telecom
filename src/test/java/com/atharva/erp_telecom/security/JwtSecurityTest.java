package com.atharva.erp_telecom.security;

import com.atharva.erp_telecom.iam.service.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The signing key comes from config and must be long enough; the filter only turns token problems into 401s. */
class JwtSecurityTest {

    private static final String KEY = "k".repeat(JwtUtils.MIN_SECRET_BYTES);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsMissingOrShortSecret() {
        assertThatThrownBy(() -> new JwtUtils("too-short")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtUtils(null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void tokenFromOneKeyFailsUnderAnother() throws Exception {
        UserDetails demo = User.withUsername("demo").password("x").authorities(List.of()).build();
        String token = new JwtUtils(KEY).generateToken(demo);

        MockHttpServletResponse response = run(new JwtUtils("z".repeat(64)), demo, token, (req, res) -> { });

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void errorAfterAuthenticationIsNotReportedAs401() throws Exception {
        JwtUtils jwt = new JwtUtils(KEY);
        UserDetails demo = User.withUsername("demo").password("x").authorities(List.of()).build();
        String token = jwt.generateToken(demo);
        FilterChain failingController = (req, res) -> { throw new ServletException("database down"); };

        assertThatThrownBy(() -> run(jwt, demo, token, failingController))
                .isInstanceOf(ServletException.class)
                .hasMessage("database down");
    }

    @Test
    void validTokenAuthenticatesAndContinues() throws Exception {
        JwtUtils jwt = new JwtUtils(KEY);
        UserDetails demo = User.withUsername("demo").password("x").authorities(List.of()).build();
        boolean[] reached = {false};

        MockHttpServletResponse response = run(jwt, demo, jwt.generateToken(demo), (req, res) -> reached[0] = true);

        assertThat(reached[0]).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("demo");
    }

    private MockHttpServletResponse run(JwtUtils jwt, UserDetails user, String token, FilterChain chain) throws Exception {
        UserService users = mock(UserService.class);
        when(users.loadUserByUsername(user.getUsername())).thenReturn(user);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/orders");
        request.setServletPath("/orders");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        new JwtAuthenticationFilter(jwt, users).doFilter(request, response, chain);
        return response;
    }
}

package vn.fitora.bootstrap.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = SecurityConfigurationTest.ProtectedController.class)
@Import(SecurityConfiguration.class)
class SecurityConfigurationTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    org.springframework.security.oauth2.jwt.JwtDecoder jwtDecoder;
    @Autowired
    private MockMvc mvc;

    @Test
    void anonymousRequestsCannotAccessApplicationEndpoints() throws Exception {
        mvc.perform(get("/test/protected")).andExpect(status().isUnauthorized());
    }

    @Test
    void authenticationAloneDoesNotBypassDenyByDefault() throws Exception {
        mvc.perform(get("/test/protected").with(user("test")))
                .andExpect(status().isForbidden());
    }

    @Test
    void swaggerUiAndSpecAreDeniedWhenDisabledByDefault() throws Exception {
        mvc.perform(get("/swagger-ui.html")).andExpect(status().isUnauthorized());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isUnauthorized());
        mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isUnauthorized());
        mvc.perform(get("/openapi/fitora.yaml")).andExpect(status().isUnauthorized());
        mvc.perform(get("/openapi/fitora.yaml").with(user("test"))).andExpect(status().isForbidden());
    }

    @Test
    void prometheusEndpointIsDeniedOnPublicApiPort() throws Exception {
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").with(user("test"))).andExpect(status().isForbidden());
    }

    @RestController
    static class ProtectedController {
        @GetMapping("/test/protected")
        String protectedEndpoint() {
            return "should not be exposed";
        }
    }
}

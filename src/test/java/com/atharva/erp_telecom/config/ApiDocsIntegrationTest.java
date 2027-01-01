package com.atharva.erp_telecom.config;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The API page works without a login. An old springdoc version once gave a 500 here, and nothing noticed. */
@Testcontainers(disabledWithoutDocker = true)
@DirtiesContext
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "photon.usage.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
class ApiDocsIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired MockMvc mvc;

    @Test
    void theDescriptionHasEveryModuleAndOnlyLoginAndRegisterAreOpen() throws Exception {
        String json = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.loginToken.scheme").value("bearer"))
                .andExpect(jsonPath("$.paths['/users/login'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/users/register'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/reports/balance-sheet'].get.tags[0]").value("8 Financial reports"))
                .andReturn().getResponse().getContentAsString();
        List<String> tags = JsonPath.read(json, "$.paths.*.*.tags[*]");
        assertThat(tags.stream().distinct().sorted().toList()).hasSize(9).allMatch(tag -> tag.matches("[1-9] .+"));
        List<Map<String, Object>> open = JsonPath.read(json, "$.paths.*.*[?(@.security)]");
        assertThat(open).hasSize(2);
    }

    @Test
    void reportsWithRowsOfTheSameNameAreDescribedApart() throws Exception {
        String json = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        Map<String, Object> schemas = JsonPath.read(json, "$.components.schemas");
        assertThat(schemas.keySet().stream().filter(name -> name.startsWith("com.atharva.erp_telecom.reports.")
                && name.endsWith("Service.Row"))).hasSize(3);
    }

    @Test
    void thePageOpensWithoutALogin() throws Exception {
        mvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        mvc.perform(get("/customers/1")).andExpect(status().isUnauthorized());
    }
}

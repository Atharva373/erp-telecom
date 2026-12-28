package com.atharva.erp_telecom.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

/** The API page at /swagger-ui.html: endpoints grouped by module, and an Authorize button for the login token. */
@Configuration
public class ApiDocsConfig {

    private static final String LOGIN_TOKEN = "loginToken";
    private static final List<String> WITHOUT_TOKEN = List.of("login", "register");

    /** Package of the controller to the name of its group. */
    private static final Map<String, String> GROUPS = Map.of(
            "iam", "1 Login and users",
            "crm", "2 Customers",
            "salesorder", "3 Products, orders and subscriptions",
            "usage", "4 Usage",
            "billing", "5 Billing and revenue",
            "receivables", "6 Payments and receivables",
            "accounting", "7 Ledger",
            "finance", "7 Ledger",
            "reports", "8 Financial reports",
            "reconciliation", "9 Reconciliation");

    @Bean
    OpenAPI apiDescription() {
        return new OpenAPI()
                .info(new Info().title("PhotonERP").version("v2").description("""
                        Billing and finance for telecom providers. Send POST /users/login, copy the token from the \
                        answer, and paste it under Authorize."""))
                .components(new Components().addSecuritySchemes(LOGIN_TOKEN,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(LOGIN_TOKEN));
    }

    @Bean
    GlobalOperationCustomizer groupByModule() {
        return (operation, handler) -> {
            String module = handler.getBeanType().getPackageName().replace("com.atharva.erp_telecom.", "").split("\\.")[0];
            operation.setTags(List.of(GROUPS.getOrDefault(module, module)));
            if (module.equals("iam") && WITHOUT_TOKEN.contains(handler.getMethod().getName())) {
                operation.setSecurity(List.of());
            }
            return operation;
        };
    }
}

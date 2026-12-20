package com.finflow.commerce.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI at {@code /v3/api-docs}, Swagger UI at {@code /swagger-ui.html}; every operation uses the identity access JWT.
 */
@Configuration
public class OpenApiConfig {

    static final String BEARER = "bearerAuth";

    @Bean
    OpenAPI commerceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("FinFlow commerce-service")
                        .version("v1")
                        .description("Catalogue, cart, coupons, orders and returns. Payments are captured from the "
                                + "customer's wallet via wallet-service. Customer endpoints need commerce:read / "
                                + "commerce:write, merchant endpoints need commerce:merchant; admin:all overrides."))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}

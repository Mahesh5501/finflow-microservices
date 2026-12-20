package com.finflow.credit.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    public static final String BEARER = "bearerAuth";
    public static final String INTERNAL_TOKEN = "internalToken";

    @Bean
    public OpenAPI creditOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("FinFlow Lending Service")
                        .version("v1")
                        .description("Credit cards (application, simulated bureau scoring, issuance, activation, PIN, "
                                + "block, limits, transactions, billing, payments, disputes) and loans (eligibility, EMI, "
                                + "schedule, disbursement, repayment). Money-moving POSTs require an Idempotency-Key header. "
                                + "Card network and bureau are simulated; not PCI DSS compliant."))
                .components(new Components()
                        .addSecuritySchemes(BEARER, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT"))
                        .addSecuritySchemes(INTERNAL_TOKEN, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name("X-Internal-Token")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}

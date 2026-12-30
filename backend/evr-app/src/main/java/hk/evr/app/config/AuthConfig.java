package hk.evr.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import hk.evr.common.auth.JwtAuthenticationFilter;
import hk.evr.common.auth.JwtProperties;
import hk.evr.common.auth.JwtService;
import hk.evr.common.auth.UserContextLoader;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 认证链路装配：JwtService + JWT 过滤器。 */
@Configuration
@EnableConfigurationProperties({JwtProperties.class, SecurityProperties.class})
public class AuthConfig {

    @Bean
    public JwtService jwtService(JwtProperties properties) {
        return new JwtService(properties);
    }

    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter(JwtService jwtService,
                                                           UserContextLoader userContextLoader,
                                                           ObjectMapper objectMapper,
                                                           SecurityProperties securityProperties) {
        return new JwtAuthenticationFilter(jwtService, userContextLoader, objectMapper,
                securityProperties.getPublicPaths());
    }
}

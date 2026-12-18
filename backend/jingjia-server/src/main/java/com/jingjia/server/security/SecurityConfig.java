package com.jingjia.server.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.util.List;

/**
 * Spring Security 配置：公开入口只有注册与登录，其余路径按角色闸门放行。
 *
 * <p>这里只做「角色是否允许访问这一类路径」；具体资源归属（订单/房屋/对话是否属于当前用户）
 * 仍由 Service 查库判断并返回 404，避免在过滤链里泄露资源是否存在。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /** 公开入口：只有注册与登录。其余一律要认证。 */
    private static final String[] PUBLIC_ENDPOINTS = {
            "/api/v1/auth/register",
            "/api/v1/auth/login"
    };

    @Bean
    public SecurityFilterChain apiFilterChain(HttpSecurity http,
                                             ApiAuthenticationEntryPoint authenticationEntryPoint,
                                             ApiAccessDeniedHandler accessDeniedHandler,
                                             JwtAuthenticationConverter jwtAuthenticationConverter) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_ENDPOINTS).permitAll()
                        // 运营后台全部接口
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        // 阿姨工作区
                        .requestMatchers("/api/v1/cleaner/**").hasRole("CLEANER")
                        // 雇主专属：房屋、AI 助手、可用阿姨查询、下单
                        .requestMatchers("/api/v1/houses/**", "/api/v1/ai/**").hasRole("EMPLOYER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/cleaners/availability").hasRole("EMPLOYER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/orders").hasRole("EMPLOYER")
                        // 订单列表：雇主与阿姨共用（服务层按身份过滤）
                        .requestMatchers(HttpMethod.GET, "/api/v1/orders").hasAnyRole("EMPLOYER", "CLEANER")
                        // 阿姨侧动作
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/orders/*/accept",
                                "/api/v1/orders/*/decline",
                                "/api/v1/orders/*/depart",
                                "/api/v1/orders/*/arrive",
                                "/api/v1/orders/*/start",
                                "/api/v1/orders/*/complete",
                                "/api/v1/orders/*/extension",
                                "/api/v1/orders/*/quotes",
                                "/api/v1/orders/*/quotes/*/withdraw"
                        ).hasRole("CLEANER")
                        // 雇主侧动作
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/orders/*/cancel",
                                "/api/v1/orders/*/reschedule",
                                "/api/v1/orders/*/close",
                                "/api/v1/orders/*/quotes/*/confirm",
                                "/api/v1/orders/*/quotes/*/reject",
                                "/api/v1/orders/*/review"
                        ).hasRole("EMPLOYER")
                        // 订单详情/报价查询/评价查询/报价分析/任务进度：登录即可，归属由服务层校验
                        .requestMatchers("/api/v1/orders/**", "/api/v1/jobs/**").authenticated()
                        // 其余：当前身份、保洁项目目录、阿姨评价列表
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler));
        return http.build();
    }

    /**
     * 把 JWT 的 {@code role} 声明映射成 {@code ROLE_<角色>} 权限，供 hasRole 使用。
     */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("role");
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    /**
     * JWT 解码器：HS256 固定算法 + 校验签名、iss、aud、exp、nbf。
     */
    @Bean
    public JwtDecoder jwtDecoder(JwtProperties props) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(props.secretKey())
                .macAlgorithm(MacAlgorithm.HS256)
                .build();

        OAuth2TokenValidator<Jwt> timestampAndIssuer = JwtValidators.createDefaultWithIssuer(props.getIssuer());
        OAuth2TokenValidator<Jwt> audience = new JwtClaimValidator<List<String>>(
                JwtClaimNames.AUD,
                audiences -> audiences != null && audiences.contains(props.getAudience()));

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestampAndIssuer, audience));
        return decoder;
    }
}

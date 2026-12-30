package com.viet.aodai.auth.domain.configuration;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;


@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static String[] PUBLIC_POST_ENDPOINTS = {
            "/user/v1/user", // đăng ký
            "/api/v1/auth/login",
            "/api/v1/auth/mfa/select",
            "/api/v1/auth/mfa/verify",
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout",
            "/api/v1/auth/forgot-password/initiate",
            "/api/v1/auth/forgot-password/select-mfa",
            "/api/v1/auth/forgot-password/complete",
            "/api/payment/webhook/momo" // cổng thanh toán không đăng nhập, xác thực bằng chữ ký
    };
    private static String[] PUBLIC_GET_ENDPOINTS ={
            "/api/v1/products/*", // tìm kiếm, danh sách hãng, chi tiết sản phẩm
            "/api/v1/categories",
            "/api/v1/shipping/options",
            "/api/payment/webhook/vnpay",
            "/api/payment/return/*"
    };

    private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;

    private final CustomJwtDecoder customJwtDecoder;

    private final JwtConfigConverter jwtConfigConverter;

    public SecurityConfig(
            JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint,
            CustomJwtDecoder customJwtDecoder,
            JwtConfigConverter jwtConfigConverter
    ) {
        this.jwtAuthenticationEntryPoint = jwtAuthenticationEntryPoint;
        this.customJwtDecoder = customJwtDecoder;
        this.jwtConfigConverter = jwtConfigConverter;
    }



    @Bean
    public SecurityFilterChain filterChain(HttpSecurity httpSecurity) throws Exception {

        httpSecurity
                .cors(cors -> {}) // Bật CORS cho Spring Security
                .csrf(AbstractHttpConfigurer::disable)
                // khong dung sesion de lưu trang thai dang nhap
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(request -> request
                        // nếu chặn /error thì mọi lỗi 500 đều bị trả về thành 401
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST,PUBLIC_POST_ENDPOINTS).permitAll()
                        .requestMatchers(HttpMethod.GET,PUBLIC_GET_ENDPOINTS).permitAll()
                        .anyRequest().authenticated());


        // xac thuc token tren tưng request
        // xac thuc token
        httpSecurity.oauth2ResourceServer(outh2 ->outh2
                .bearerTokenResolver(bearerTokenResolver())
                .jwt(jwtConfigurer -> jwtConfigurer
                        .decoder(customJwtDecoder)
                        .jwtAuthenticationConverter(jwtConfigConverter.jwtAuthenticationConverter()))
                // bat loi 401 o tang ngoai
                .authenticationEntryPoint(jwtAuthenticationEntryPoint)
        );
        return httpSecurity.build();
    }

    // Frontend thường gắn sẵn access token vào mọi request. Các API /auth không cần token này,
    // nếu vẫn kiểm tra thì token hết hạn sẽ làm chính API refresh bị 401
    private static BearerTokenResolver bearerTokenResolver() {
        DefaultBearerTokenResolver resolver = new DefaultBearerTokenResolver();
        return request -> request.getRequestURI().startsWith("/api/v1/auth/") ? null : resolver.resolve(request);
    }

    @Bean
    public CorsFilter corsFilter(){
        CorsConfiguration corsConfiguration = new CorsConfiguration();
        corsConfiguration.addAllowedOrigin("http://localhost:5173");
        corsConfiguration.addAllowedMethod("*");
        corsConfiguration.addAllowedHeader("*");
        UrlBasedCorsConfigurationSource urlBasedCorsConfigurationSource = new UrlBasedCorsConfigurationSource();
        urlBasedCorsConfigurationSource.registerCorsConfiguration("/**",corsConfiguration);
        return new CorsFilter(urlBasedCorsConfigurationSource);
    }
}

package spring.study.member.config;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import spring.study.member.component.CustomAuthenticationProvider;
import spring.study.member.component.AuthFailureHandler;
import spring.study.member.component.AuthSuccessHandler;
import spring.study.member.service.MemberService;
import spring.study.oauth.service.CustomOAuth2UserService;
import spring.study.jwt.component.CookieOAuth2AuthorizationRequestComponent;
import spring.study.common.config.MemberRequestFilters;

@RequiredArgsConstructor
@EnableWebSecurity
@EnableMethodSecurity
@ConditionalOnWebApplication
@Configuration
@ComponentScan(basePackages = {"spring.study"})
public class SecurityConfig{
    private final MemberService memberService;
    private final CustomOAuth2UserService customOAuth2UserService;
    private final AuthSuccessHandler authSuccessHandler;
    private final AuthFailureHandler authFailureHandler;
    private final MemberRequestFilters filters;
    private final CookieOAuth2AuthorizationRequestComponent oauthRequests;

    @Bean
    public BCryptPasswordEncoder encryptPassword() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http,
            @Value("${security.jwt.secure-cookie:true}") boolean secure) throws Exception {
        filters.apply(http)
                .csrf(csrf -> csrf.csrfTokenRepository(WebWriteProtection.repository(secure))
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                        .requireCsrfProtectionMatcher(WebWriteProtection::required))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/js/**", "/css/**").permitAll()
                        .requestMatchers("/admin/access-denied").permitAll()
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().permitAll())
                .exceptionHandling(exception -> exception
                        .accessDeniedPage("/admin/access-denied"))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.requireExplicitSave(false))
                .oauth2Login(oauth -> oauth
                        .authorizationEndpoint(endpoint -> endpoint
                                .authorizationRequestRepository(oauthRequests))
                        .userInfoEndpoint(endpoint -> endpoint.userService(customOAuth2UserService)
                                .oidcUserService(customOAuth2UserService::loadOidcUser))
                        .loginPage("/member/login")
                        .successHandler(authSuccessHandler)
                        .failureHandler(authFailureHandler))
                .logout(logout -> logout.disable());

        return http.build();
    }

    @Bean
    public AuthenticationManager authenticationManager(HttpSecurity httpSecurity, BCryptPasswordEncoder passwordEncoder) throws Exception{
        AuthenticationManagerBuilder authBuilder = httpSecurity.getSharedObject(AuthenticationManagerBuilder.class);
        authBuilder.authenticationProvider(new CustomAuthenticationProvider(memberService, passwordEncoder));
        return authBuilder.build();
    }
}

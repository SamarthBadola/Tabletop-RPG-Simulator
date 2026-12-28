package com.github.sbadolankaur.rpg.platform.security;

import com.github.sbadolankaur.rpg.campaign.application.CampaignPackUpgrades;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.ArchiveMultipartFilter;
import com.github.sbadolankaur.rpg.platform.account.AccountSettings;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.DispatcherType;
import java.net.URI;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

@Configuration
@ConditionalOnWebApplication
public class SecurityConfiguration {
  private static final Logger LOG = LoggerFactory.getLogger(SecurityConfiguration.class);

  @Bean
  AuthenticationManager authenticationManager(AuthenticationConfiguration configuration)
      throws Exception {
    return configuration.getAuthenticationManager();
  }

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      LoginAttemptLimiter loginAttemptLimiter,
      AccountSettings accounts,
      MeterRegistry meters,
      Campaigns campaigns,
      CampaignPackUpgrades packs,
      @org.springframework.beans.factory.annotation.Qualifier("handlerExceptionResolver")
          org.springframework.beans.factory.ObjectProvider<
                  org.springframework.web.servlet.HandlerExceptionResolver>
              errors,
      org.springframework.beans.factory.ObjectProvider<org.springframework.web.servlet.ViewResolver>
          views)
      throws Exception {
    LoginRateLimitFilter loginRateLimitFilter = new LoginRateLimitFilter(loginAttemptLimiter);
    var requestCache = new HttpSessionRequestCache();
    var archiveUploads = new ArchiveMultipartFilter(accounts, campaigns, packs, errors, views);

    http.authorizeHttpRequests(
            authorize ->
                authorize
                    .dispatcherTypeMatchers(DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers(
                        "/login",
                        "/register",
                        "/css/**",
                        "/js/**",
                        "/fonts/**",
                        "/vendor/**",
                        "/favicon.ico",
                        "/health",
                        "/actuator/health/readiness",
                        "/actuator/health/liveness")
                    .permitAll()
                    .requestMatchers(EndpointRequest.to("prometheus"))
                    .hasRole("INSTANCE_ADMIN")
                    .requestMatchers("/admin/**")
                    .hasRole("INSTANCE_ADMIN")
                    .anyRequest()
                    .authenticated())
        .formLogin(
            form ->
                form.loginPage("/login")
                    .failureHandler(
                        (request, response, exception) -> {
                          loginAttemptLimiter.recordFailure(
                              request.getParameter("username"), request.getRemoteAddr());
                          meters.counter("security.sign_in.failed").increment();
                          LOG.atWarn()
                              .addKeyValue("event", "security.sign_in_failed")
                              .log("Sign-in refused");
                          response.sendRedirect("/login?error");
                        })
                    .successHandler(
                        (request, response, authentication) -> {
                          loginAttemptLimiter.recordSuccess(
                              request.getParameter("username"), request.getRemoteAddr());
                          var principal = (AppUserPrincipal) authentication.getPrincipal();
                          accounts.recordSignIn(principal);
                          var saved = requestCache.getRequest(request, response);
                          requestCache.removeRequest(request, response);
                          String fallback = request.getContextPath() + "/campaigns";
                          String path =
                              principal.mustChangePassword()
                                  ? request.getContextPath() + "/account"
                                  : saved == null
                                      ? fallback
                                      : safeReturn(saved.getRedirectUrl(), fallback);
                          response.setStatus(303);
                          response.setHeader("Location", response.encodeRedirectURL(path));
                        })
                    .permitAll())
        .logout(logout -> logout.logoutSuccessUrl("/login?logout").permitAll())
        .sessionManagement(Customizer.withDefaults())
        .headers(
            headers ->
                headers.contentSecurityPolicy(
                    policy ->
                        policy.policyDirectives(
                            "default-src 'self'; base-uri 'self'; frame-ancestors 'none'; "
                                + "form-action 'self'; object-src 'none'; "
                                + "style-src 'self'; script-src 'self'; img-src 'self' data:")))
        .addFilterAfter(new RequestObservationFilter(meters), SecurityContextHolderFilter.class)
        .exceptionHandling(handling -> handling.accessDeniedHandler(archiveUploads::deny))
        .addFilterBefore(archiveUploads, org.springframework.security.web.csrf.CsrfFilter.class)
        .addFilterBefore(loginRateLimitFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(new CurrentAccountFilter(accounts), AuthorizationFilter.class);

    return http.build();
  }

  private static String safeReturn(String address, String fallback) {
    try {
      URI uri = URI.create(address);
      String path = uri.getRawPath();
      String folded = path == null ? "" : path.toLowerCase(Locale.ROOT);
      if (!folded.startsWith("/")
          || folded.startsWith("//")
          || folded.contains("\\")
          || folded.contains("%2f")
          || folded.contains("%5c")
          || "/".equals(folded)) {
        return fallback;
      }
      return uri.getRawQuery() == null ? path : path + "?" + uri.getRawQuery();
    } catch (IllegalArgumentException e) {
      return fallback;
    }
  }
}

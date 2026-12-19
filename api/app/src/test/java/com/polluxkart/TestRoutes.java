package com.polluxkart;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;

/** Lets anyone call the made-up addresses that tests add, and changes nothing for the real ones. */
@TestConfiguration(proxyBeanMethods = false)
class TestRoutes {

  @Bean
  @Order(1)
  SecurityFilterChain testRoutes(HttpSecurity http) throws Exception {
    return http.securityMatcher("/api/v1/test/**", "/api/v1/test-id/**")
        .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
        .csrf(AbstractHttpConfigurer::disable)
        .headers(AbstractHttpConfigurer::disable)
        .build();
  }
}

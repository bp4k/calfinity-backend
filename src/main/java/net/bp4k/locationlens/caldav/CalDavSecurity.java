package net.bp4k.locationlens.caldav;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.firewall.StrictHttpFirewall;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class CalDavSecurity {
    @Bean
    WebSecurityCustomizer calDavMethods() {
        StrictHttpFirewall firewall = new StrictHttpFirewall();
        firewall.setAllowedHttpMethods(List.of("GET", "HEAD", "POST", "PUT", "DELETE", "PATCH", "OPTIONS",
                "PROPFIND", "REPORT", "PROPPATCH", "MKCALENDAR"));
        return web -> web.httpFirewall(firewall);
    }
    @Bean
    @Order(0)
    SecurityFilterChain calDavChain(HttpSecurity http, CalDavStore store) throws Exception {
        return http.securityMatcher("/caldav", "/caldav/**", "/.well-known/caldav")
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(c -> c.disable())
                .authorizeHttpRequests(a -> a.requestMatchers("/.well-known/caldav").permitAll().anyRequest().authenticated())
                .exceptionHandling(e -> e.authenticationEntryPoint((request, response, error) -> {
                    response.setHeader("WWW-Authenticate", "Basic realm=\"Calfinity CalDAV\", charset=\"UTF-8\"");
                    response.setStatus(401);
                }))
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                            throws ServletException, java.io.IOException {
                        String header = request.getHeader("Authorization");
                        if (header != null && header.regionMatches(true, 0, "Basic ", 0, 6) && header.length() < 512) {
                            try {
                                String[] pair = new String(Base64.getDecoder().decode(header.substring(6)), StandardCharsets.UTF_8).split(":", 2);
                                if (pair.length == 2) store.authenticate(pair[0], pair[1]).ifPresent(user -> {
                                    var context = SecurityContextHolder.createEmptyContext();
                                    context.setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
                                    SecurityContextHolder.setContext(context);
                                });
                            } catch (IllegalArgumentException ignored) { /* Malformed credentials are challenged below. */ }
                        }
                        chain.doFilter(request, response);
                    }
                }, AnonymousAuthenticationFilter.class).build();
    }
}

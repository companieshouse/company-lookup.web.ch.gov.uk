package uk.gov.companieshouse.lookup.security;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import uk.gov.companieshouse.csrf.config.ChsCsrfMitigationHttpSecurityBuilder;

@EnableWebSecurity
@Configuration
public class WebSecurityConfigurer {

    /**
     * Security filter chain security filter chain.
     *
     * @param http the http
     * @return the security filter chain
     * @throws Exception the exception
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
            @Value("${commonweb.cdn-url}") String cdnUrl,
            @Value("${commonweb.piwik-url}") String piwikUrl) throws Exception {
        String contentSecurityPolicy = contentSecurityPolicy(cdnUrl, piwikUrl);

        return ChsCsrfMitigationHttpSecurityBuilder.configureWebCsrfMitigations(
                        http.authorizeHttpRequests(auth -> auth.requestMatchers("/**").permitAll())
                                .sessionManagement(
                                        session -> session.sessionCreationPolicy(
                                                SessionCreationPolicy.ALWAYS)))
                .headers(headers -> headers.contentSecurityPolicy(
                        policy -> policy.policyDirectives(contentSecurityPolicy)))
                .build();
    }

    private static String contentSecurityPolicy(String cdnUrl, String piwikUrl) {
        String cdnOrigin = origin(cdnUrl);
        String piwikOrigin = origin(piwikUrl);

        // common-web-java 6.0.1 emits inline scripts and styles without nonce support.
        return "default-src 'self'; "
                + "script-src 'self' " + cdnOrigin + " " + piwikOrigin + " 'unsafe-inline'; "
                + "style-src 'self' " + cdnOrigin + " 'unsafe-inline'; "
                + "img-src 'self' " + cdnOrigin + " " + piwikOrigin + " data:; "
                + "font-src 'self' " + cdnOrigin + "; "
                + "manifest-src 'self' " + cdnOrigin + "; "
                + "connect-src 'self' " + piwikOrigin + "; "
                + "object-src 'none'; "
                + "base-uri 'self'; "
                + "frame-ancestors 'none'; "
                + "form-action 'self'";
    }

    private static String origin(String configuredUrl) {
        String url;
        if (configuredUrl.startsWith("//")) {
            url = "https:" + configuredUrl;
        } else if (configuredUrl.contains("://")) {
            url = configuredUrl;
        } else {
            url = "https://" + configuredUrl;
        }
        URI uri = URI.create(url);

        if (uri.getHost() == null || uri.getUserInfo() != null
                || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            throw new IllegalArgumentException("Invalid CSP origin: " + configuredUrl);
        }

        // A scheme-less CSP host source follows the page scheme, like a scheme-relative URL.
        return configuredUrl.startsWith("//")
                ? uri.getRawAuthority()
                : uri.getScheme() + "://" + uri.getRawAuthority();
    }
}

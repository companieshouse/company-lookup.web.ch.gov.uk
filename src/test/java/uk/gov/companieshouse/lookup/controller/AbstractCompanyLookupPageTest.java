package uk.gov.companieshouse.lookup.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import uk.gov.companieshouse.lookup.config.MessageConfig;
import uk.gov.companieshouse.lookup.helper.LinkUtils;
import uk.gov.companieshouse.lookup.internationalisation.SessionProvider;
import uk.gov.companieshouse.lookup.security.WebSecurityConfigurer;
import uk.gov.companieshouse.lookup.service.CompanyLookupService;
import uk.gov.companieshouse.lookup.validation.ValidationHandler;
import uk.gov.companieshouse.session.Session;

/**
 * Renders the lookup page through the real locale resolver, interceptors, templates and message
 * bundles (company-lookup and common-web-java), with only the CHS session and the company profile
 * call mocked. CompanyLookupControllerTest mocks the resolver, so it cannot catch wiring faults
 * between the resolver, the language selector and the bundles; subclasses of this class can.
 */
@WebMvcTest(CompanyLookupController.class)
@Import({MessageConfig.class, ValidationHandler.class, LinkUtils.class, WebSecurityConfigurer.class})
abstract class AbstractCompanyLookupPageTest {

    static final String SEARCH_URL = "/company-lookup/search?forward={forward}";
    static final String FORWARD = "/efs-submission/1/company/{companyNumber}/details";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private FilterChainProxy springSecurityFilterChain;

    @MockitoBean
    SessionProvider sessionProvider;

    @MockitoBean
    CompanyLookupService companyLookupService;

    MockMvc mockMvc;
    Map<String, Object> sessionData;
    Session session;

    @BeforeAll
    static void setUp() {
        System.setProperty("COOKIE_NAME", "__SID");
    }

    // The shared CHS session is an in-memory map, so a language stored by one request is read
    // back by the same request's rendering, as it is in production.
    @BeforeEach
    void setUpSharedSession() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
        sessionData = new HashMap<>();
        session = mock(Session.class);
        when(session.getData()).thenReturn(sessionData);
        when(sessionProvider.getSessionDataFromContext()).thenReturn(sessionData);
        when(sessionProvider.getSessionFromContext()).thenReturn(session);
    }

    Document render(MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = mockMvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return Jsoup.parse(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http", "https"})
    void securityFilterChainIncludesContentSecurityPolicy(String scheme) throws Exception {
        HeaderWriterFilter headerWriterFilter = springSecurityFilterChain.getFilterChains().getFirst().getFilters()
                .stream()
                .filter(HeaderWriterFilter.class::isInstance)
                .map(HeaderWriterFilter.class::cast)
                .findFirst()
                .orElseThrow();
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/company-lookup/search");
        request.setScheme(scheme);
        request.setSecure("https".equals(scheme));
        headerWriterFilter.doFilter(request, response, (req, res) -> {});

        assertThat(response.getHeader("Content-Security-Policy"))
                .contains("default-src 'self';", "object-src 'none';", "base-uri 'self';",
                        "frame-ancestors 'none';",
                        "script-src 'self' cdn.chs.local https://enva-piwik.companieshouse.gov.uk 'unsafe-inline';",
                        "style-src 'self' cdn.chs.local 'unsafe-inline';",
                        "img-src 'self' cdn.chs.local https://enva-piwik.companieshouse.gov.uk data:;",
                        "font-src 'self' cdn.chs.local;",
                        "connect-src 'self' https://enva-piwik.companieshouse.gov.uk;");

        Document page = render(get(SEARCH_URL, FORWARD).secure("https".equals(scheme))
                .flashAttr("cdnUrl", "//cdn.chs.local"));
        Element script = page.selectFirst("script[src]");
        Element stylesheet = page.selectFirst("link[rel=stylesheet]");
        assertNotNull(script, "Expected a script with a src attribute");
        assertNotNull(stylesheet, "Expected a stylesheet link");
        String scriptSrc = script.attr("src");
        String stylesheetHref = stylesheet.attr("href");
        assertThat(scriptSrc).startsWith("//cdn.chs.local/");
        assertThat(stylesheetHref).startsWith("//cdn.chs.local/");
        assertThat(URI.create(scheme + "://service.example").resolve(scriptSrc).getScheme()).isEqualTo(scheme);
        assertThat(URI.create(scheme + "://service.example").resolve(stylesheetHref).getScheme()).isEqualTo(scheme);
    }

    static boolean hasLanguageSelector(Document page) {
        return page.selectFirst("nav.govuk-language-select") != null;
    }

    // The selector renders the current language as plain text and the other as a link.
    static String currentLanguage(Document page) {
        return page.select("nav.govuk-language-select span[aria-current=true]").text();
    }
}

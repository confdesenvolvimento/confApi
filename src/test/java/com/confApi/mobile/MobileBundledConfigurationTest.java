package com.confApi.mobile;

import org.springframework.mock.env.MockEnvironment;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MobileBundledConfigurationTest {
    @Test void configurationComesFromSpringProperties() {
        var settings = new MobileSettings(new MockEnvironment()
                .withProperty("confianca.mobile.enabled", "true")
                .withProperty("confianca.mobile.cservice-token-response-key", "test-only"));
        assertTrue(settings.enabled());
        assertEquals("test-only", settings.secret("cservice-token-response-key"));
    }

    @Test void disabledWhenConfigurationIsAbsent() {
        var settings = new MobileSettings(new MockEnvironment());
        assertFalse(settings.enabled());
        assertThrows(MobileFailure.class, () -> settings.secret("technical-password"));
    }

    @Test void pinnedVersionDoesNotReadOrModifySharedDatabaseDestinations() {

        var settings = new MobileSettings(new MockEnvironment().withProperty("confianca.mobile.allowed-production-hosts", "trusted.test").withProperty("confianca.mobile.production-services.manager", "https://trusted.test/confiancamanger4/"));
        var upstream=new MobileUpstream(settings) {
            @Override protected com.fasterxml.jackson.databind.JsonNode request(String url,String method,com.fasterxml.jackson.databind.JsonNode body,String auth) {
                fail("Pinned destination must not request shared configuration");return null;
            }
        };
        assertEquals("https://trusted.test/confiancamanger4/",upstream.destination("manager"));
    }
    @Test void pinnedVersionStillRequiresHttpsAndAnAllowedHost() {
        for(String value:List.of("http://trusted.test/","https://untrusted.test/","https://user:password@trusted.test/")) {

            var settings = new MobileSettings(new MockEnvironment().withProperty("confianca.mobile.allowed-production-hosts", "trusted.test").withProperty("confianca.mobile.production-services.manager", value));
            assertThrows(MobileFailure.class,()->new MobileUpstream(settings).destination("manager"));
        }
    }
}

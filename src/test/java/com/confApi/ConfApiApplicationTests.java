package com.confApi;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:confapi-context-schema.sql",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.halt_on_error=true",
        "confianca-manager=https://manager.invalid/",
        "confianca-hub=https://hub.invalid/",
        "confianca-email=https://email.invalid/",
        "confianca-confApp=https://confapp.invalid/",
        "confianca-cacheHotel=https://cachehotel.invalid/",
        "confianca-clube=https://clube.invalid/"
})
@AutoConfigureTestDatabase
@DirtiesContext
class ConfApiApplicationTests {

    @Test
    void contextLoads() {
    }

}

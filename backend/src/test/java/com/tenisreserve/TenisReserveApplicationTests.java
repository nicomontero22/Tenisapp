package com.tenisreserve;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(properties = "app.firebase.project-id=" + TokensDePrueba.PROYECTO)
@Import({TestcontainersConfig.class, TokensDePrueba.class})
class TenisReserveApplicationTests {

    @Test
    void contextLoadsAndMigrationsRun() {
    }
}

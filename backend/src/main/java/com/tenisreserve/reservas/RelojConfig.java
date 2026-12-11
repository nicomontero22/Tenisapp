package com.tenisreserve.reservas;

import java.time.Clock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Reloj en UTC para las reglas de reserva, y las tareas programadas (vencimiento de HOLDs). */
@Configuration
@EnableScheduling
class RelojConfig {

    @Bean
    @ConditionalOnMissingBean
    Clock reloj() {
        return Clock.systemUTC();
    }
}

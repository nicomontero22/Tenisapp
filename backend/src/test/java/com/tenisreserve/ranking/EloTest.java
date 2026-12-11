package com.tenisreserve.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Fase 7 - Cálculo de ELO")
class EloTest {

    @Test
    @DisplayName("Entre iguales (1200 y 1200) el ganador suma 16 y el perdedor resta 16")
    void entreIguales() {
        Elo.Resultado r = Elo.calcular(1200, 1200, 32);
        assertThat(r.ganador()).isEqualTo(1216);
        assertThat(r.perdedor()).isEqualTo(1184);
    }

    @Test
    @DisplayName("Si gana el favorito suma poco; si gana el de menos ELO suma mucho")
    void favoritoYSorpresa() {
        Elo.Resultado favorito = Elo.calcular(1400, 1200, 32);
        Elo.Resultado sorpresa = Elo.calcular(1200, 1400, 32);
        assertThat(favorito.ganador() - 1400).isEqualTo(8);
        assertThat(sorpresa.ganador() - 1200).isEqualTo(24);
    }

    @Test
    @DisplayName("Lo que gana uno lo pierde el otro")
    void sumaCero() {
        for (int a = 800; a <= 2000; a += 137) {
            for (int b = 800; b <= 2000; b += 151) {
                Elo.Resultado r = Elo.calcular(a, b, 32);
                assertThat(r.ganador() + r.perdedor()).isEqualTo(a + b);
                assertThat(r.ganador()).isGreaterThanOrEqualTo(a);
            }
        }
    }
}

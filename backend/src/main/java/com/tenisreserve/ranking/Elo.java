package com.tenisreserve.ranking;

/**
 * Cálculo de ELO (arranque 1200, K=32 por defecto). Lo que gana uno lo pierde el otro, así que la
 * suma de los dos puntajes no cambia.
 */
final class Elo {

    record Resultado(int ganador, int perdedor) {
    }

    private Elo() {
    }

    /** Probabilidad esperada de ganar de quien tiene {@code propio} contra quien tiene {@code rival}. */
    static double esperado(int propio, int rival) {
        return 1.0 / (1.0 + Math.pow(10, (rival - propio) / 400.0));
    }

    static Resultado calcular(int eloGanador, int eloPerdedor, int k) {
        int delta = (int) Math.round(k * (1.0 - esperado(eloGanador, eloPerdedor)));
        return new Resultado(eloGanador + delta, eloPerdedor - delta);
    }
}

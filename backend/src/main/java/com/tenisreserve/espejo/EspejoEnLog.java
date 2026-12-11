package com.tenisreserve.espejo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Espejo apagado (local y tests): solo deja constancia en el log. */
class EspejoEnLog implements EspejoEnVivo {

    private static final Logger log = LoggerFactory.getLogger(EspejoEnLog.class);

    @Override
    public void publicar(ReservaEnVivo reserva) {
        log.debug("Espejo apagado: reserva {} en {}", reserva.id(), reserva.status());
    }

    @Override
    public void publicar(EsperaEnVivo espera) {
        log.debug("Espejo apagado: lista de espera {} en {}", espera.id(), espera.status());
    }
}

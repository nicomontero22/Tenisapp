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

    @Override
    public void publicar(AvisoEnVivo aviso) {
        log.debug("Espejo apagado: aviso {} ({})", aviso.id(), aviso.kind());
    }

    @Override
    public void publicar(DispositivoEnVivo dispositivo) {
        log.debug("Espejo apagado: dispositivo {}", dispositivo.tokenHash());
    }

    @Override
    public void borrarDispositivo(String ownerUid, String tokenHash) {
        log.debug("Espejo apagado: se borra el dispositivo {}", tokenHash);
    }

    @Override
    public void borrarUsuario(String ownerUid) {
        log.debug("Espejo apagado: se borra un usuario");
    }
}

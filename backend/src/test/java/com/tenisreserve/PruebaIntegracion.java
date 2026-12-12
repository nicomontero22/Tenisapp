package com.tenisreserve;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/**
 * Base de los tests de integración: PostgreSQL y Redis reales (Testcontainers) y MockMvc.
 * Todas las clases que la extienden comparten el mismo contexto de Spring (y los mismos contenedores).
 */
@SpringBootTest(properties = {"app.firebase.project-id=" + TokensDePrueba.PROYECTO,
        "app.mercadopago.webhook-secret=" + PruebaIntegracion.SECRETO_WEBHOOK,
        "app.mercadopago.modo-prueba-permitido=true"})
@AutoConfigureMockMvc
@Import({TestcontainersConfig.class, TokensDePrueba.class})
public abstract class PruebaIntegracion {

    /** Clave de prueba para firmar avisos de Mercado Pago en los tests. */
    public static final String SECRETO_WEBHOOK = "secreto-de-prueba-del-webhook";
}

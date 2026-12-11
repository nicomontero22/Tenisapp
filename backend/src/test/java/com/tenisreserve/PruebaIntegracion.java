package com.tenisreserve;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/**
 * Base de los tests de integración: PostgreSQL y Redis reales (Testcontainers) y MockMvc.
 * Todas las clases que la extienden comparten el mismo contexto de Spring (y los mismos contenedores).
 */
@SpringBootTest(properties = "app.firebase.project-id=" + TokensDePrueba.PROYECTO)
@AutoConfigureMockMvc
@Import({TestcontainersConfig.class, TokensDePrueba.class})
public abstract class PruebaIntegracion {
}

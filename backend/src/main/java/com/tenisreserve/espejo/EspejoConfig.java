package com.tenisreserve.espejo;

import java.io.IOException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.google.api.gax.grpc.InstantiatingGrpcChannelProvider;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.FirestoreOptions;

import io.grpc.ManagedChannelBuilder;

/**
 * Con app.firebase.espejo.habilitado=true usa Firestore con las credenciales por defecto de Google
 * (la cuenta de servicio de Cloud Run, o GOOGLE_APPLICATION_CREDENTIALS en local). Sin eso, el
 * espejo queda apagado y solo escribe en el log. Con FIRESTORE_EMULATOR_HOST usa el emulador local.
 */
@Configuration
class EspejoConfig {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "app.firebase.espejo.habilitado", havingValue = "true")
    Firestore firestore(@Value("${app.firebase.espejo.project-id:${app.firebase.project-id}}") String proyecto) throws IOException {
        FirestoreOptions.Builder opciones = FirestoreOptions.newBuilder().setProjectId(proyecto);
        String emulador = System.getenv("FIRESTORE_EMULATOR_HOST");
        if (emulador != null && !emulador.isBlank()) {
            // Fase 5: emulador local de Firebase (pruebas de avisos de punta a punta, sin credenciales).
            // Canal sin TLS directo al emulador y la credencial de administrador del emulador ("owner"),
            // que se saltea las reglas como el Admin SDK de verdad.
            opciones.setHost(emulador)
                    .setChannelProvider(InstantiatingGrpcChannelProvider.newBuilder().setEndpoint(emulador)
                            .setChannelConfigurator(ManagedChannelBuilder::usePlaintext).build())
                    .setCredentials(new FirestoreOptions.EmulatorCredentials());
        } else {
            opciones.setCredentials(GoogleCredentials.getApplicationDefault());
        }
        return opciones.build().getService();
    }

    @Bean
    @ConditionalOnProperty(name = "app.firebase.espejo.habilitado", havingValue = "true")
    EspejoEnVivo espejoFirestore(Firestore firestore) {
        return new EspejoFirestore(firestore);
    }

    @Bean
    @ConditionalOnMissingBean(EspejoEnVivo.class)
    EspejoEnVivo espejoEnLog() {
        return new EspejoEnLog();
    }
}

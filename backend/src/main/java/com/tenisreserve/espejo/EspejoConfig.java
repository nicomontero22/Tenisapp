package com.tenisreserve.espejo;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.FirestoreOptions;

/**
 * Con app.firebase.espejo.habilitado=true usa Firestore con las credenciales por defecto de Google
 * (la cuenta de servicio de Cloud Run, o GOOGLE_APPLICATION_CREDENTIALS en local). Sin eso, el
 * espejo queda apagado y solo escribe en el log.
 */
@Configuration
class EspejoConfig {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "app.firebase.espejo.habilitado", havingValue = "true")
    Firestore firestore(@Value("${app.firebase.project-id}") String proyecto) throws IOException {
        return FirestoreOptions.newBuilder()
                .setProjectId(proyecto)
                .setCredentials(GoogleCredentials.getApplicationDefault())
                .build()
                .getService();
    }

    @Bean
    @ConditionalOnProperty(name = "app.firebase.espejo.habilitado", havingValue = "true")
    EspejoEnVivo espejoFirestore(Firestore firestore) {
        ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor();
        return new EspejoFirestore(firestore, hilos);
    }

    @Bean
    @ConditionalOnMissingBean(EspejoEnVivo.class)
    EspejoEnVivo espejoEnLog() {
        return new EspejoEnLog();
    }
}

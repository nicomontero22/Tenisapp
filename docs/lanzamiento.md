# Lanzamiento (Fase 8)

Cómo se pone TenisReserve en producción. Arquitectura decidida para la v1: backend en **Cloud Run** y
PostgreSQL en **Cloud SQL** (São Paulo, `southamerica-east1`), Redis en **Upstash**, web en **Vercel**,
login, avisos y espejo en vivo en **Firebase**. Nada de esto guarda claves en el repo.

Los pasos marcados con 👤 necesitan que Nico entre a una cuenta. El resto lo puede correr cualquiera
con permisos de dueño del proyecto, desde Cloud Shell.

## 1. Proyecto y servicios 👤

```bash
PROYECTO=tenisreserve-prod          # el id del proyecto de Google Cloud (el mismo de Firebase)
REGION=southamerica-east1
gcloud config set project "$PROYECTO"
gcloud services enable run.googleapis.com sqladmin.googleapis.com secretmanager.googleapis.com \
  artifactregistry.googleapis.com iamcredentials.googleapis.com monitoring.googleapis.com \
  identitytoolkit.googleapis.com firestore.googleapis.com cloudfunctions.googleapis.com \
  servicenetworking.googleapis.com cloudbuild.googleapis.com eventarc.googleapis.com
gcloud artifacts repositories create tenisreserve --repository-format=docker --location="$REGION"
```

El proyecto necesita facturación activa (plan Blaze en Firebase) para Cloud Run, Cloud SQL y las Functions.

## 2. Base de datos con backups

Cloud SQL con IP privada solamente, conexiones cifradas, backup diario y recuperación a un punto en el
tiempo (PITR). Los datos quedan cifrados en disco por Google.

```bash
gcloud compute addresses create google-managed-services-default --global --purpose=VPC_PEERING \
  --prefix-length=20 --network=default
gcloud services vpc-peerings connect --service=servicenetworking.googleapis.com \
  --ranges=google-managed-services-default --network=default
gcloud sql instances create tenisreserve-db --database-version=POSTGRES_17 --region="$REGION" \
  --tier=db-custom-1-3840 --storage-auto-increase --network=default --no-assign-ip \
  --ssl-mode=ENCRYPTED_ONLY --backup-start-time=06:00 --enable-point-in-time-recovery \
  --retained-backups-count=14 --retained-transaction-log-days=7 --deletion-protection
gcloud sql databases create tenisreserve --instance=tenisreserve-db
openssl rand -base64 32 | tr -d '\n' | gcloud secrets create db-password --data-file=-
gcloud sql users create tenisreserve --instance=tenisreserve-db \
  --password="$(gcloud secrets versions access latest --secret=db-password)"
gcloud sql instances describe tenisreserve-db --format='value(ipAddresses[0].ipAddress)'   # IP privada
```

`DB_URL` queda así: `jdbc:postgresql://<IP privada>:5432/tenisreserve?sslmode=require`.
Las tablas las crea Flyway en el primer arranque.

Para probar que los backups sirven: una vez por mes, `gcloud sql instances clone tenisreserve-db prueba-restore`
y borrar el clon después de mirar que están los datos.

## 3. Redis 👤

Crear una base en [Upstash](https://upstash.com) en la región São Paulo, con TLS. Guardar la contraseña:

```bash
printf '%s' '<contraseña de Upstash>' | gcloud secrets create redis-password --data-file=-
```

## 4. Mercado Pago 👤

En el panel de desarrolladores de Mercado Pago, con la cuenta del club o de TenisReserve:
1. Credenciales **de producción** (no las de prueba).
2. Webhook apuntando a `https://<api>/api/webhooks/mercadopago`, evento "Pagos". Copiar la clave secreta.

```bash
printf '%s' '<access token de producción>' | gcloud secrets create mp-access-token --data-file=-
printf '%s' '<clave secreta del webhook>' | gcloud secrets create mp-webhook-secret --data-file=-
```

## 5. Cuentas de servicio y acceso de GitHub sin claves

```bash
gcloud iam service-accounts create tenisreserve-api --display-name="Backend en Cloud Run"
gcloud iam service-accounts create github-deploy --display-name="Deploy desde GitHub Actions"
API=tenisreserve-api@$PROYECTO.iam.gserviceaccount.com
DEPLOY=github-deploy@$PROYECTO.iam.gserviceaccount.com

# Lo que usa el backend: secretos, espejo en Firestore y borrar cuentas en Firebase Auth.
for rol in roles/secretmanager.secretAccessor roles/datastore.user roles/firebaseauth.admin; do
  gcloud projects add-iam-policy-binding "$PROYECTO" --member="serviceAccount:$API" --role="$rol"
done
# Lo que usa el deploy.
for rol in roles/run.admin roles/artifactregistry.writer roles/firebase.admin roles/cloudfunctions.admin; do
  gcloud projects add-iam-policy-binding "$PROYECTO" --member="serviceAccount:$DEPLOY" --role="$rol"
done
gcloud iam service-accounts add-iam-policy-binding "$API" --member="serviceAccount:$DEPLOY" --role=roles/iam.serviceAccountUser
# Las Functions v2 corren con la cuenta de cómputo por defecto: el deploy también tiene que poder usarla.
NUMERO=$(gcloud projects describe "$PROYECTO" --format='value(projectNumber)')
gcloud iam service-accounts add-iam-policy-binding "$NUMERO-compute@developer.gserviceaccount.com" \
  --member="serviceAccount:$DEPLOY" --role=roles/iam.serviceAccountUser

# GitHub entra solo desde este repo y solo desde main.
gcloud iam workload-identity-pools create github --location=global
gcloud iam workload-identity-pools providers create-oidc repo --location=global --workload-identity-pool=github \
  --issuer-uri=https://token.actions.githubusercontent.com \
  --attribute-mapping="google.subject=assertion.sub,attribute.repository=assertion.repository,attribute.ref=assertion.ref,attribute.environment=assertion.environment" \
  --attribute-condition="assertion.repository=='nicomontero22/Tenisapp' && assertion.ref=='refs/heads/main' && assertion.environment=='produccion'"
gcloud iam service-accounts add-iam-policy-binding "$DEPLOY" --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/projects/$NUMERO/locations/global/workloadIdentityPools/github/attribute.repository/nicomontero22/Tenisapp"
echo "projects/$NUMERO/locations/global/workloadIdentityPools/github/providers/repo"   # GCP_WIF_PROVIDER
```

## 6. Variables del repo 👤

En GitHub → Settings → Environments, crear `produccion` (con Nico como revisor obligatorio y "Deployment branches" limitado a `main`) y cargar
estas **variables** (no son secretos):

| Variable | Valor |
|---|---|
| `GCP_PROJECT_ID` | id del proyecto |
| `GCP_WIF_PROVIDER` | lo que imprimió el paso 5 |
| `GCP_DEPLOY_SA` | `github-deploy@<proyecto>.iam.gserviceaccount.com` |
| `GCP_RUNTIME_SA` | `tenisreserve-api@<proyecto>.iam.gserviceaccount.com` |
| `DB_URL` | la del paso 2 |
| `REDIS_HOST` / `REDIS_PORT` | los de Upstash |
| `FIREBASE_PROJECT_ID` / `FIREBASE_PROJECT_NUMBER` | los de Firebase |
| `FRONT_URL` | `https://<dominio de la web>` |
| `MP_NOTIFICATION_URL` | `https://<api>/api/webhooks/mercadopago` |
| `RESERVAS_EXIGIR_TELEFONO` | `false` hasta que esté la verificación por SMS |

Después: Actions → **Deploy a producción** → Run workflow (desde `main`). Despliega el backend, las
Functions y las reglas de Firestore, y al final prueba `/actuator/health`.

## 7. Web en Vercel y dominio 👤

1. Comprar el dominio (por ejemplo en NIC Argentina) y agregarlo al proyecto `tenisapp` de Vercel.
2. Para la API, mapear un subdominio (`api.<dominio>`) al servicio de Cloud Run:
   `gcloud beta run domain-mappings create --service=tenisreserve-api --domain=api.<dominio> --region=$REGION`.
3. Variables de entorno de Vercel (Production): `REACT_APP_API_URL=https://api.<dominio>`,
   `REACT_APP_FIREBASE_API_KEY`, `REACT_APP_FIREBASE_AUTH_DOMAIN`, `REACT_APP_FIREBASE_PROJECT_ID`,
   `REACT_APP_FIREBASE_APP_ID`, `REACT_APP_RECAPTCHA_ENTERPRISE_KEY` (App Check) y
   `REACT_APP_FIRESTORE_EN_VIVO=true`. Son datos públicos del proyecto, no secretos.
4. En Firebase → Authentication → Settings → dominios autorizados: agregar el dominio de la web.
5. En Identity Platform: activar la verificación en dos pasos (TOTP) para que abra el panel del club.

## 8. Alertas

```bash
# Chequeo cada 5 minutos de que la API responde.
gcloud monitoring uptime create tenisreserve-api --resource-type=uptime-url \
  --resource-labels=host=api.<dominio>,project_id=$PROYECTO --path=/actuator/health --protocol=https --period=5
```

En Monitoring → Alerting, crear con el email de Nico como canal:
- **API caída**: el uptime check falla 2 veces seguidas.
- **Errores**: más de 5 respuestas 5xx en 5 minutos en Cloud Run (`run.googleapis.com/request_count`, `response_code_class=5xx`).
- **Base llena**: disco de Cloud SQL por encima del 80 %.
- **Pagos**: alerta de logs con `No se pudo procesar el pago` o `No se pudo reintegrar`.

Los logs del backend no llevan tokens, emails ni teléfonos (se revisó en la Fase 8): solo ids internos.

## 9. Antes de abrir

- [ ] Mergeados los PR del panel del club (14, 15 y 20): ahí vive la regla del backend que rechaza en `/api/club-admin/**` un token sin segundo factor (`ADMIN_EXIGIR_DOBLE_VERIFICACION`). Sin ellos esa variable no hace nada.
- [ ] 👤 Verificación en dos pasos (TOTP) activada en Identity Platform y el encargado del club enrolado desde el panel.
- [ ] 👤 Textos legales completos (razón social, CUIT, contacto) en `web/src/sesion/Legal.jsx` y revisados.
- [ ] 👤 Base inscripta ante la AAIP (Registro Nacional de Bases de Datos) y el número en la política de privacidad.
- [ ] Escaneo OWASP ZAP (Actions → **Escaneo OWASP ZAP**) contra la web y la API, sin hallazgos altos.
- [ ] Recorrido completo con una tarjeta real y un monto chico: login, reservar, pagar, jugar, cargar resultado, reintegro.
- [ ] 👤 Beta con un club y un grupo chico de jugadores durante una semana.

# TenisReserve: plan por fases hasta la v1

> Copia de trabajo del plan para los agentes (fuente: el doc "TenisReserve: plan por fases hasta la v1" de Nico).
> Se tacha (`[x]`) lo que queda hecho en cada PR. Última actualización: 2026-12-11.

## Dónde estamos

La v1 se lanza en 9 fases: base, login, canchas, reservas, pagos, avisos, panel del club, ranking y lanzamiento. Las fases 0 a 6 son el mínimo para que un club cobre reservas reales; la 7 (ranking) es la que distingue a la app.

Lo definido hasta ahora es la arquitectura, no el código: Spring Boot es la fuente de verdad para reservas, pagos y ranking, y Firebase hace login, tiempo real y tareas secundarias. El repo Tenisapp (revisado el 11/12/2026) tiene solo el front: React 18 con Create React App y MUI, con pantallas maqueta de login, perfil, inicio, club, reserva, Mis reservas, panel del club, panel del CEO y torneos, todas con datos de prueba guardados en el navegador. No hay backend, Firebase ni Mercado Pago todavía: la Fase 0 arranca desde cero y las pantallas que ya existen se conectan a la API en su fase.

Para confirmar antes de arrancar:

- [x] ¿Qué hay hecho en el repo tenisreserve? (backend, front, Firebase, Mercado Pago)
- [ ] ¿La v1 es para un solo club o para varios clubes desde el día uno?
- [ ] ¿El front es web (React) o también app móvil?
- [ ] ¿Dónde se despliega? (propuesta: Cloud Run + Cloud SQL + Redis administrado, todo en Google Cloud junto a Firebase)

## Arquitectura y modelo de datos

Toda regla de negocio vive en Spring Boot; Firebase solo refleja estados y dispara avisos, sin repetir lógica.

| Pieza | Qué hace |
| --- | --- |
| React 18 + MUI (lo que hay en el repo) | Front: pantallas, escucha Firestore para ver la reserva cambiar en vivo |
| Firebase Auth | Login con Google; emite el token que Spring valida |
| Spring Boot 4 (Java 25) | Reservas, pagos, ranking y panel del club; única fuente de verdad |
| PostgreSQL | Datos permanentes (tablas de abajo) |
| Redis | Bloqueo del horario mientras dura el HOLD y límite de pedidos |
| Firestore | Espejo en vivo: estado de la reserva y notificaciones del usuario |
| Cloud Functions | Push (FCM), limpieza de HOLDs vencidos en Firestore, pedidos de privacidad |
| Mercado Pago | Cobro con Checkout Pro; su webhook entra por Spring (WebhookController) |

Tablas en PostgreSQL:

| Tabla | Campos clave |
| --- | --- |
| users | id, firebase_uid (único), nombre, email, teléfono, rol (jugador, admin_club), elo, puntaje_asistencia |
| clubs | id, nombre, dirección, horario, política de cancelación |
| courts | id, club_id, nombre, superficie, techada, activa |
| price_rules | court_id, día de la semana, franja horaria, duración del turno, precio |
| bookings | id, court_id, user_id, start_at, end_at, estado (HOLD, CONFIRMED, CANCELLED, EXPIRED), hold_expires_at, precio, dividido |
| booking_players | booking_id, user_id, parte a pagar, estado del pago, check-in |
| payments | id, booking_id, user_id, mp_payment_id (único), estado, monto, recibido_at |
| waitlist_entries | id, court_id, start_at, user_id, posición, estado, ofrecido_hasta |
| checkins | booking_id, user_id, hora, método (QR o código), registrado_por |
| court_blocks | court_id, desde, hasta, motivo (mantenimiento, clase, torneo) |
| matches | id, booking_id, jugadores, resultado, confirmado_por_rival |
| rating_history | user_id, match_id, elo_antes, elo_después |

Dos reglas que evitan la doble reserva: un índice único en bookings por cancha y horario cuando el estado es HOLD o CONFIRMED, y el bloqueo en Redis mientras dura el HOLD.

En Firestore: `bookings/{id}` (estado en vivo), `users/{uid}/notifications` y `users/{uid}/fcmTokens`. Spring escribe ahí con el Admin SDK; la Cloud Function solo borra los HOLDs que Spring ya marcó como vencidos.

## Fases

Cada fase termina en algo que se puede probar de punta a punta; no se pasa a la siguiente sin cumplir su criterio de hecho.

### Fase 0. Base del proyecto

- [x] Revisar el repo y tachar en este plan lo que ya esté hecho
- [x] Monorepo ordenado: `backend/` (Spring), `web/` (React), `functions/` (Firebase; se crea en la Fase 5)
- [x] Docker Compose local con PostgreSQL y Redis
- [x] Migraciones con Flyway para las tablas del modelo
- [ ] Proyectos de Firebase de desarrollo y producción
- [ ] Cuenta de prueba de Mercado Pago con credenciales de sandbox
- [x] CI que compila y corre los tests en cada push

Hecho cuando: el proyecto levanta en local con un solo comando y el CI pasa en verde.

### Fase 1. Login y perfil

- [x] ~~Login con Google en el front (Firebase Auth)~~ (con modo prueba si faltan las variables)
- [x] ~~Spring valida el token de Firebase en cada pedido (resource server con JWT)~~
- [x] ~~Al primer login se crea el usuario en PostgreSQL~~
- [x] ~~Pantalla de perfil: nombre, teléfono, nivel de juego~~ ("Tu ficha", sobre `GET/PUT /api/me`)
- [x] ~~Roles: jugador y admin del club~~

Hecho cuando: un usuario nuevo entra con Google, completa su perfil y un pedido sin token recibe 401.

### Fase 2. Clubes, canchas y disponibilidad

- [x] Carga de club, canchas y precios por franja (al principio puede ser un seed) (seed del perfil dev; la carga desde el panel del club queda para más adelante)
- [x] Cálculo de turnos libres por cancha y día, restando reservas y bloqueos
- [ ] Pantalla de inicio con canchas y pantalla de grilla de horarios

Hecho cuando: la grilla muestra los turnos libres y su precio, y un bloqueo cargado a mano los saca.

### Fase 3. Reserva con HOLD

- [x] Crear reserva en estado HOLD por 10 minutos, con bloqueo en Redis e índice único
- [x] Espejo del estado en Firestore y la UI escuchando en vivo (el front usa la API cada pocos segundos hasta que el login cargue el SDK de Firebase)
- [x] Tarea programada en Spring que pasa a EXPIRED los HOLDs vencidos
- [x] Cancelación según la política del club
- [ ] Pantalla Mis reservas (próximas y pasadas)

- [x] Lista de espera por turno: anotarse, salir y ver el lugar en la fila
- [x] Cuando un turno se libera (cancelación o HOLD vencido), el primero de la fila recibe un HOLD de 5 minutos; si no lo toma, pasa al siguiente
- [x] Puntaje de asistencia por usuario: sube con cada check-in y baja con cada falta o cancelación tardía (la cancelación tardía ya descuenta; check-in y faltas se registran cuando exista el check-in)
- [x] Con puntaje bajo, la reserva exige el pago completo por adelantado; con puntaje alto, el club puede eximir la seña (la reserva informa `paymentRequirement`; el cobro lo aplica la Fase 4)

Hecho cuando: dos usuarios que piden el mismo turno al mismo tiempo dan una reserva y un error claro, un HOLD sin pagar se libera solo, y ese turno liberado le llega al primero de la lista de espera.

### Fase 4. Pagos con Mercado Pago

- [x] Crear la preferencia de Checkout Pro desde un HOLD
- [x] Webhook en Spring que valida la firma, consulta el pago y es idempotente
- [x] Pago aprobado pasa la reserva a CONFIRMED; rechazado o vencido la libera (un rechazado deja reintentar hasta que vence el HOLD)
- [x] Pantallas de resultado: aprobado, pendiente, rechazado
- [x] Reintegro al cancelar dentro del plazo
- [x] Seña por club: cada club define el porcentaje que se cobra online, el resto se paga en el club y la seña no se reintegra si cancela el jugador (puntaje bajo: paga el turno completo)
- [x] Con puntaje alto, si el club lo habilita, se reserva sin seña: confirma sin pagar online y paga todo en el club

- [x] Pagá tu mitad: al reservar se elige pagar todo o dividir con el rival
- [x] Cada jugador recibe su propio link de Checkout Pro por su parte; para dividir, el HOLD dura 30 minutos en vez de 10
- [x] La reserva se confirma cuando entran los dos pagos; si uno no paga a tiempo, se reintegra al que pagó y se libera el turno
- [x] Quien reservó puede pagar la mitad que falta para no perder el turno

Hecho cuando: en sandbox, un pago aprobado confirma la reserva en vivo, un webhook repetido no duplica nada, y una reserva dividida se confirma solo con los dos pagos o se reintegra sola si falta uno.

### Fase 5. Avisos

- [x] Guardar el token de push del usuario (`POST /api/me/devices`, reflejado en `users/{uid}/fcmTokens`)
- [x] Push al confirmar, al cancelar y recordatorio 2 horas antes (también "no llegó la otra mitad" cuando se libera un pago dividido)
- [x] Bandeja de notificaciones en la app (campana, bandeja y aviso que cae con la app abierta)

- [x] Push de lista de espera: se liberó tu turno y tenés 5 minutos para tomarlo (vence junto con la oferta)
- [x] Recordatorio al rival que todavía no pagó su mitad (10 minutos antes de que venza; si el rival no se sumó, se avisa a quien reservó)
- [ ] Conectar el SDK de Firebase Messaging en el front (`configurarPush` y el service worker ya están; falta el login de la Fase 1 y la clave VAPID)

Hecho cuando: al pagar llega el push, el aviso queda en la bandeja y el aviso de lista de espera llega antes de que venza su plazo.

### Fase 6. Panel del club

- [x] Agenda del día por cancha
- [x] Bloquear horarios y editar precios
- [x] Reserva manual para quien llama por teléfono
- [x] Listado de cobros del período

Fase 6 lista: backend (agenda, bloqueos, precios, reserva manual, cobros, auditoría, check-in) y pantallas del panel y del pase. Queda la pantalla para activar la verificación en dos pasos, que se arma sobre el login con Google.

- [x] QR de ingreso por jugador y reserva, de un solo uso, válido desde 30 minutos antes hasta 15 minutos después del inicio (se ve en el detalle de la reserva, con el código corto)
- [x] Escáner en el panel del encargado que marca la llegada; sin conexión, ingreso manual con un código corto (lee con la cámara donde el navegador trae lector de QR, como Chrome en Android; en el resto se tipea el código)
- [x] Al cerrar el turno, quien no hizo check-in queda ausente y baja su puntaje de asistencia (solo en clubes que prenden el check-in, y para turnos posteriores)

Hecho cuando: el encargado del club maneja un día completo sin tocar la base de datos, y un QR repetido o vencido se rechaza.

### Fase 7. Partidos y ranking ELO

- [ ] Cargar el resultado después de una reserva y que el rival lo confirme
- [ ] Calcular el ELO al confirmar (arranque 1200, K=32) y guardar el historial
- [ ] Pantalla de ranking del club y perfil con evolución del ELO

Hecho cuando: un resultado confirmado mueve el ELO de los dos jugadores y el ranking lo refleja.

### Fase 8. Lanzamiento

- [ ] Revisión de seguridad: permisos por rol, límite de pedidos, reglas de Firestore cerradas
- [ ] Términos, política de privacidad y pedido de borrado de datos
- [ ] Logs, alertas y backups de PostgreSQL
- [ ] Deploy a producción con dominio propio y credenciales reales de Mercado Pago
- [ ] Prueba de punta a punta del recorrido: login, reservar, pagar, jugar, cargar resultado
- [ ] Beta con un club y un grupo chico de jugadores

Hecho cuando: el club usa la app una semana real sin errores que frenen una reserva o un cobro.

## Seguridad por fase

La seguridad se tacha junto con cada fase: una fase no está hecha si le falta alguno de estos puntos.

### Fase 0. Base

- [x] Ninguna clave en el repo: credenciales de Mercado Pago, Firebase y base en Secret Manager o variables del entorno
- [ ] Desarrollo y producción totalmente separados (bases, proyectos de Firebase, cuentas de Mercado Pago)
- [x] CI que revisa dependencias vulnerables y frena el merge si hay una crítica
- [ ] Rama principal protegida: solo entra código por pull request con tests en verde

### Fase 1. Login

- [x] ~~Spring valida firma, emisor, audiencia (el id del proyecto de Firebase) y vencimiento de cada token~~
- [x] ~~Los roles salen de la base, nunca de lo que manda el cliente~~
- [x] ~~CORS cerrado al dominio propio y App Check activado en el front~~ (App Check se exige en el backend con `APP_CHECK_EXIGIR=true`)
- [x] ~~Tests: sin token da 401, con rol equivocado da 403~~

### Fase 2. Canchas

- [x] Ids con UUID, no números correlativos que se puedan recorrer
- [x] Validación de todo lo que entra (fechas, rangos, textos) antes de tocar la base
- [x] Límite de pedidos por IP en los endpoints de consulta

### Fase 3. Reservas y abuso

- [x] Máximo 2 reservas en HOLD por usuario al mismo tiempo
- [x] Límite de pedidos en Redis: por ejemplo 10 intentos de reserva por minuto por usuario
- [ ] Teléfono verificado para poder reservar (la regla está lista detrás de `RESERVAS_EXIGIR_TELEFONO`; falta la verificación del teléfono)
- [x] Solo el dueño o el admin de ese club puede ver o cancelar una reserva (test que pruebe con otro usuario)
- [ ] Política de ausencias: tras 2 faltas sin aviso, la cuenta paga el 100% por adelantado

- [x] Máximo 3 turnos en lista de espera por usuario, y la oferta de un turno liberado es solo para el primero de la fila
- [x] El puntaje de asistencia lo calcula solo el servidor y el usuario no lo puede editar

### Fase 4. Pagos y webhook

- [x] El precio lo calcula el servidor; el monto que manda el cliente se ignora
- [x] El webhook valida la firma de Mercado Pago con la clave secreta y rechaza avisos viejos
- [x] Antes de confirmar, Spring consulta el pago a la API de Mercado Pago y compara monto, moneda y referencia de la reserva
- [x] Cada pago se procesa una sola vez (mp_payment_id único)
- [x] Los datos de tarjeta nunca pasan por nuestros servidores (Checkout Pro)
- [x] Todo reintegro queda registrado con quién lo pidió y cuándo

- [x] En un pago dividido, cada link queda atado a un jugador y a su monto; nadie puede pagar ni ver el link de otro
- [x] La suma de las partes es igual al precio de la reserva, calculada en el servidor

### Fase 5. Avisos

- [x] Reglas de Firestore: cada usuario lee solo sus documentos y ningún cliente escribe (probado en el emulador)
- [x] Los push no llevan datos personales, solo un aviso y un link a la app (texto fijo por tipo en la Function)

### Fase 6. Panel del club

- [x] Cada admin ve y toca solo su club (test con admin de otro club)
- [x] Registro de auditoría de cambios de precios, bloqueos y reservas manuales
- [x] Verificación en dos pasos para cuentas de admin (el backend exige el segundo factor de Firebase; falta activarlo en Firebase y la pantalla para enrolarlo)

- [x] El QR lleva solo un código generado por el servidor (token al azar de 256 bits, no se puede armar ni adivinar), sin datos personales; vence y sirve una sola vez
- [x] Solo un encargado de ese club puede registrar un check-in

### Fase 7. Ranking

- [ ] El ELO se calcula solo en el servidor y solo con resultados confirmados por el rival
- [ ] Tope de partidos rankeados entre los mismos dos jugadores por semana, para evitar inflar el ranking

### Fase 8. Lanzamiento

- [ ] Cumplir la Ley 25.326 de datos personales: política de privacidad, consentimiento y registro de la base ante la AAIP (confirmar el trámite)
- [ ] Borrar mi cuenta elimina o anonimiza los datos y deja las reservas pagas solo con lo que pide la ley contable
- [ ] El teléfono de un jugador lo ve solo el rival de una reserva confirmada
- [ ] Escaneo con OWASP ZAP sin hallazgos altos
- [ ] Cabeceras de seguridad (HSTS, CSP), backups cifrados y logs sin tokens ni datos personales

## Pantallas y endpoints por fase

Todos los endpoints van bajo `/api`, piden el token de Firebase y devuelven JSON; los de `/admin` piden el rol admin del club.

| Fase | Pantallas | Endpoints y servicios |
| --- | --- | --- |
| 1 | Login, Completar perfil, Perfil | `GET /me`, `PUT /me` |
| 2 | Inicio (canchas), Grilla de horarios | `GET /clubs`, `GET /clubs/{id}/courts`, `GET /courts/{id}/availability?date=` |
| 3 | Confirmar turno, Mis reservas, Detalle de reserva, Lista de espera, Perfil con puntaje de asistencia | `POST /bookings`, `GET /bookings/mine`, `GET /bookings/{id}`, `POST /bookings/{id}/cancel`, `POST /courts/{id}/waitlist`, `GET /waitlist/mine`, `DELETE /waitlist/{id}`, `POST /waitlist/{id}/accept` |
| 4 | Pago (salida a Mercado Pago), Dividir con el rival, Estado del pago compartido, Resultado del pago | `POST /bookings/{id}/checkout`, `POST /bookings/{id}/split`, `POST /bookings/{id}/players/{userId}/checkout`, `POST /webhooks/mercadopago` (sin token, valida firma) |
| 5 | Bandeja de notificaciones | `POST /me/devices`; Cloud Functions de push, recordatorio y aviso de lista de espera |
| 6 | Agenda del club, Bloqueos, Precios, Cobros, Escáner de QR; para el jugador, Mi QR de ingreso | `GET /admin/agenda?date=`, `POST /admin/blocks`, `PUT /admin/prices`, `POST /admin/bookings`, `GET /admin/payments?from=&to=`, `GET /bookings/{id}/qr`, `POST /admin/checkins` |
| 7 | Cargar resultado, Ranking, Perfil con ELO | `POST /matches`, `POST /matches/{id}/confirm`, `GET /rankings?clubId=`, `GET /users/{id}/rating-history` |
| 8 | Términos, Privacidad, Borrar mi cuenta | `DELETE /me` (dispara el borrado de datos) |

## Ideas diferenciales

Elegidas para la v1: pago dividido, lista de espera y puntaje de asistencia con check-in por QR, ya cargadas en sus fases. Las tres atacan los dos dolores del tenis amateur, organizar al rival y las canchas que quedan vacías, y suman unas 3 semanas al plan.

Lo que ya es estándar y no diferencia: reservar online con disponibilidad en vivo, seña o tarjeta en garantía con Mercado Pago, gestión del club con caja y estadísticas (AlquiláTuCancha, nota de Infonegocios), y partidos abiertos con nivel estimado del jugador (Playtomic).

| Idea | Qué hace | Fase | Costo aprox. | ¿En la v1? |
| --- | --- | --- | --- | --- |
| Pagá tu mitad | Cada jugador paga su parte con su propio link de Mercado Pago; el turno queda en HOLD hasta que pagan los dos | 4 | 1 semana | Sí |
| Lista de espera con aviso | Si un turno ocupado se libera, el primero en la lista recibe un push y 5 minutos para tomarlo | 3 y 5 | 3 a 4 días | Sí |
| Puntaje de asistencia + check-in con QR | Un QR de un solo uso marca la llegada; quien cumple sube su puntaje y reserva sin seña, quien falta paga adelantado | 3 y 6 | 1 semana | Sí |
| Reprogramación por lluvia | En canchas descubiertas, si el pronóstico pasa el umbral del club, ofrece mover el turno o cancelar sin cargo | 5 y 6 | 1 semana (necesita una API de clima) | v1.1 |
| Rival y cancha en un paso | Sugiere rivales de ELO parecido que están libres y reserva para los dos de una vez | 7 | 2 semanas o más | v1.1 |

Los costos son estimaciones de una persona trabajando sobre el plan; se ajustan cuando veamos el repo.

## Afuera de la v1 y riesgos

Quedan para la v1.1: reprogramación por lluvia, rival y cancha en un paso (matchmaking por ELO y horario), chat entre jugadores, torneos, abonos o turnos fijos, y app móvil nativa si la v1 sale web.

| Riesgo | Qué hacer |
| --- | --- |
| Doble reserva del mismo turno | Índice único en bookings + bloqueo en Redis; probarlo con pedidos simultáneos en la fase 3 |
| Webhook de Mercado Pago repetido o falso | Validar la firma, consultar el pago a la API y guardar mp_payment_id único |
| Pago aprobado después de vencer el HOLD | Si el turno sigue libre, confirmar; si no, reintegrar automático y avisar |
| Lógica repetida entre Spring y Cloud Functions | Las Functions solo avisan y limpian; ninguna decide estados |
| Horarios mal por zona horaria | Guardar todo en UTC y mostrar en hora de Argentina |
| Resultados de partidos falsos para subir ELO | El rival confirma el resultado; sin confirmación no suma |

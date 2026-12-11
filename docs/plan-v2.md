# TenisReserve: plan de la V2

Borrador para pensar la V2 mientras se lanza la V1. **Los agentes no arrancan nada de acá hasta que la V1 esté mergeada y en producción** (el flujo de `CLAUDE.md` sigue leyendo `docs/plan.md`). Cuando la V1 esté afuera, estas fases pasan a `docs/plan.md`.

## Qué buscamos con la V2

La V1 resuelve reservar y pagar en un club. La V2 apunta a que el jugador vuelva cada semana y a que el club no pueda trabajar sin la app:

1. **Llenar canchas vacías:** turnos fijos, partidos abiertos y rival sugerido.
2. **Bajar el trabajo del club:** abonos, lluvia y torneos sin planilla.
3. **Crecer a varios clubes:** que un club nuevo se sume solo y cobrarle por uso.

Cómo medimos: turnos ocupados por semana en el club piloto, jugadores que reservan 2 veces o más por mes, faltas por cada 100 turnos, y cuánto tarda un club nuevo en estar operando.

## Decisiones (tomadas por Claude, Nico puede cambiarlas)

- **App nativa con Capacitor**, envolviendo la web React que ya existe. Una sola base de código; React Native duplicaría todo el front. Va al final porque la PWA ya instala y recibe push.
- **Clima con Open-Meteo**: gratis, sin clave y con pronóstico por hora. Si un día hace falta más precisión, se cambia el proveedor detrás de una interfaz.
- **Chat en Firestore**, solo entre los jugadores de un turno y solo hasta 24 h después del partido. Nada de chat abierto entre desconocidos.
- **Cobro a clubes** con Mercado Pago Marketplace: el pago se divide y la comisión de la app se descuenta sola. Hasta tener varios clubes, abono mensual fijo y a mano.
- Toda regla nueva sigue en Spring Boot; Firebase solo refleja y avisa.

## Fases

Cada fase se parte en PR de backend y de front, como en la V1. Los costos son de una persona sobre este repo.

### Fase 9. Lo que deja la beta (1 semana)
- [ ] Exigir términos aceptados en el backend: reservas y pagos responden 403 `TERMINOS_PENDIENTES` si la versión aceptada no es la vigente (pendiente de Codex en el PR 18).
- [ ] Panel con números del club: ocupación por cancha y franja, faltas, ingresos por semana.
- [ ] Eventos de uso anónimos (sin datos personales) para medir lo de arriba.
- [ ] Arreglos que salgan de la beta con el club piloto.

Hecho cuando: el club ve su ocupación de la semana en el panel y una llamada directa a la API sin términos aceptados no puede reservar.

### Fase 10. Turnos fijos y abonos (1,5 semanas)
- [ ] El jugador pide un turno fijo (ej. martes 19 h por 3 meses); el club lo aprueba desde el panel.
- [ ] El backend genera las reservas semana a semana y avisa si una choca con un bloqueo del club.
- [ ] Cobro por mes con Mercado Pago (link mensual) o pago en el club; si no paga, el turno se libera con aviso.
- [ ] Faltar a un turno fijo cuenta como falta normal; dos seguidas suspenden el abono.

Hecho cuando: un abono de 3 meses crea las 12 reservas, cobra el primer mes y libera el turno si el segundo mes no se paga.

### Fase 11. Reprogramación por lluvia (1 semana)
- [ ] El club marca qué canchas son descubiertas y su umbral (mm de lluvia o % de probabilidad).
- [ ] Un job revisa el pronóstico de las próximas 12 h; si pasa el umbral, avisa a los jugadores con dos opciones: mover a otro horario libre o cancelar sin cargo.
- [ ] El reintegro de una cancelación por lluvia es automático y queda en la auditoría del club.
- [ ] El club puede anular el aviso ("la cancha está bien") desde el panel.

Hecho cuando: con un pronóstico simulado sobre el umbral, el jugador recibe el push, cancela sin cargo y le vuelve la plata.

### Fase 12. Rival y cancha en un paso (2 semanas)
- [ ] Partidos abiertos: un jugador reserva y deja lugar para rival(es) de un rango de ELO; los demás se suman y pagan su parte (usa Pagá tu mitad).
- [ ] Rival sugerido: según ELO parecido, horarios en que suele jugar y canchas libres, la app propone 3 rivales con un turno concreto.
- [ ] Invitación con aceptación: el turno queda en HOLD hasta que el rival acepta y paga, o se libera.
- [ ] El jugador elige si aparece en las sugerencias (por defecto no) y puede bloquear a alguien.

Hecho cuando: dos jugadores de ELO parecido reciben la sugerencia, uno invita, el otro acepta y paga, y el turno queda confirmado para los dos.

### Fase 13. Chat del partido (1 semana)
- [ ] Un chat por turno, solo para sus jugadores, abierto desde que se confirma hasta 24 h después.
- [ ] Mensajes en Firestore con reglas que solo dejan leer y escribir a los jugadores del turno; el backend crea el chat y lo cierra.
- [ ] Reportar un mensaje y bloquear a un jugador; el club ve los reportes de su club.
- [ ] Push por mensaje nuevo, agrupado para no molestar.

Hecho cuando: los dos jugadores de un turno chatean, un tercero no puede leer el chat ni con la API de Firestore, y al día siguiente del partido queda cerrado.

### Fase 14. Varios clubes y cobro a clubes (2 semanas)
- [ ] Alta de club por su cuenta: datos, canchas, horarios, precios y encargados, con revisión nuestra antes de publicarse.
- [ ] Buscador de clubes por zona y disponibilidad.
- [ ] Mercado Pago Marketplace: cada club conecta su cuenta y la comisión se descuenta en cada pago.
- [ ] Panel de administración propio (nosotros) para aprobar clubes y ver comisiones.

Hecho cuando: un club nuevo se da de alta, conecta Mercado Pago, se aprueba y recibe una reserva paga con la comisión ya descontada.

### Fase 15. App nativa (1,5 semanas)
- [ ] Capacitor sobre la web actual, con push nativo (FCM en Android, APNs en iOS) usando el mismo registro de dispositivos.
- [ ] Login con Google nativo y Sign in with Apple (Apple lo exige si hay login social).
- [ ] Publicar en Play Store y App Store (cuentas de desarrollador a nombre de Nico).

Hecho cuando: la app de las tiendas reserva, paga y recibe push igual que la web.

### Fase 16. Torneos (2 semanas)
- [ ] El club arma un torneo (eliminación o round robin) con categorías por ELO y cupo.
- [ ] Inscripción paga, cuadro automático y reserva de canchas para cada partido.
- [ ] Resultados cargados por los jugadores con confirmación del rival (como en la V1), que suman ELO.

Hecho cuando: un torneo de 8 jugadores se inscribe, se juega y el campeón queda en el cuadro con los ELO actualizados.

## Seguridad por fase

- **9:** el chequeo de términos va en el backend, no solo en la web. Los eventos de uso no llevan uid, email ni IP.
- **10:** un abono no puede generar reservas sobre bloqueos del club ni sobre turnos ya tomados (mismo índice único). El club aprueba; el jugador no se autoaprueba.
- **11:** el job de clima no decide cobros: solo ofrece opciones. El reintegro pasa por el mismo camino auditado que el resto. Límite de avisos por turno.
- **12:** las sugerencias muestran nombre y ELO, nunca teléfono ni email. Solo aparecen quienes lo activaron. Límite de invitaciones por día para evitar spam.
- **13:** reglas de Firestore probadas con el emulador (tercero no lee, nadie escribe con el chat cerrado). Largo máximo de mensaje, límite por minuto, y borrado del chat a los 30 días.
- **14:** cada encargado solo ve su club (ya está en la V1, se prueba con dos clubes). Los tokens de Mercado Pago de cada club van cifrados y en Secret Manager. Un club no aprobado no aparece ni recibe pagos.
- **15:** sin claves en la app; App Check con Play Integrity y App Attest. Deep links verificados (App Links y Universal Links).
- **16:** la inscripción paga usa el mismo flujo de pagos con webhook firmado. Solo el encargado del club edita el cuadro.

## Qué tiene que hacer Nico en la V2

- Elegir con el club piloto qué fase va primero después de la 9 (sugerencia: 10, porque los turnos fijos son la mitad de la ocupación de un club).
- Cuentas de desarrollador de Google Play (pago único) y Apple (anual) para la Fase 15.
- Definir la comisión o el abono a clubes para la Fase 14.

## Afuera de la V2

Pagos en cuotas, clases con profesor, ranking entre clubes, y cualquier venta de productos.

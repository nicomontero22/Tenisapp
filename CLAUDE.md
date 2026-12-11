# TenisReserve

App para reservar canchas de tenis: reservas con HOLD, pagos con Mercado Pago, avisos, panel del club y ranking ELO.
El plan completo, por fases y con su lista de seguridad, está en `docs/plan.md`.

## Estructura
- `backend/`: API Spring Boot 4 (Java 21), PostgreSQL + Flyway, Redis, Spring Security. Fuente de verdad.
- `web/`: front React 18 (Create React App + MUI).
- `functions/`: Cloud Functions de Firebase (Fase 5): solo mandan el push de cada aviso y limpian. `firebase.json` en la raíz.
- `docker-compose.yml`: entorno local completo.

## Comandos
- Todo local: `cp .env.example .env` (completar contraseñas) y `docker compose up --build`.
- Backend: `cd backend && ./mvnw -B verify` (tests con Testcontainers, necesita Docker).
- Front: `cd web && npm ci && npm start`; tests `CI=true npm test -- --watchAll=false`.
- Functions: `cd functions && npm ci && npm test`; con el emulador de Firestore `npm run test:emulador`.
- Avisos de punta a punta: `cd functions && npm run emuladores` y en otra terminal `cd backend && FIRESTORE_EMULATOR_HOST=127.0.0.1:8085 ./mvnw -B verify -Dtest=AvisosDePuntaAPuntaTest`.

## Equipo de agentes (`.claude/agents/`)
- `fullstack`: construye una fase en su rama.
- `pruebas`: escribe y corre los tests de la fase.
- `seguridad`: revisa el diff contra la lista de seguridad de la fase.

## Flujo por fase
1. Tomar la primera fase de `docs/plan.md` que tenga puntos sin tachar.
2. `fullstack` crea la rama `fase-<N>-<tema>` desde `main` y construye la fase.
3. `pruebas` escribe los tests del "Hecho cuando" y corre todas las suites.
4. `seguridad` revisa la rama. Un hallazgo Crítico o Alto vuelve a `fullstack` y se repiten 3 y 4.
5. Se tacha en `docs/plan.md` lo hecho y se abre un pull request contra `main` con:
   qué se hizo, hallazgos de seguridad y cómo se resolvieron, resultado de los tests, y qué tiene que cargar Nico.
6. **Solo Nico mergea.** Ningún agente mergea, aprueba ni empuja a `main`.
7. Si una fase es muy grande, se parte en varios PR chicos y se dice en el PR cuál parte cubre.

## Reglas
- Nunca claves en el repo: variables de entorno (lista en `.env.example`, siempre vacías) y Secret Manager en producción.
- Toda regla de negocio en Spring Boot. Firebase solo refleja y avisa.
- Migraciones: archivos nuevos `V<n>__*.sql`; nunca editar una que ya está en `main`.
- Fechas en UTC, ids UUID, endpoints bajo `/api` con token (salvo health y el webhook de Mercado Pago, que valida firma).
- Todo en español: código de dominio en inglés está bien, pero textos, commits y PR en español.

## Gastar pocos tokens
- A cada agente pasale solo la sección de su fase y los archivos que le tocan.
- `pruebas` y `seguridad` trabajan sobre el diff de la rama, no sobre todo el repo.
- PR chicos: una fase grande se parte en backend y front.
- Los agentes usan `model: sonnet`; para algo más difícil se puede subir a `opus` a mano.

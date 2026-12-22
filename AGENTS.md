---
description: Contexto arquitetural, invariantes de domínio, comandos de build/teste e gotchas do backend Spring Boot do Titureco Pro.
---

# AGENTS.md — Titureco Pro Backend (`backend_atracao_turisticas`)

> **Padrão de contexto para agentes de IA** (Antigravity, Orchestrator, Codex, Cursor, Copilot).
> Mantenha este arquivo enxuto (< 24 KB) e atualizado sempre que uma regra de domínio, contrato de API ou comando de verificação mudar.

## 1. Visão Geral & Ecossistema Multi-Repo

O **Titureco Pro** é uma plataforma de turismo com busca geoespacial (PostGIS), reservas com controle de concorrência por horário/vaga, pagamentos em sandbox (Mercado Pago Checkout Pro / Mock), trilha de auditoria e painel financeiro para guias.

| Repositório | Caminho local | Stack | Papel |
| :--- | :--- | :--- | :--- |
| **Backend (este repo)** | `/home/iago/IdeaProjects/backend_atracao_turisticas` | Java 17, Spring Boot 3.3.2, PostgreSQL 15 + PostGIS, Flyway, Redis, MapStruct, Micrometer | Domínio, persistência transacional, autenticação JWT, pagamentos e webhooks |
| **Frontend** | `/home/iago/IdeaProjects/titureco-frontend` | React 19, TypeScript, Vite, Tailwind CSS v4, TanStack Query v5, React Router v7, Leaflet | SPA para turistas, guias e admins (`http://localhost:5173`) |
| **API Gateway** | `/home/iago/GolandProjects/api_gateway` | Go 1.26, Redis Lua, Prometheus | Borda HTTP (`:8080`), rate limiting distribuído, HMAC-SHA256 e bypass de webhooks |

## 2. Evolução Histórica (Por que o código está assim)

1. **MVP Base:** CRUD de atrações com PostGIS (`ST_DWithin` / `findNearby`), JWT (access 15m + refresh 7d), RBAC (`TOURIST`, `GUIDE`, `ADMIN`), reservas simples e avaliações (exigindo reserva `COMPLETED`).
2. **Borda & Observabilidade:** Gateway Go com rate limit distribuído em Redis e métricas Prometheus + Actuator (`/actuator/health`, `/actuator/prometheus`).
3. **Titureco Pro (Fases 1–5):**
   - `V6`: `attraction_slots` (horários/capacidade), `payments`, `reservation_events` (auditoria), `webhook_events`, `idempotency_keys`.
   - Motor transacional de reserva com `PESSIMISTIC_WRITE` no slot, hold de 15 min (`PENDING_PAYMENT`), expiração automática (`ReservationExpirationJob`) e `Idempotency-Key`.
   - Pagamentos via `PaymentProvider` (`mock` ou `mercadopago`), webhook assinado por HMAC, reembolso automático (cancelamento com ≥ 24h de antecedência ou cancelamento de turma pelo guia) e `GET /api/v1/guide/analytics/summary`.
   - `V7` e `V8` (`db/dev`): seed completo + geração dinâmica de slots futuros de 30 dias via `generate_series`.
4. **Hardening, QA & Mensageria Durável:** Projeção nativa `AttractionSummaryProjection` em `/nearby`, `@AuthenticationPrincipal CustomUserDetails` em analytics, fluxo **strict slot-only**, notificações plugáveis (`V9`), pipeline DevSecOps (Gitleaks, Semgrep, Trivy, Actions pinadas por SHA), suíte **k6** (`load-tests/`) e **Transactional Outbox + RabbitMQ + DLQ + OpenTelemetry/Jaeger** (`V10`, entrega *at-least-once* com consumidor idempotente em `processed_events`).

## 3. Mapa do Código

- `src/main/java/br/ufpb/iago/backend/controller/`
  - `AuthController` (`/api/v1/auth/**`): login, register, refresh, logout
  - `AttractionController` (`/api/v1/attractions/**`): CRUD, busca geoespacial `/nearby`
  - `AttractionSlotController` (`/api/v1/attractions/{id}/slots/**`): criação individual/lote, listagem, cancelamento de turma
  - `ReservationController` (`/api/v1/reservations/**`): hold por slot, checkout, cancelamento, eventos, pagamentos
  - `WebhookController` (`/api/v1/webhooks/mercadopago`, `/api/v1/webhooks/mock`): confirmação assíncrona de pagamento
  - `GuideAnalyticsController` (`/api/v1/guide/analytics/summary`): KPIs financeiros do guia
  - `NotificationController` (`/api/v1/users/me/notification-preferences`, `/api/v1/notifications/mine`): preferências e histórico de notificações
  - `DlqAdminController` (`/api/v1/admin/dlq/**`): listagem e reprocessamento de mensagens DLQ (`ADMIN`)
  - `PrivacyController` (`/api/v1/users/me/data-export`, `/api/v1/users/me/anonymize`): portabilidade e anonimização LGPD (Art. 18)
  - `ReviewController`, `UserController`
- `src/main/java/br/ufpb/iago/backend/outbox/`: `OutboxService`, `OutboxRelayJob` (`FOR UPDATE SKIP LOCKED` + Publisher Confirms)
- `src/main/java/br/ufpb/iago/backend/messaging/`: `RabbitTopologyConfig`, `NotificationRabbitConsumer` (*at-least-once* + idempotência + TTL+DLX retry), `NotificationDeliveryProcessor`, `TraceContextHelper`, contratos `EventEnvelopeV1` / `ReservationEventPayloadV1`
- `src/main/java/br/ufpb/iago/backend/notification/`: `NotificationSender`, `MockEmailNotificationSender`
- `src/main/java/br/ufpb/iago/backend/payment/`: `PaymentProvider`, `MockPaymentProvider`, `MercadoPagoPaymentProvider`
- `src/main/java/br/ufpb/iago/backend/service/`: `ReservationService`, `PaymentService`, `AttractionSlotService`, `ReservationExpirationJob`, `ReservationAuditService`, `IdempotencyService`, `AttractionService`, `GuideAnalyticsService`, `NotificationService`, `DlqService`, `LgpdPrivacyService`
- `src/main/resources/db/migration/`: `V1`, `V3`, `V4`, `V5`, `V6`, `V9`, `V10`, `V11` (produção/testes)
- `src/main/resources/db/dev/`: `V2`, `V7`, `V8` (seed de desenvolvimento)

## 4. Comandos de Build, Teste & Verificação

> **Atenção:** A máquina pode ter Java 21 como padrão. **Sempre** fixe `JAVA_HOME` para Java 17 ao rodar Maven.

```bash
# Testes completos (unitários + integração com Testcontainers)
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn test

# Build completo sem rodar testes
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn package -DskipTests

# Verificação completa (como no CI)
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn clean verify

# Subir stack local (Postgres/PostGIS, Redis, Backend, Gateway, Prometheus)
docker compose up -d
```

## 5. Invariantes de Domínio & Regras Obrigatórias

- **Sem dados de cartão no sistema:** Pagamento ocorre exclusivamente via Checkout Pro / provedor externo (`checkoutUrl`).
- **Controle de concorrência:** Toda reserva em slot deve adquirir lock pessimista (`PESSIMISTIC_WRITE`) no `AttractionSlot` antes de debitar vagas. Nunca confiar em leitura otimista sem lock para capacidade.
- **Estados de reserva (`Status`):** `PENDING_PAYMENT`, `PENDING`, `CONFIRMED`, `COMPLETED`, `CANCELLED`, `EXPIRED`. Avaliação só é permitida para reserva `COMPLETED`.
- **Contrato de API:** Não alterar nomes de campos JSON sem sincronizar `titureco-frontend/src/types/api.ts` (ex.: `AttractionSlotResponseDTO` expõe `remainingSpots`, **não** `availableSpots`).
- **JPA / Hibernate:** `spring.jpa.open-in-view=false` e `ddl-auto=validate`. Toda alteração de schema exige nova migration Flyway (`V12__...`). Consultas paginadas/geoespaciais devem usar projeções ou `JOIN FETCH` dentro de `@Transactional(readOnly = true)` para evitar `LazyInitializationException` e N+1.
- **LGPD & Privacidade (`V11`):** Aceite de termos é registrado em `users.terms_accepted_at` / `privacy_accepted_at` / `terms_version`. Exclusão de conta usa **anonimização irreversível** (`anonymized_at != null`) + revogação de `refresh_tokens`, preservando integridade referencial e auditoria; contas anonimizadas não podem fazer login.
- **Mensageria (*at-least-once*):** Nunca alegar *exactly-once*. Eventos notificáveis são gravados em `outbox_events` na mesma transação da reserva, publicados com Publisher Confirms e deduplicados em `processed_events` (`(event_id, consumer_name)`). Novos contratos de evento devem incrementar `eventVersion` sem quebrar consumidores `v1`.
- **Segurança Spring:** Em controllers autenticados, use sempre `@AuthenticationPrincipal(errorOnInvalidType = true) CustomUserDetails` — **nunca** `@AuthenticationPrincipal User` (gera `NullPointerException` com HTTP 500).
- **CI / DevSecOps:** Em `.github/workflows/*.yml`, **todas** as GitHub Actions (`uses:`) devem ser pinadas por **commit SHA de 40 caracteres** (regra bloqueante do Semgrep).

## 6. Gotchas Conhecidos

- `REDIS_PASSWORD` vazio no `.env` local é esperado quando o Redis roda sem auth em dev (`spring.data.redis.password=${REDIS_PASSWORD:}`).
- O container `titureco_backend` no Docker Compose usa o JAR empacotado — após alterar código Java, reconstrua a imagem/JAR antes de testar via browser/E2E.
- Em testes de integração com MockMvc/JWT, sempre valide rotas novas em `SecurityIntegrationTest` para garantir que `@AuthenticationPrincipal` e RBAC funcionem com token real.

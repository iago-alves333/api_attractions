# 🏖️ Titureco Pro — API de Atrações Turísticas, Reservas e Pagamentos

API REST para gerenciamento de atrações turísticas com busca geoespacial (**PostGIS**), **horários com capacidade e anti-overselling** (lock pessimista + hold de 15 min), **checkout em sandbox (Mercado Pago / Mock, PCI SAQ-A)**, webhooks idempotentes, reembolsos automáticos, trilha de auditoria e painel financeiro do guia. Desenvolvida com **Spring Boot 3** e **Java 17**.

[![CI](https://github.com/iago-alves333/api_attractions/actions/workflows/ci.yml/badge.svg)](https://github.com/iago-alves333/api_attractions/actions/workflows/ci.yml)

---

## Stack

| Camada | Tecnologia |
|---|---|
| API Gateway | Go (`crypto-gateway` — Reverse Proxy, HMAC-SHA256, Rate Limit por rota, CORS em borda) |
| Linguagem | Java 17 |
| Framework | Spring Boot 3.3.2 |
| Banco de dados | PostgreSQL 15 + PostGIS (lock pessimista `FOR UPDATE` + `FOR UPDATE SKIP LOCKED` + `CHECK`) |
| Pagamentos | Mercado Pago Checkout Pro (Sandbox) + `MockPaymentProvider` (PCI SAQ-A, zero dados de cartão) |
| Cache | Redis |
| Autenticação | JWT (Access + Refresh Token com rotação) + HMAC-SHA256 (Webhooks) |
| Migrations | Flyway (`V1`–`V6`) |
| Mapeamento | MapStruct |
| Rate Limiting | Redis Lua Script por escopo (Gateway) / Bucket4j (fallback standalone) |
| Observabilidade | Spring Actuator + Micrometer (`titureco.*`) + Prometheus + Grafana + `log/slog` |
| Documentação | Swagger / OpenAPI 3 (SpringDoc) |
| CI | GitHub Actions |
| Containerização | Docker + Docker Compose |

---

## Arquitetura

```
┌──────────────┐     ┌──────────────────┐     ┌──────────────┐     ┌──────────────┐
│   Frontend   │────▶│  Crypto-Gateway  │────▶│   Backend    │────▶│ PostgreSQL   │
│  (Titureco)  │     │   Go (:8080)     │     │ Spring Boot  │     │  + PostGIS   │
└──────────────┘     │ RL + Booking RL  │     │ (rede intern)│     └──────────────┘
                     │ + HMAC M2M       │     └──────┬───────┘
                     └────────┬─────────┘            │
                              │                      ├──▶ Mercado Pago Sandbox (Checkout Pro / Refunds)
                              └──────────┬───────────┘
                                         ▼
                                  ┌──────────────┐
                                  │    Redis     │
                                  │ (Cache + RL) │
                                  └──────────────┘

┌──────────────┐     ┌──────────────┐
│  Prometheus  │────▶│   Grafana    │
│ (GW + Boot)  │     │ (dashboards) │
└──────────────┘     └──────────────┘
```

### Roles e permissões

| Role | Pode |
|---|---|
| `TOURIST` | Escolher horários/vagas (com hold de 15 min e `Idempotency-Key`), iniciar checkout, cancelar (reembolso automático com ≥24h), consultar histórico de eventos/pagamentos, escrever/editar/excluir reviews de passeios concluídos |
| `GUIDE` | Criar/editar/excluir suas atrações, gerenciar horários avulsos ou em lote (cancelamento reembolsa confirmadas em lote), confirmar/concluir reservas, consultar resumo financeiro e de ocupação |
| `ADMIN` | Gerenciar usuários, promover tourist → guide, tudo acima |

---

## Endpoints

### Autenticação (`/api/v1/auth`)

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `POST` | `/register` | Público | Registro de novo usuário |
| `POST` | `/login` | Público | Login (retorna access + refresh token) |
| `POST` | `/refresh` | Público | Rotaciona tokens atomicamente |
| `POST` | `/logout` | Autenticado | Blacklist do access token + revoga refresh tokens |
| `GET` | `/me` | Autenticado | Dados do usuário logado (`id`, `name`, `email`, `role`, `createdAt`) |
| `PUT` | `/me` | Autenticado | Atualizar perfil (nome, email, senha) |

### Atrações e Horários (`/api/v1/attractions`)

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `GET` | `/?guideId=` | Público | Listar atrações (paginado, filtro opcional por `guideId`) |
| `GET` | `/{id}` | Público | Buscar por ID |
| `GET` | `/nearby?lat=&lon=&radiusKm=` | Público | Busca geoespacial por raio |
| `GET` | `/search?keyword=&lat=&lon=&radiusKm=` | Público | Busca textual + geoespacial |
| `POST` | `/` | GUIDE, ADMIN | Criar atração |
| `PUT` | `/{id}` | GUIDE, ADMIN | Editar atração |
| `DELETE` | `/{id}` | GUIDE, ADMIN | Excluir atração (bloqueado se houver horários, reservas ou reviews vinculados) |
| `GET` | `/{id}/slots?from=&to=` | Público | Listar horários/turmas da atração com vagas disponíveis e preço efetivo |
| `POST` | `/{id}/slots` | GUIDE, ADMIN | Criar horário avulso com capacidade e preço opcional |
| `POST` | `/{id}/slots/batch` | GUIDE, ADMIN | Criar horários em lote por intervalo de datas e dias da semana |
| `PATCH` | `/{id}/slots/{slotId}/cancel` | GUIDE, ADMIN | Cancelar horário e reembolsar em lote reservas confirmadas |

### Reservas e Pagamentos (`/api/v1/reservations`)

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `POST` | `/` | TOURIST, ADMIN | Criar reserva (`slotId` + `quantity`, header opcional `Idempotency-Key`, lock pessimista no slot, hold de 15 min ou auto-confirmação se gratuita) |
| `GET` | `/` | TOURIST, ADMIN | Listar minhas reservas |
| `GET` | `/{id}` | TOURIST, ADMIN | Ver reserva específica |
| `POST` | `/{id}/checkout` | TOURIST, ADMIN | Criar ou reutilizar sessão de checkout (suporta `Idempotency-Key`) |
| `GET` | `/{id}/payments` | TOURIST, GUIDE, ADMIN | Listar tentativas de pagamento e reembolsos da reserva |
| `GET` | `/{id}/events` | TOURIST, GUIDE, ADMIN | Trilha de auditoria append-only (`reservation_events`) |
| `PATCH` | `/{id}/cancel` | TOURIST, ADMIN | Cancelar reserva (reembolso automático se ≥24h antes do passeio) |
| `PATCH` | `/{id}/confirm` | GUIDE, ADMIN | Confirmar reserva |
| `PATCH` | `/{id}/complete` | GUIDE, ADMIN | Marcar como concluída |
| `GET` | `/guide` | GUIDE, ADMIN | Reservas das atrações do guia |
| `GET` | `/guide/attractions/{id}` | GUIDE, ADMIN | Reservas de uma atração específica |

### Analytics do Guia (`/api/v1/guide/analytics`)

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `GET` | `/summary` | GUIDE, ADMIN | Receita confirmada, em hold, reembolsada, total/abertura de slots, ocupação média e contagem por status |

### Reviews (`/api/v1/reviews`)

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| `GET` | `/` | Público | Listar reviews |
| `GET` | `/{id}` | Público | Ver review |
| `GET` | `/attraction/{id}` | Público | Reviews de uma atração |
| `POST` | `/` | TOURIST | Criar review (requer reserva `COMPLETED` na atração) |
| `PUT` | `/{id}` | TOURIST | Editar review (autor) |
| `DELETE` | `/{id}` | TOURIST | Excluir review (autor) |

### Usuários (`/api/v1/users`) — ADMIN only

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/` | Criar usuário |
| `GET` | `/` | Listar usuários (paginado) |
| `GET` | `/{id}` | Buscar por ID |
| `DELETE` | `/{id}` | Remover usuário (bloqueado se houver vínculos) |
| `PATCH` | `/{id}/promote-guide` | Promover tourist → guide |

### Webhooks (`/api/v1/webhooks`)

| Método | Rota | Proteção | Descrição |
|---|---|---|---|
| `POST` | `/mercadopago` | Assinatura `x-signature` do Mercado Pago (validada no Spring Boot) | Recebe notificações de pagamento, consulta a API do provedor, confirma reserva ou executa auto-reembolso em pagamento tardio |
| `POST` | `/reservations/{id}/confirm` | HMAC-SHA256 interno no Gateway (`X-Timestamp` + `X-Signature`) | Confirma reserva pendente via callback M2M assinado |

### Documentação interativa

Swagger UI disponível em `http://localhost:8080/swagger-ui.html` ao rodar o backend diretamente (no Docker Compose com o Gateway na borda, apenas `/api/*` é exposto publicamente).

---

## Setup

### Pré-requisitos

- Docker e Docker Compose
- Java 17+ e Maven (para rodar fora do Docker)

### 1. Clonar e configurar

```bash
git clone https://github.com/iago-alves333/api_attractions.git
cd api_attractions

# Criar o .env a partir do exemplo
cp .env.example .env
```

Edite o `.env` com seus valores:

```env
DB_PASSWORD=uma_senha_forte
JWT_SECRET=gere_com_openssl_rand_hex_32
HMAC_SECRET=gere_com_openssl_rand_hex_32
ADMIN_SEED_PASSWORD=senha_do_admin_inicial
GF_ADMIN_PASSWORD=senha_grafana
PAYMENT_PROVIDER=mock # ou mercadopago (com MP_ACCESS_TOKEN e MP_WEBHOOK_SECRET)
```

### 2. Subir a infraestrutura

```bash
# Banco, Redis, Prometheus e Grafana
docker compose up -d db redis prometheus grafana
```

### 3. Rodar o backend

**Com Docker (tudo junto):**
```bash
docker compose up -d --build
```

**Localmente (dev com dados iniciais de exemplo):**
```bash
mvn clean package -DskipTests
java -jar target-maven/*.jar --spring.profiles.active=dev
```

### 4. Contas iniciais (Seed)

- **AdminSeeder (qualquer profile):** se `ADMIN_SEED_PASSWORD` estiver definida, cria automaticamente o admin `admin@admin.com` no primeiro boot.
- **Profile `dev` (`db/dev/V2__Insert_Initial_Data.sql`):** popula atrações em João Pessoa/PB e contas de teste com a senha `senha123`:
  - **Admin:** `admin@titureco.com`
  - **Guias:** `guia1@titureco.com`, `guia2@titureco.com`
  - **Turistas:** `turista1@titureco.com`, `turista2@titureco.com`

### 5. Acessar os serviços

| Serviço | URL |
|---|---|
| API (via Gateway) | http://localhost:8080 |
| Swagger (standalone) | http://localhost:8080/swagger-ui.html |
| RabbitMQ Management | http://localhost:15672 |
| Jaeger UI (traces OpenTelemetry) | http://localhost:16686 |
| pgAdmin | http://localhost:5050 |
| Prometheus | http://localhost:9090 |
| Grafana | http://localhost:3000 |

---

## Observabilidade

O Prometheus coleta métricas do **Crypto-Gateway** (`/metrics`: `gateway_http_requests_total`, `gateway_http_request_duration_seconds`) e do **Spring Actuator** (`/actuator/prometheus`) a cada 15s, incluindo os contadores de domínio do Titureco Pro:

- `titureco_reservations_created_total` (`type=free|paid`)
- `titureco_reservations_oversell_rejected_total`
- `titureco_reservations_expired_total`
- `titureco_webhooks_processed_total` (`status=processed|duplicate|ignored|invalid_signature`)
- `titureco_payments_refunded_total` (`actor=tourist|guide|admin`)
- `titureco_payments_late_refunded_total`
- `titureco_notifications_total` (`status=sent|skipped_by_preference|failed`, `channel=email`)
- `titureco_outbox_published_total`
- `titureco_messaging_retries_total` (`attempt=1|2`)
- `titureco_messaging_dlq_total`
- `titureco_messaging_duplicates_skipped_total`

### Mensageria Durável (Transactional Outbox + RabbitMQ + OpenTelemetry)

A publicação de eventos de reserva/pagamento usa **PostgreSQL Transactional Outbox** (`V10`: `outbox_events`, `processed_events`, `dlq_messages`) + **RabbitMQ** com semântica **at-least-once e consumidor idempotente** (sem alegar *exactly-once*):

- **Contratos versionados (`v1`):** `EventEnvelopeV1<ReservationEventPayloadV1>` com routing key `reservation.<event_type>.v1` e headers `x-event-id`, `x-event-version`, `x-retry-count` e `traceparent`.
- **Confiabilidade na publicação:** `OutboxRelayJob` usa `FOR UPDATE SKIP LOCKED`, Publisher Confirms correlacionados e backoff exponencial.
- **Retry com TTL+DLX e DLQ:** falhas percorrem `titureco.notifications.retry.5s.q` → `titureco.notifications.retry.30s.q` → `titureco.notifications.dlq` (`dlq_messages` com `status=PENDING_REVIEW`).
- **Admin DLQ API (`ADMIN`):** `GET /api/v1/admin/dlq?status=PENDING_REVIEW` e `POST /api/v1/admin/dlq/{id}/reprocess`.
- **Rastreamento OpenTelemetry:** contexto W3C `traceparent` propagado da requisição HTTP → `outbox_events` → headers AMQP → consumidor, exportado via OTLP para o **Jaeger UI (`http://localhost:16686`)**.

### Privacidade & LGPD (Portfólio — `V11`)

- **Aceite versionado no cadastro:** `POST /api/v1/auth/register` aceita `acceptedTerms` e `termsVersion`, gravando `terms_accepted_at`, `privacy_accepted_at` e `terms_version` em `users`.
- **Portabilidade (Art. 18, V):** `GET /api/v1/users/me/data-export` gera download JSON com perfil, preferências, reservas, avaliações e notificações.
- **Eliminação por anonimização (Art. 18, VI):** `POST /api/v1/users/me/anonymize` anonimiza nome/e-mail, invalida senha, revoga `refresh_tokens` e bloqueia novos logins sem quebrar histórico transacional.

Para configurar o Grafana:
1. O provisioning automático (`infra/grafana/provisioning/`) já conecta **Prometheus**, **Jaeger** e o dashboard **Titureco Pro — Overview** no primeiro boot.
2. Acesse `http://localhost:3000` (user: `admin`, senha: definida em `GF_ADMIN_PASSWORD`) e abra a pasta **Titureco Pro**.

### Profiles opcionais do Docker Compose

- **Padrão (`docker compose up -d --build`):** sobe `db`, `redis`, `rabbitmq`, `backend`, `gateway`, `jaeger`, `prometheus` e `grafana`.
- **Ferramentas (`--profile tools`):** inclui o **pgAdmin** (`http://localhost:5050`).
- **Stack completa (`--profile full`):** inclui o **frontend** React servido por Nginx (`http://localhost:5173`).

---

## Testes

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn test
```

A suíte conta com **195 testes automatizados** (unitários com JUnit 5/Mockito, slice/segurança e testes de integração reais com **Testcontainers PostGIS + RabbitMQ + Flyway** cobrindo concorrência com 30 threads contra overselling, idempotência, expiração de hold, webhooks, reembolso 24h, cancelamento em lote de slot, analytics do guia, notificações plugáveis, transactional outbox, retry TTL+DLX, DLQ/reprocessamento, deduplicação *at-least-once* e autoatendimento LGPD).

### Testes de Carga (k6)

Os cenários críticos estão em [`load-tests/`](load-tests/README.md):

- **Busca PostGIS (`/nearby`):** 5.098 reqs (145,29 req/s), `p95=11,06ms`, `p99=16,00ms`, `0,00%` erros.
- **Disputa de vagas (`5` vagas vs `15` VUs):** `5` x `201`, `10` x `409`, `0` x `5xx`, `5/5` replays idempotentes e **0 oversell** (`remainingSpots=0`).
- **Rate limit no Gateway Go (`20/min`):** burst de 30 reqs com `10` x `429` (`Retry-After`, `X-RateLimit-Remaining: 0` e CORS preservado) e `0` x `5xx`.

---

## Variáveis de ambiente

| Variável | Descrição | Default |
|---|---|---|
| `DB_HOST` | Host do PostgreSQL | `localhost` |
| `DB_PORT` | Porta do PostgreSQL | `5434` |
| `DB_NAME` | Nome do banco | `titureco` |
| `DB_USER` | Usuário do banco | `postgres` |
| `DB_PASSWORD` | Senha do banco | `sua_senha_segura` |
| `JWT_SECRET` | Chave secreta para assinar JWT (min 32 chars) | — |
| `JWT_EXPIRATION` | Expiração do access token (ms) | `900000` (15min) |
| `JWT_REFRESH_EXPIRATION` | Expiração do refresh token (ms) | `604800000` (7d) |
| `REDIS_HOST` | Host do Redis | `localhost` |
| `REDIS_PORT` | Porta do Redis | `6379` |
| `REDIS_PASSWORD` | Senha do Redis (opcional) | vazio |
| `CORS_ALLOWED_ORIGINS` | Origens permitidas no CORS (separadas por vírgula) | `http://localhost:5173,http://localhost:3000` |
| `ADMIN_SEED_PASSWORD` | Senha do `admin@admin.com` criado no primeiro boot | vazio (desativado) |
| `PAYMENT_PROVIDER` | Provedor de pagamento (`mock` ou `mercadopago`) | `mock` |
| `MP_ACCESS_TOKEN` | Access token sandbox/produção do Mercado Pago | vazio |
| `MP_WEBHOOK_SECRET` | Segredo HMAC do webhook do Mercado Pago | vazio |
| `MP_WEBHOOK_URL` | URL pública de callback do webhook Mercado Pago | `http://localhost:8080/api/v1/webhooks/mercadopago` |
| `MP_SANDBOX` | Usa `sandbox_init_point` do Mercado Pago | `true` |
| `FRONTEND_URL` | URL base do frontend para `back_urls` de retorno | `http://localhost:5173` |
| `RESERVATION_HOLD_MINUTES` | Tempo de hold (minutos) antes de expirar reserva não paga | `15` |
| `RESERVATION_REFUND_WINDOW_HOURS` | Antecedência mínima (horas) para reembolso automático pelo turista | `24` |
| `RATE_LIMIT_ENABLED` | Ativa/desativa `RateLimitFilter` do Spring (`false` atrás do Gateway) | `true` (`false` no Compose) |
| `GATEWAY_CONTEXT` | Caminho do repositório `api_gateway` para build no Compose | `../../GolandProjects/api_gateway` |
| `HMAC_SECRET` | Chave secreta HMAC-SHA256 do Gateway (min 32 chars) | — |
| `HMAC_TOLERANCE` | Janela anti-replay do `X-Timestamp` no Gateway | `5m` |
| `HMAC_PROTECT_ALL` | Exige HMAC em todo `/api/` (além de `/api/v1/webhooks/`) | `false` |
| `GATEWAY_RATE_LIMIT_REQUESTS` | Limite geral de requisições por IP na janela do Gateway | `100` |
| `GATEWAY_RATE_LIMIT_WINDOW` | Janela de rate limit geral do Gateway | `1m` |
| `BOOKING_RATE_LIMIT_REQUESTS` | Limite mais restritivo para `POST /reservations` e `/checkout` | `20` |
| `BOOKING_RATE_LIMIT_WINDOW` | Janela de rate limit de reserva/checkout | `1m` |
| `NOTIFICATION_RATE_LIMIT_REQUESTS` | Limite para rotas de notificações e preferências | `30` |
| `NOTIFICATION_RATE_LIMIT_WINDOW` | Janela de rate limit de notificações | `1m` |
| `GATEWAY_REDIS_DB` | Banco Redis usado pelo Gateway | `1` |
| `FRONTEND_CONTEXT` | Caminho do repositório `titureco-frontend` para o profile `full` | `../titureco-frontend` |

---

## Estrutura do projeto

```
src/main/java/br/ufpb/iago/backend/
├── config/          # SecurityConfig, CorsConfig, RateLimitConfig, OpenApiConfig, AdminSeeder
├── controller/      # Auth, Attraction, AttractionSlot, Reservation, GuideAnalytics, Review, User, Webhook
├── dto/             # Request e Response DTOs (Java Records + Bean Validation)
├── exception/       # Exceções de domínio + GlobalExceptionHandler
├── mapper/          # MapStruct mappers
├── metrics/         # ProMetrics (contadores Micrometer/Prometheus)
├── model/           # User, Attraction, AttractionSlot, Reservation, Payment, ReservationEvent, IdempotencyKey, WebhookEvent, Review, RefreshToken
├── payment/         # PaymentProvider (port), MercadoPagoPaymentProvider, MockPaymentProvider
├── repository/      # Spring Data JPA (PostGIS, @EntityGraph, lock pessimista, SKIP LOCKED, agregações financeiras)
├── security/        # JwtAuthenticationFilter, JwtService, CustomUserDetails, RateLimitFilter, HashUtils
└── service/         # Regras de negócio, idempotência, auditoria, expiração agendada e analytics
```

---

## Licença

Este projeto foi desenvolvido como trabalho acadêmico na **UFPB** (Universidade Federal da Paraíba).

# Modelo de dados

PostgreSQL 16, esquema controlado por Flyway (`src/main/resources/db/migration`), `ddl-auto=validate`.

## Migrations

| Versão | Arquivo | Conteúdo |
|---|---|---|
| V1 | `create_users_and_wallets` | `users` (inclui `document` único) e `wallets` |
| V2 | `create_refresh_tokens` | refresh tokens |
| V3 | `create_email_verification_tokens` | tokens de verificação de e-mail |
| V4 | `create_password_reset_tokens` | tokens de redefinição de senha |
| V5 | `create_transactions` | `transactions` |
| V6 | `add_wallet_version` | `wallets.version BIGINT` (lock otimista) |
| V7 | `allow_deposit_transactions` | `sender_wallet_id` anulável; tipo `DEPOSIT`; checks de coerência tipo × remetente |
| V8 | `create_idempotency_keys` | `idempotency_keys` (`response_body JSONB`, único por usuário+operação+chave) |
| V9 | `create_audit` | `audit_events` (append-only por trigger), `revinfo`, `users_aud`, `wallets_aud`, `transactions_aud` |
| V10 | `create_wallet_limits` | `wallet_limits`, `wallet_limits_aud`, índices em `transactions` por carteira+`created_at` |
| V11 | `create_outbox_events` | `outbox_events` + índice parcial dos não publicados (Fase 3) |
| V12 | `create_notification_preferences` | `notification_preferences` (Fase 3) |
| V13 | `create_notification_deliveries` | `notification_deliveries` (Fase 3) |
| V14 | `add_outbox_retry_and_parking` | `outbox_events.available_at` e `parked_at`; índice parcial `idx_outbox_events_pending` (A01) |
| V15 | `add_retention_indexes` | Índices `idx_outbox_events_published_at` (parcial) e `idx_notification_deliveries_delivered_at` (A03) |
| V16 | `add_transaction_origin` | `transactions.initiated_by` (`USER`/`AUTOMATION`, padrão `USER`) e `automation_rule_id`; checks de coerência; colunas também em `transactions_aud` (A06) |
| V17 | `add_audit_system_actor` | `audit_events.actor_system`; checks de coerência entre `actor_type`, `actor_system` e `actor_user_id` (A07) |

| V18 | `create_notifications` | `notifications` (histórico) + índices `idx_notifications_user_created` e `idx_notifications_user_unread` (parcial) (B02) |

| V19 | `add_notification_type_and_frequency` | `notification_preferences.frequency` (`IMMEDIATE`/`DAILY_DIGEST`; push só `IMMEDIATE`), `notification_type_preferences`, `notification_digests` (B03) |

Próxima versão livre: **V20**. Convenção: `V<n>__<verbo_objeto>.sql`; constraints nomeadas `fk_`, `uk_`, `ck_`, `idx_`.

## Tabelas de negócio

```text
users ──1:1── wallets ──1:0..1── wallet_limits
  │              │
  │              ├── transactions (sender_wallet_id? , receiver_wallet_id)
  │
  ├── refresh_tokens
  ├── email_verification_tokens
  ├── password_reset_tokens
  ├── idempotency_keys
  ├── notification_preferences
  ├── notification_type_preferences
  ├── notification_digests
  ├── notification_deliveries
  └── notifications

outbox_events (sem FK; aggregate_id = id do agregado, ex.: transação)
```

- **users:** `id`, `name`, `email`, `password_hash`, `document` (única), `email_verified`, `created_at`, `updated_at`.
- **wallets:** `id`, `user_id`, `balance NUMERIC(19,2)`, `currency` (BRL), `version`, timestamps.
- **transactions:** `id`, `sender_wallet_id` (nulo em `DEPOSIT`), `receiver_wallet_id`, `type` (`TRANSFER`/`DEPOSIT`),
  `status`, `amount`, `currency`, `description`, `created_at`, `completed_at`, `failed_at`, `failure_reason`,
  `initiated_by` (`USER`/`AUTOMATION`), `automation_rule_id` (preenchido **somente** quando `AUTOMATION`, garantido por
  `ck_transactions_automation_has_rule`; FK para a tabela de regras virá no F4-01).
  O enum Java tem `PENDING`/`COMPLETED`/`FAILED`, mas o check do banco (V5) só aceita `COMPLETED` e `FAILED`;
  hoje o código só cria transações `COMPLETED` (falhas ficam na auditoria, não em `transactions`).
- **wallet_limits:** uma linha por carteira; colunas anuláveis (nulo = usa o limite global); `version` para lock otimista.

## Tabelas de suporte

- **idempotency_keys:** `user_id`, `idempotency_key`, `operation` (`TRANSFER_CREATE`/`DEPOSIT_CREATE`), `request_hash`,
  `response_status`, `response_body`, `created_at`, `expires_at`. Limpeza diária de expiradas.
- **audit_events:** `occurred_at`, `actor_type` (`USER`/`SYSTEM`/`ANONYMOUS`), `actor_user_id`, `action`, `resource_type`,
  `resource_id`, `outcome` (`SUCCESS`/`FAILURE`), `failure_code`, `metadata JSONB`, `ip`, `request_id`.
  Trigger impede UPDATE/DELETE. `actor_system` (A07) nomeia o componente quando `actor_type = SYSTEM` (ex.: `automation`);
  nesse caso `actor_user_id` é o usuário em nome de quem o sistema agiu (pode ser nulo). `USER` exige `actor_user_id`;
  `ANONYMOUS` não pode tê-lo.
- **outbox_events:** `id` (= `eventId`), `event_type`, `aggregate_id`, `payload JSONB`, `request_id`, `created_at`,
  `published_at` (nulo = pendente), `attempts`, `last_error`, `available_at` (quando pode ser pega de novo: espera entre
  tentativas ou reserva de quem está publicando), `parked_at` (desistência: teto de tentativas ou linha ilegível).
  Publicadas há mais de 30 dias são apagadas pelo `EventRetentionJob` (03h30, America/Sao_Paulo); pendentes e
  estacionadas nunca são apagadas por idade.
- **notification_preferences:** (`user_id`, `channel`) único, `enabled`, `frequency` (`IMMEDIATE`/`DAILY_DIGEST`; check impede resumo no push), timestamps; `ON DELETE CASCADE` em `users`.
- **notification_type_preferences:** (`user_id`, `type`) único, `enabled`, timestamps. Sem linha = tipo ligado (B03).
- **notification_digests:** `user_id` (PK), `sent_until`: até onde o histórico já entrou num resumo diário. Gravada ao mudar o e-mail para `DAILY_DIGEST` (o primeiro resumo começa ali) e a cada resumo (B03).
  Sem linha = padrão do canal (push ligado, e-mail desligado).
- **notifications:** histórico (caixa de entrada no app). (`event_id`, `user_id`) único, `kind`, `title`, `body`, `created_at`, `read_at` (nulo = não lida); `ON DELETE CASCADE` em `users`. Gravada pelo `NotificationDispatcher` antes de qualquer canal e independente das preferências (B02). Sem retenção por idade por enquanto (#39).
- **notification_deliveries:** (`event_id`, `user_id`, `channel`) único, `delivered_at`. Garante entrega única por canal
  na reentrega; não é histórico de notificações. Apagadas após 90 dias pelo `EventRetentionJob`.
- **revinfo + `*_aud`:** histórico do Envers (`rev`, `revtype`); `revinfo` guarda `user_id` e `request_id`.
  `users_aud` não contém `password_hash`.

## Enums relevantes

- `AuditAction`: `USER_REGISTERED`, `LOGIN_SUCCEEDED`, `LOGIN_FAILED`, `LOGOUT`, `EMAIL_VERIFIED`, `PASSWORD_RESET_REQUESTED`,
  `PASSWORD_RESET_COMPLETED`, `TRANSFER_CREATED`, `TRANSFER_REJECTED`, `DEPOSIT_CREATED`, `DEPOSIT_REJECTED`, `LIMITS_UPDATED`.
- `AuditResourceType`: `USER`, `WALLET`, `TRANSACTION`, `SESSION`.
- `TransactionType`: `TRANSFER`, `DEPOSIT`, `WITHDRAW`, `REFUND`, `FEE` — o check `ck_transactions_type` só aceita
  `TRANSFER` e `DEPOSIT` (pendência #34). `TransactionStatus`: `PENDING`, `COMPLETED`, `FAILED`
  (atenção: o check `ck_transactions_status` do banco não inclui `PENDING` — relevante para a Fase 6, Pix assíncrono).
- `IdempotentOperation`: `TRANSFER_CREATE`, `DEPOSIT_CREATE` (coluna sem check; valor novo não exige migration).
- `NotificationChannelType`: `PUSH` (sempre ligado, não alterável), `EMAIL` (opcional).

## Nota operacional

Se o banco local do `docker-compose` já rodou uma migration que foi alterada depois, recriar o volume:
`docker compose down -v`. Os testes usam container novo e não são afetados.

# Arquitetura — visão geral

Monólito modular em Spring Boot. Pacote base: `ElFabrica.Wallet_pay` (`src/main/java`).

## Módulos (pacotes)

```text
ElFabrica.Wallet_pay
├── user/          cadastro, validação de CPF/CNPJ, gateway do CNPJ.ws
├── auth/          login, JWT, refresh, verificação de e-mail, recuperação de senha
├── wallet/        saldo, depósito, extrato, limites de operação
├── transaction/   transferência, comprovante, entidade Transaction, evento TransferCompleted (event/)
├── notification/  notificações: canais (push, e-mail), preferências, entrega idempotente, PushGateway (stub)
├── audit/         eventos de auditoria (audit_events) + revisão do Envers
├── common/
│   ├── error/        ErrorCode, BusinessException, GlobalExceptionHandler, 401/403 em JSON
│   ├── event/        DomainEvent, EventPublisher/EventHandler (portas), OutboxRecorder, OutboxPublisherJob
│   │   └── rabbit/   adaptador RabbitMQ — único lugar onde AMQP é permitido (ArchitectureBoundaryTest)
│   ├── email/        EmailSender (porta) + SmtpEmailSender
│   ├── idempotency/  Idempotency-Key, hash do payload, job de limpeza
│   ├── worker/       grupos de workers (schedulers por grupo) e SingleInstanceJobLock (advisory lock)
│   ├── money/        Money (parse/format), InvalidAmountException
│   └── web/          RequestIdFilter (X-Request-Id + MDC)
└── config/        Security, Clock, Resilience (retry), HttpClient (timeouts), OpenAPI
```

Módulo previsto para a Fase 4: `automation/` (`docs/core.md` §6).

Cada módulo de negócio segue o mesmo desenho interno:

| Subpasta | Conteúdo |
|---|---|
| `controllers/` | **Somente** controllers (spec 09) |
| `dto/` | Contratos HTTP com sufixo `DTO` |
| `service/` | Use cases, serviços, comandos (`*Command`), resultados (`*Result`) e exceções de negócio |
| `domain/` | Entidades JPA e enums |
| `repository/` | Spring Data |
| `infra/` | Adaptadores externos (CNPJ.ws; envio de e-mail simulado em log) |

Tabelas de infraestrutura com SQL específico do PostgreSQL (`ON CONFLICT`, `jsonb`, `skip locked`) usam `JdbcClient` em vez
de JPA: `audit_events`, `idempotency_keys`, `outbox_events`, `notification_preferences`, `notification_deliveries`.

## Fluxo de um evento (Fase 3)

```text
UseCase (@Transactional)
  └─ OutboxRecorder.record     grava em outbox_events na mesma transação (MANDATORY)
OutboxWorkers (2 workers em paralelo, cada um a cada 2 s) → OutboxPublisherJob
  └─ reserva (1 comando)      até 100 pendentes com available_at <= agora, for update skip locked, available_at += 1 min
  └─ fora de transação        publica cada um, espera confirmação do broker, marca published_at
                              falha: attempts+1, nova tentativa em 5 s, 10 s, 20 s… (teto 5 min); 5ª falha → parked_at
                              linha ilegível → parked_at na hora; falha do broker encerra o lote e devolve o resto
RabbitMQ: tópico walletpay.events, routing key = tipo do evento
  └─ fila walletpay.<consumidor>.<tipo> (+ .dlq)   uma por EventHandler; 3 retentativas com backoff, depois DLQ
      └─ EventHandler.handle   idempotente (ex.: notification_deliveries por evento+usuário+canal)
```

Entrega é *at-least-once* e sem garantia de ordem (uma linha esperando nova tentativa é ultrapassada pelas mais novas).
Linhas estacionadas (`parked_at`) ficam no banco e mensagens que esgotaram as retentativas ficam na DLQ; as duas se
consultam e reprocessam pelos endpoints `/actuator/outbox` e `/actuator/deadletters` (porta de gestão; porta `DeadLetters`
com adaptador RabbitMQ). O `FailedEventsMonitor` (a cada 1 min, `walletpay.events.monitor.interval`) publica os gauges
`walletpay.outbox.pending`, `walletpay.outbox.parked`, `walletpay.outbox.oldest.pending.age` e
`walletpay.events.dead.letters{queue}` e escreve `WARN` quando um desses números cresce. O `EventMetrics` (A08) conta e
mede o fluxo: `walletpay.outbox.published{type}`, `walletpay.outbox.publish.failures{type}`,
`walletpay.outbox.parked.events{type,reason}`, `walletpay.outbox.publish.duration{type,outcome}`, `walletpay.outbox.delay{type}`
(da gravação à publicação) e `walletpay.events.handled{consumer,type,outcome}` (cada tentativa de entrega). Tags só de
baixa cardinalidade (nunca ids). Consulta em `/actuator/metrics` na porta de gestão; exportação para Prometheus é o G04.

Eventos emitidos (todos com `aggregate_id` = id da transação, gravados na mesma transação da operação):

| Evento | Quando | Payload |
|---|---|---|
| `TransferCompleted` | transferência concluída | `transactionId`, `amount`, `currency`, `senderUserId`, `receiverUserId` |
| `DepositCompleted` | depósito creditado | `transactionId`, `userId`, `walletId`, `amount`, `currency`, `balanceAfter` |
| `MoneyReceived` | dinheiro entrou numa carteira (depósito ou transferência) — gatilho de "quando entrar dinheiro" | `transactionId`, `source` (`DEPOSIT`/`TRANSFER`), `receiverUserId`, `receiverWalletId`, `senderUserId` (nulo no depósito), `amount`, `currency`, `balanceAfter` |

`balanceAfter` é o saldo logo após a operação (retrato, não o saldo atual). `BalanceUpdated` não existe (avaliado no A05).
Os três eventos levam também `initiatedBy` (`USER`/`AUTOMATION`) e `automationRuleId` (A06), vindos do
`OperationOrigin` da operação. A API sempre usa `OperationOrigin.user()`; só código interno (motor da Fase 4) pode passar
`OperationOrigin.automation(ruleId)` em `TransferCommand`. O depósito é sempre `USER`.
Consumidores de notificação (`consumerName = notifications`): `TransferCompletedHandler` avisa remetente e destinatário;
`DepositReceivedHandler` (B01) consome `MoneyReceived` e só age em `source = DEPOSIT` ("Depósito confirmado", sem o saldo),
porque o destinatário de transferência já é avisado pelo `TransferCompleted`. Formatação comum em `NotificationText`.
E-mails de conta (verificação, recuperação de senha) usam o `AfterCommitEmailSender`: o envio só acontece depois do commit da transação que criou o token, e uma falha de SMTP vira `WARN` (sem o conteúdo) em vez de desfazer o cadastro; o usuário pede reenvio (B04).
Todo e-mail é montado pelo `EmailTemplate` (`common/email`): título, parágrafos, botão, código e lista, renderizados em texto puro e em HTML com estilo inline e todo valor escapado; o `SmtpEmailSender` manda multipart quando há HTML (B06).
O `NotificationDispatcher` grava o histórico (`notifications`) e entrega só nos canais "imediatos" (`NotificationPreferenceService.immediateChannels`): nenhum se o tipo está silenciado; e-mail fica de fora se está em `DAILY_DIGEST`. O `NotificationDigestJob` (cron `walletpay.notifications.digest.cron`, padrão 8h de Brasília, workers de manutenção, lock de instância única) manda um e-mail-resumo com o histórico desde o último resumo, sem os tipos silenciados; se o envio falha, a marca não avança e o próximo resumo inclui tudo.
Configuração em `walletpay.events.outbox.*` (`OutboxProperties`). Handlers rodam sem `SecurityContext`; o `requestId` do evento vai para o MDC.

## Fluxo de uma requisição

```text
Cliente
  └─ RequestIdFilter           gera/valida X-Request-Id e põe no MDC
      └─ Spring Security       JWT (resource server); 401/403 em ApiErrorResponse
          └─ Controller        valida DTO e header Idempotency-Key
              └─ Service       camada externa: RetryTemplate, sem transação, audita falha
                  └─ UseCase   @Transactional: idempotência → limites → saldo → movimentação → audita sucesso
                      └─ Repository / JdbcClient → PostgreSQL
```

Detalhes do núcleo financeiro em [operações de saldo](operacoes-de-saldo.md).

## Princípios arquiteturais em vigor

1. **Toda operação que altera saldo** tem duas camadas (externa com retry, interna transacional) — regra obrigatória.
2. **Erro de negócio = `BusinessException` + `ErrorCode`**; o mesmo código vai para a resposta HTTP e para `audit_events.failure_code`.
3. **Um único relógio** (`Clock` em `config/ClockConfig`) para `created_at`, limites e testes.
   Exceção a corrigir: entidades e serviços de auth ainda usam `Instant.now()` (pendência #33).
4. **Dinheiro sempre via `Money`**; string com 2 casas na API; `NUMERIC(19,2)` no banco.
5. **Auditoria em duas camadas:** eventos de intenção/resultado (`audit_events`) + histórico de estado (Envers).
6. **`ddl-auto=validate`**: o esquema só muda por migration Flyway.
7. Testes: Mockito permitido (T29); fakes por subclasse ou `java.lang.reflect.Proxy` continuam válidos. Texto para o
   usuário final em português com acento; código e logs em inglês (T31).
8. **Operação de negócio nunca depende do broker:** só grava no outbox; publicação e consumo ficam atrás das portas de
   `common/event`.
9. **Tarefas em segundo plano rodam em grupos de workers** (`common/worker`, `walletpay.workers.*`), cada grupo com
   threads próprias e nomeadas: `outbox-worker-N` (2) publica o outbox; `maintenance-worker-N` (1) roda monitor e
   limpezas. Todo `@Scheduled` declara `scheduler = WorkersConfig.MAINTENANCE` (ou outro grupo). Tarefa que só pode rodar
   em uma instância por vez (limpezas diárias) usa `SingleInstanceJobLock` (advisory lock do Postgres; a outra instância
   pula a execução). No desligamento, os workers esperam até 30 s as tarefas em curso.

## Stack e dependências

Spring Boot 4.1.0 (Web MVC, Security + OAuth2 resource server, Data JPA, Validation, Actuator, Flyway, AMQP, Mail),
Hibernate 7.4.1 + `hibernate-envers`, PostgreSQL 16, RabbitMQ 3, Jackson 3 (`tools.jackson`), springdoc-openapi 3.1.0, Lombok.
Testes: JUnit 5, AssertJ, Awaitility, Testcontainers 2.0.5 (`postgres:16-alpine`, `rabbitmq:3-management-alpine`, Mailpit).
CI: GitHub Actions.

**Ainda não presentes** (previstos no roadmap): Redis, exportação Prometheus + Grafana (o Micrometer já mede, A02/A08), CD, provedor de e-mail transacional,
push real. (Lock de jobs entre instâncias: advisory lock do Postgres, sem ShedLock.)

## Segurança HTTP

- Rotas públicas: `/users`, `/auth/login`, `/auth/refresh`, `/auth/email-verification/**`, `/auth/password-recovery/**`,
  `/actuator/health`, Swagger UI e `/v3/api-docs/**`. O restante exige JWT.
- O IP gravado na auditoria vem de `getRemoteAddr()`; `X-Forwarded-For` **não** é confiado nesta fase.

# Pendências e dívida técnica

Itens abertos das Fases 1, 2 e 3. Prioridade: 🔴 alta · 🟡 média · 🟢 baixa · ✅ resolvido.
Origem: "fora de escopo" das specs, `docs/core.md` §5, revisões finais das fases e leitura do código em 2026-11-05.
A **ordem de execução** destes itens está na [esteira](../05-proximos-passos/esteira.md).

## Fechamento da Fase 2

| # | Item | Prio | Detalhe |
|---|---|---|---|
| 1 | Mergear `feat/fases-1-2` | 🟡 | ✅ Em `dev` desde 2026-11-03 (PRs #1 e #2). `dev` é o padrão; `main` só com deploy real (D1 decidida) |
| 2 | Atualizar o plano `2026-10-15-fases-1-2.md` | ✅ | Plano marcado como concluído, com os 105 checkboxes marcados (esteira E03) |
| 3 | Executar a suíte completa e registrar o resultado | ✅ | 296 testes verdes em 2026-11-04 (`./mvnw test`) |
| 4 | Revisar specs vs. implementação | ✅ | Decisões de implementação do plano refletidas nas specs 10, 11, 12, 14 e 15 (esteira E03); a spec 15 já tinha os códigos de token e a spec 13 a configuração do Envers |

## Segurança

| # | Item | Prio | Detalhe |
|---|---|---|---|
| 5 | Rate limiting / proteção contra força bruta | 🔴 | Previsto em `core.md` §5; nenhuma spec o cobre. Login, recuperação de senha e reenvio de e-mail são públicos |
| 6 | Bloqueio por tentativas de login | 🟡 | Fora de escopo das specs 02/04/05 |
| 7 | `JWT_SECRET` padrão de desenvolvimento | 🟡 | O valor default está no `application.properties`; exigir variável em perfis não locais (falhar na subida) |
| 8 | 2FA e device fingerprint | 🟢 | Fora de escopo da spec 02 |
| 9 | Autorização reforçada para operações sensíveis | 🟡 | `core.md` §5; ex.: confirmação para transferências acima de um valor |
| 10 | `X-Forwarded-For` não confiado na auditoria | 🟢 | Ao colocar a API atrás de proxy/gateway, configurar IP real (hoje grava o IP do proxy) |

## Funcional

| # | Item | Prio | Detalhe |
|---|---|---|---|
| 11 | Migrar verificação/recuperação de senha para o `EmailSender` | ✅ | `SmtpEmailVerificationSender`/`SmtpPasswordRecoverySender` enviam depois do commit via `AfterCommitEmailSender`; o token não vai mais para o log (B04). Provedor transacional de produção segue em aberto |
| 11b | Histórico de notificações, DLQ consultável, métricas de eventos | ✅ | ✅ DLQ e outbox estacionado consultáveis/reprocessáveis, com gauges e `WARN` (A02). Métricas de publicação, falhas e consumo no A08. Histórico de notificações no B02 |
| 11c | Push real | 🟡 | Contrato `PushGateway` pronto; implementação (FCM) na Fase 7 |
| 11d | Retenção de `outbox_events` e `notification_deliveries` | ✅ | Resolvido no A03: `EventRetentionJob` diário apaga outbox publicado há mais de 30 dias e entregas com mais de 90 dias (`walletpay.events.retention.*`). Reprocessar da DLQ uma mensagem com mais de 90 dias pode notificar em dobro |
| 11e | Linha "venenosa" no outbox e DLQ sem consumidor/alerta | 🟡 | ✅ Outbox: teto de 5 tentativas com espera exponencial e `parked_at` (A01). ✅ DLQ e linhas estacionadas consultáveis/reprocessáveis, com alerta (A02) |
| 11f | Timeouts/autenticação/TLS do SMTP | ✅ | Timeouts de conexão, leitura e escrita; login, STARTTLS e TLS direto por variável de ambiente (esteira B05) |
| 11g | `LoggingPushGateway` registra nome e valor em INFO | ✅ | INFO só com userId e título; o corpo (nomes e valores) foi para DEBUG (esteira B07) |
| 12 | Templates finais de e-mail | ✅ | `EmailTemplate`: layout único em texto puro + HTML (escapado), usado na verificação, recuperação de senha, notificações e resumo diário (B06) |
| 13 | Estorno e saque | 🟡 | Fora de escopo das specs 06/11; exigem novos tipos de transação, status e auditoria |
| 14 | Status `PENDING` vs. check do banco | 🟡 | `ck_transactions_status` só aceita `COMPLETED`/`FAILED`; ajustar via migration antes de fluxos assíncronos (Fase 6) |
| 15 | Transações `FAILED` não são gravadas | 🟢 | Falhas ficam só em `audit_events`; decidir se o extrato deve mostrá-las |
| 16 | Comprovante em PDF/assinado | 🟢 | Spec 07 |
| 17 | Extrato em CSV/PDF | 🟢 | Spec 08 |
| 18 | Várias carteiras / múltiplas moedas | 🟢 | Hoje 1 carteira BRL por usuário (check no banco). Previsto em `core.md` §3.1 |
| 19 | Aumento de limite com carência/aprovação; limites por destinatário/categoria | 🟢 | Fora de escopo da spec 14 |
| 20 | Endpoint de consulta da auditoria | 🟡 | Spec 13: consulta é só por SQL; sem política de retenção/expurgo nem exportação |
| 21 | Idempotência em cadastro/login/recuperação | 🟢 | Fora de escopo da spec 12 |

## Observabilidade e operação (Fase 9, mas vale antecipar)

| # | Item | Prio | Detalhe |
|---|---|---|---|
| 22 | CI/CD com a suíte rodando | 🟡 | ✅ CI existe (`.github/workflows/ci.yml`, `./mvnw -B verify` em push para `main` e `dev` e em PRs; esteira E01). Falta CD |
| 23 | Métricas (Micrometer), dashboards, alertas | 🟡 | Gauges no A02 e métricas do fluxo de eventos no A08 (`/actuator/metrics`, porta de gestão). Falta exportar (Prometheus), dashboards e alertas (G04) |
| 24 | Dockerfile / Compose da aplicação | 🟡 | `docker-compose.yml` sobe Postgres, RabbitMQ e Mailpit; falta a aplicação (Dockerfile) |
| 25 | Cobertura de testes (JaCoCo) | 🟢 | Sem relatório |
| 26 | `JAVA_HOME` não definido na máquina de dev | 🟢 | Build usa o JBR do IntelliJ (ver [guia](../07-guias/como-rodar-e-testar.md)); documentar/definir JDK 21 |
| 27 | Circuit breaker no cliente do CNPJ | 🟢 | Hoje só há timeouts (2 s / 3 s) e `503` |

## Achados da leitura do código (2026-11-05)

Itens que não estavam registrados. Os quatro primeiros afetam diretamente o motor de automações (Fase 4).

| # | Item | Prio | Detalhe |
|---|---|---|---|
| 28 | Outbox segura transação e locks durante o I/O do broker | ✅ | Resolvido no A01: reserva em um comando com prazo (`available_at`), publicação fora de transação. Antes: `OutboxPublisherJob` publica dentro da `TransactionTemplate` que fez `for update skip locked`; ordem é só "melhor esforço" por instância. Achado da revisão final da Fase 3 (antes só no ledger local `.superpowers`) |
| 29 | Evento não diz quem originou a operação | ✅ | Resolvido no A06: `OperationOrigin` (`initiatedBy` + `automationRuleId`) em `transactions`, nos três eventos e na auditoria. A **regra** anti-cascata em si é do F4-03. Antes: `TransferCompletedPayload` e `transactions` não têm origem/iniciador. Transferência feita por automação será idêntica à manual e pode disparar outras regras em cascata |
| 30 | `AuditActorType.SYSTEM` não é gravável | ✅ | Resolvido no A07: `AuditEntry.bySystem(componente, usuárioRepresentado)` + coluna `actor_system` (V17); transferência com origem `AUTOMATION` é auditada como `SYSTEM/automation`. Antes: `AuditLogger.insert` só produz `USER` (com ator) ou `ANONYMOUS`. Em jobs e consumidores não há `SecurityContext` nem IP |
| 31 | Agendador com uma thread só | ✅ | Resolvido no A04: grupos de workers (outbox ×2, manutenção ×1) com threads próprias; limpezas em uma instância só via advisory lock. Antes: `SchedulingConfig` é só `@EnableScheduling`, sem `spring.task.scheduling.*`: outbox (2 s), limpeza de idempotência e futuros jobs dividem a mesma thread. Sem ShedLock; o único padrão multi-instância é `for update skip locked` |
| 32 | Achados menores da revisão final da Fase 3 | ✅ | Usuário desconhecido só perde a própria notificação (o outro lado é avisado com "um usuário do Wallet Pay"); `displayName` remove U+0085/U+2028/U+2029; os testes que provavam ausência com `Thread.sleep` esperam a métrica do consumidor ou usam `await().during` (esteira B07) |
| 33 | `Instant.now()` fora do `Clock` | 🟢 | `WalletEntity`, `UserEntity`, `TransactionEntity` (fallback), entidades de token e serviços de auth usam `Instant.now()`, contrariando T22 |
| 34 | Enums aceitam valores que o banco rejeita | 🟢 | `TransactionType` tem `WITHDRAW`/`REFUND`/`FEE` (check só aceita `TRANSFER`/`DEPOSIT`); `TransactionStatus.PENDING` (ver #14) |
| 35 | Validação só no DTO | 🟡 | `CreateTransferUseCase` não valida `receiverUserId` nulo (NPE no hash) nem descrição > 255 (vira `DATA_CONFLICT` sem auditoria). `WalletController.updateMyLimits` não tem `@Valid`. Chamadas internas (motor) não passam pelos DTOs |
| 36 | `ErrorCode.error()` só conhece alguns status | 🟢 | Um código com 429 lançaria `IllegalStateException`; ajustar antes do rate limiting. `ErrorCodeTest` fixa o catálogo exato |
| 37 | Mensagens de erro da API sem acento | 🟢 | T29 (2026-12-09: Mockito permitido) e T31 (2026-12-10: texto para o usuário com acento) decididas. Falta acentuar as mensagens de erro e textos de e-mail de verificação/recuperação (esteira C01) |
| 38 | Dois prefixos de configuração | 🟢 | `wallet-pay.*` (JWT, CNPJ, TTLs) e `walletpay.*` (limites, eventos, e-mail) |
| 39 | Retenção do histórico de notificações | 🟢 | `notifications` cresce sem limite (B02). Decidir prazo (ex.: 1 ano) e incluir no `EventRetentionJob` |
| 40 | Tempo de resposta denuncia e-mail cadastrado | 🟢 | `POST /auth/email-verification/resend` e a recuperação de senha respondem 204 sempre, mas com e-mail cadastrado esperam o SMTP (após o commit, na mesma thread). Enviar de forma assíncrona (B04) |

## Riscos a acompanhar

- **Spring Boot 4 / Spring Framework 7 / Jackson 3 / Hibernate 7:** versões recentes; APIs novas (`org.springframework.core.retry`,
  `tools.jackson`). Cuidado ao seguir tutoriais antigos.
- **Envers será descontinuado no Hibernate 8** (spec 13): o novo `@Audited` do core lê o formato do log do Envers; planejar migração.
- **Auditoria via `UPDATE` em massa não é capturada pelo Envers:** proibido em entidades auditadas.
- **Transações longas na camada interna** crescem com cada nova checagem (limites, automações); medir antes da Fase 4.

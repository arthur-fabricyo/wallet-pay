# Estado atual do projeto

Atualizado em **2026-11-05**.

## Situação em uma tabela

| Item | Estado |
|---|---|
| Fase 1 (núcleo da carteira) | ✅ Implementada |
| Fase 2 (segurança e confiabilidade) | ✅ Implementada e em `dev` (PRs #1 e #2) |
| Fase 3 (eventos e notificações) | ✅ Fechada em `dev` em 2026-12-10: MVP (PR #3) + blocos A e B da [esteira](../05-proximos-passos/esteira.md) (PRs #6–#24) |
| Branch principal de trabalho | `dev` (features em `feat/…` a partir dela) |
| Integração em `main` | `dev` é o branch padrão; `main` só recebe merge com entrega relevante e deploy de verdade (D1) |
| CI | GitHub Actions (`.github/workflows/ci.yml`): `./mvnw -B verify` em push para `main` e `dev` e em PRs |
| Testes | **355** testes, suíte verde (`./mvnw test`, Docker ligado) |
| Migrations Flyway | V1 a V19 (V11 outbox, V12 preferências, V13 entregas, V14 retentativa/estacionamento do outbox, V15 índices de retenção, V16 origem da transação, V17 ator `SYSTEM` na auditoria, V18 histórico de notificações, V19 tipo e frequência de notificação); próxima: V20 |
| Plano `2026-10-15-fases-1-2.md` | Concluído: 12 tasks implementadas e marcadas; ajustes do plano refletidos nas specs 10–15 |
| O que fazer agora | Ver a [esteira](../05-proximos-passos/esteira.md): Bloco 0, Bloco A (base de eventos) e Bloco B (fechar a Fase 3) concluídos em 2026-12-10; próximo: higiene (Bloco C) e o motor de automações (Fase 4) |

## O que a API entrega hoje

- **Usuários/Auth:** cadastro (CPF com dígitos verificadores; CNPJ via CNPJ.ws), carteira BRL criada junto, verificação
  de e-mail obrigatória, login JWT (access 20 min + refresh 7 dias), refresh, logout, recuperação de senha.
- **Carteira:** saldo, depósito simulado, extrato paginado (filtros por período/tipo, ordenação), limites (consulta e redução).
- **Transações:** transferência interna entre carteiras e comprovante em JSON.
- **Notificações (Fase 3):** transferência concluída grava o evento `TransferCompleted` no outbox (mesma transação); um job
  publica no RabbitMQ (atrás de portas `EventPublisher`/`EventHandler`, trocáveis por Kafka); remetente e destinatário recebem
  **push** (porta `PushGateway`, hoje só log) e, se habilitaram, **e-mail** (SMTP com timeouts, login e TLS configuráveis). Preferências por usuário em
  `GET/PUT /notifications/preferences`; histórico em `GET /notifications` (lidas/não lidas, B02);
  silenciar por tipo e e-mail em resumo diário (B03).
- **Confiabilidade:** lock otimista com retentativa, `Idempotency-Key` obrigatório em dinheiro, auditoria
  (`audit_events` + Envers), limites globais/diários/mensais/noturnos/personalizados, catálogo único de erros e `X-Request-Id`.

Lista completa de rotas: [api.md](../03-arquitetura/api.md).

## Limitações conhecidas hoje

- E-mails de verificação e recuperação saem por SMTP (B04), com link para o front-end (`WALLETPAY_APP_BASE_URL`, que
  ainda não existe) e o código. Todos os e-mails usam o layout único do `EmailTemplate` (texto + HTML, B06);
  provedor de produção em aberto.
- Push é um stub (`LoggingPushGateway`): a entrega real vem com o app Android (Fase 7).
- Eventos emitidos: `TransferCompleted`, `DepositCompleted` e `MoneyReceived` (A05). As notificações consomem
  `TransferCompleted` (remetente e destinatário) e `MoneyReceived` com `source = DEPOSIT` (depósito confirmado, B01). Transações e eventos registram quem iniciou a operação
  (`initiatedBy` = `USER`/`AUTOMATION`, A06); a API sempre grava `USER`.
- Eventos com falha (outbox estacionado e DLQ) se consultam e reprocessam só pelo actuator na porta de gestão, sem tela.
- Sem rate limiting (previsto em `core.md` §5, não coberto por nenhuma spec).
- Sem CD, métricas ou dashboards (CI existe).
- Uma carteira por usuário, apenas BRL; sem estorno; todas as transações criadas são `COMPLETED` (o banco aceita `FAILED`, mas nada o grava; `PENDING` não passa no check do banco).
- Detalhes e prioridades: [pendências e dívida técnica](../04-pendencias/pendencias-e-divida-tecnica.md).

## Stack

Java 21 (alvo; o build local usa o JBR do IntelliJ, ver [guia](../07-guias/como-rodar-e-testar.md)), Spring Boot 4.1.0,
Spring Security 7 (resource server JWT), Spring Data JPA/Hibernate 7.4 + Envers, PostgreSQL 16, Flyway, springdoc-openapi 3.1.0,
JUnit 5 + AssertJ + Testcontainers (PostgreSQL, RabbitMQ, Mailpit), Spring AMQP/RabbitMQ, Spring Mail.

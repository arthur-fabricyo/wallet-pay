# API HTTP

Documentação interativa (app rodando): `http://localhost:8080/swagger-ui.html`; OpenAPI em `/v3/api-docs`.

## Endpoints

| Método | Rota | Auth | Descrição | Spec |
|---|---|---|---|---|
| `POST` | `/users` | pública | Cadastrar usuário (cria carteira) | 01 |
| `POST` | `/auth/login` | pública | Login (exige e-mail verificado) | 02 |
| `POST` | `/auth/refresh` | pública | Renovar access token | 02 |
| `POST` | `/auth/logout` | JWT | Invalidar refresh token | 02 |
| `POST` | `/auth/email-verification/resend` | pública | Reenviar token de verificação | 04 |
| `POST` | `/auth/email-verification/confirm` | pública | Confirmar e-mail | 04 |
| `POST` | `/auth/password-recovery/request` | pública | Solicitar redefinição | 05 |
| `POST` | `/auth/password-recovery/reset` | pública | Redefinir senha | 05 |
| `GET` | `/wallets/me/balance` | JWT | Saldo | 03 |
| `GET` | `/wallets/me/statement` | JWT | Extrato (`page`, `size`, `from`, `to`, `type`, `sort`) | 08 |
| `POST` | `/wallets/me/deposits` | JWT + `Idempotency-Key` | Depósito simulado | 11, 12 |
| `GET` | `/wallets/me/limits` | JWT | Limites efetivos, tetos, personalizados e utilizados | 14 |
| `PUT` | `/wallets/me/limits` | JWT | Substituir limites personalizados (só reduzir) | 14 |
| `POST` | `/transactions/transfers` | JWT + `Idempotency-Key` | Transferência | 06, 12 |
| `GET` | `/transactions/{transactionId}/receipt` | JWT | Comprovante (só transferências; só participantes) | 07 |
| `GET` | `/notifications` | JWT | Histórico de notificações, mais nova primeiro; `page`, `size` (1–100, padrão 20), `unreadOnly`; traz `unread` (total não lidas) | B02 |
| `POST` | `/notifications/{id}/read` | JWT | Marca uma como lida (204; mantém a primeira leitura); de outro usuário ou inexistente: 404 `NOTIFICATION_NOT_FOUND` | B02 |
| `POST` | `/notifications/read` | JWT | Marca todas como lidas (204) | B02 |
| `GET` | `/notifications/preferences` | JWT | Preferências de notificação por canal (push sempre ligado; e-mail desligado por padrão) | Fase 3 |
| `PUT` | `/notifications/preferences/{channel}` | JWT | Habilitar/desabilitar e-mail e escolher a frequência (`{"enabled": true, "frequency": "DAILY_DIGEST"}`; `frequency` opcional, `IMMEDIATE` ou `DAILY_DIGEST`); `PUSH` não é alterável (400) | Fase 3, B03 |
| `GET` | `/notifications/preferences/types` | JWT | Preferência por tipo (`TRANSFER_SENT`, `TRANSFER_RECEIVED`, `DEPOSIT_COMPLETED`), com `userControllable` | B03 |
| `PUT` | `/notifications/preferences/types/{type}` | JWT | Silenciar/religar um tipo em todos os canais (`{"enabled": false}`); `TRANSFER_SENT` não é alterável (400) | B03 |
| `GET` | `/actuator/health` | pública | Saúde da aplicação (porta de gestão, padrão 8081) | — |

### Endpoints operacionais (porta de gestão)

Servidos só na **porta de gestão** (`management.server.port`, padrão `8081`, variável `MANAGEMENT_SERVER_PORT`), que deve
ficar acessível **apenas pela rede interna**: não exigem token. Se a porta de gestão for a mesma da API, são negados (403).
Decisão do A02 (2026-12-09): actuator interno em vez de papel de admin.

| Método | Rota | O que faz |
|---|---|---|
| `GET` | `/actuator/outbox[?limit=n]` | Pendentes, estacionados, idade do pendente mais antigo e até `n` (50, máx. 500) linhas estacionadas com tentativas e último erro |
| `POST` | `/actuator/outbox/{id}` | Devolve uma linha estacionada à fila (zera tentativas); 404 se não estiver estacionada |
| `GET` | `/actuator/metrics[/{nome}]` | Métricas Micrometer (ex.: `walletpay.outbox.delay`, `walletpay.events.handled`) |
| `GET` | `/actuator/deadletters` | Filas de mortas (uma por handler) e quantas mensagens têm |
| `GET` | `/actuator/deadletters/{fila}[?limit=n]` | Mostra até `n` mensagens sem retirá-las: `eventId`, tipo, agregado, `requestId`, motivo e nº de mortes (sem payload) |
| `POST` | `/actuator/deadletters/{fila}` (corpo opcional `{"limit": n}`) | Reenvia até `n` mensagens para a fila do handler, removendo cada uma só após confirmação do broker |

## Convenções de contrato

- Valores monetários: **string** com 2 casas (`"150.00"`). Moeda: `BRL`.
- Datas em ISO-8601 UTC.
- Header de requisição: `Authorization: Bearer <jwt>`; `Idempotency-Key` (1–100 chars `A-Za-z0-9_-`) nas operações de dinheiro;
  `X-Request-Id` opcional (1–64 chars).
- Headers de resposta: `X-Request-Id` sempre; `Idempotent-Replayed: true` quando a resposta é repetição.
- Extrato: depósito aparece como `IN` com `counterpartyName` nulo; filtro `type=DEPOSIT` funciona.
- Tokens: access JWT 20 min; refresh 7 dias.

## Formato de erro

```json
{
  "status": 422,
  "error": "Unprocessable Entity",
  "code": "INSUFFICIENT_BALANCE",
  "message": "Saldo insuficiente",
  "fields": {},
  "requestId": "0b9f3c1e-5a52-4c8b-9a51-1f3d2e7c0001"
}
```

Catálogo completo em [erros.md](erros.md).

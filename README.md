# Finanças API

Backend do app de controle financeiro (PWA). Spring Boot + Spring Security (JWT) + PostgreSQL.

## Rodar local

```bash
docker compose up -d            # Postgres local
cp .env.example .env            # opcional; o profile dev já tem defaults
mvn spring-boot:run             # http://localhost:8080
```

- Swagger (somente dev): http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health
- Testes: `mvn test`

## Camadas (por feature)

```
auth/         register, login, refresh (cookie HttpOnly + rotação), logout
user/         entidade User + dados iniciais (contas e categorias padrão)
account/      contas (corrente/poupança); saldo é derivado das transações
category/     categorias de receita/despesa
transaction/  lançamentos (CRUD, filtros, paginação, exclusão lógica)
transfer/     transferência atômica entre contas (alocação da sobra)
dashboard/    resumo do mês: saldos, sobra, gráfico % por categoria
audit/        log de auditoria (gravado após o commit)
common/       segurança/JWT, config, exceções (ProblemDetail), paginação
```

Cada feature segue: `Controller -> Service -> Repository -> Entity`, com DTOs (`record`) em `dto/`.

## Endpoints (`/api/v1`)

| Método | Rota | Descrição |
|---|---|---|
| POST | /auth/register, /auth/login | Cria conta / entra. Retorna access token; refresh vai em cookie |
| POST | /auth/refresh, /auth/logout | Renova (rotaciona) / encerra sessão |
| GET, POST, PUT, DELETE | /accounts | Lista com saldo / cria / renomeia e ajusta saldo inicial / exclui (só sem lançamentos) |
| GET, POST, PUT, DELETE | /categories | CRUD de categorias (`?kind=EXPENSE`) |
| GET, POST, PUT, DELETE | /transactions | `?month=2026-09&type=&categoryId=&accountId=&page=&size=` |
| POST | /transfers | Transfere entre quaisquer contas (corrente -> poupança e poupança -> corrente), com data |
| GET | /statements?accountId=&from=2026-10-01&to=2026-10-31 | Extrato com saldo corrido. Sem `accountId` = extrato TOTAL (todas as contas) |
| GET | /dashboard?month=2026-09 | Saldos, receitas, despesas, sobra e % por categoria |
| GET | /audit?page=&size= | Histórico de ações do usuário |

## Deploy (Render + Neon + UptimeRobot)

Variáveis no Render:

| Variável | Valor |
|---|---|
| SPRING_PROFILES_ACTIVE | `prod` |
| JWT_SECRET | string aleatória com 32+ caracteres |
| DATABASE_URL | `jdbc:postgresql://<host-pooler>/<db>?sslmode=require` |
| FLYWAY_URL | mesma URL, mas do host **direto** (sem `-pooler`) |
| DB_USER / DB_PASSWORD | credenciais do Neon |
| PASSKEY_RP_ID | domínio do site, sem `https://` (ex.: `financas-app-3u4q.onrender.com`). Necessário para o login por digital |
| ALLOWED_ORIGINS | URL(s) do front, separadas por vírgula (inclua a origem da própria API se o front for servido por ela) |
| COOKIE_SECURE / COOKIE_SAMESITE | `true` / `None` se o front estiver em outro domínio; `true` / `Lax` se for o mesmo site |

- Tipo de serviço: Docker (usa o `Dockerfile` da raiz). O Render injeta `PORT`.
- UptimeRobot: monitor HTTP em `https://<seu-app>.onrender.com/actuator/health` a cada 5 min.

## Decisões de projeto

- Dinheiro em `BigDecimal` / `NUMERIC(19,2)`.
- Saldo nunca é guardado: é `saldo inicial + créditos - débitos`, calculado do histórico.
- Transferência = duas linhas (`TRANSFER_OUT` / `TRANSFER_IN`) com o mesmo `transfer_id`, com lock na conta de origem.
- Exclusão lógica (`deleted_at`) em lançamentos.
- Refresh token opaco, guardado só como hash SHA-256, com rotação e detecção de reuso.
- Toda consulta filtra por `user_id` do token (evita acesso a dados de outro usuário).
- Auditoria via evento `AFTER_COMMIT`: só registra o que realmente foi confirmado.
- Schema controlado só por Flyway (`ddl-auto: validate`).

## Próximos passos sugeridos

- Rate limit no `/auth/login` (Bucket4j)
- Testes de integração com Testcontainers (auth, transfer, dashboard)
- Orçamento por categoria, metas, lançamentos recorrentes
- Migrar para Spring Boot 4.x

## Front-end (PWA)

Fica em `src/main/resources/static/` e é servido pelo próprio Spring (mesma origem: sem CORS e com cookie `SameSite=Lax`).
Arquivos: `index.html`, `app.js`, `service-worker.js`, `manifest.webmanifest`, `icons/`.

- Local: `mvn spring-boot:run` e abra http://localhost:8080
- Produção: adicione a URL do próprio app (ex.: `https://financas.onrender.com`) em `ALLOWED_ORIGINS`, pois o navegador envia esse `Origin` no refresh/logout.
- Para separar o front depois, altere `API` no topo do `app.js` e use `COOKIE_SAMESITE=None` + `COOKIE_SECURE=true`.

### Testar o front com Live Server (VS Code)

1. Suba o backend: `docker compose up -d` e `mvn spring-boot:run` (porta 8080).
2. Abra a pasta `financas-api` no VS Code (o `.vscode/settings.json` já aponta o Live Server para `static/`).
3. Clique em **Go Live** e acesse **http://localhost:5500** (use `localhost`, não `127.0.0.1`, nos dois lados).

O `app.js` detecta a porta 5500/5501/5173 e chama a API em `http://localhost:8080`. O CORS do perfil dev já libera essas origens.
Como `localhost:5500` e `localhost:8080` são o mesmo *site*, o cookie de refresh (`SameSite=Lax`) funciona normalmente.

### Variáveis em arquivo `.env`

Na raiz do projeto, o arquivo `.env` (já no `.gitignore`) é lido automaticamente pelo Spring
(`spring.config.import`). Variáveis reais do sistema (`export`, painel do Render) têm prioridade sobre ele.

## Regras de saldo e datas

- O lançamento aceita qualquer data (passada ou futura) em `occurredOn`.
- O **saldo de cada conta é o de hoje**: lançamentos com data futura aparecem como "(agendado)" e só entram no saldo quando a data chega.
- A **sobra do mês** é receitas - despesas do mês. O valor guardado na poupança no mês é líquido (guardado - devolvido) e nunca fica negativo.

## Login por digital (passkeys / WebAuthn)

- Biblioteca: `com.yubico:webauthn-server-core`. Código em `passkey/` (service, controller, repositório de credenciais) e na aba **Segurança** do front.
- Fluxo de cadastro (usuário logado): `POST /api/v1/passkeys/register/options` -> o celular cria o par de chaves (pede digital) -> `POST /api/v1/passkeys/register/verify`. O servidor guarda só a **chave pública** (tabela `passkeys`, migration `V2`).
- Fluxo de login: `POST /api/v1/auth/passkey/options` -> o celular assina o desafio -> `POST /api/v1/auth/passkey/login`, que devolve os mesmos tokens do login por senha.
- A passkey fica **presa ao domínio** (`PASSKEY_RP_ID`). Se o endereço do site mudar, cada aparelho precisa cadastrar de novo. Em dev o padrão é `localhost`.
- Os desafios ficam em memória por 5 minutos (serve para 1 instância).
- Exige HTTPS (o `localhost` também vale). No iPhone use o Safari; na Android, o Chrome.

## Extrato (aba Extrato)

- `GET /api/v1/statements?accountId=<opcional>&from=AAAA-MM-DD&to=AAAA-MM-DD` (padrão: mês atual; máximo 1 ano).
- **Por conta:** transferências mexem no saldo ("Para Poupança BB" / "De Nubank"), como num extrato de banco.
- **Total:** soma todas as contas; transferência entre contas vira uma linha neutra (origem → destino) e não entra em entradas/saídas.
- Saldo anterior = saldo no fim do dia anterior ao período. Lançamentos com data futura aparecem em **Agendados** e não entram no saldo.
- O cálculo está em `statement/StatementCalculator` (classe pura, com testes em `StatementCalculatorTest`).
- Front: filtros Tudo/Entradas/Saídas, **Imprimir / PDF** (impressão do navegador, com estilo próprio de papel) e **Baixar CSV** (separador `;`, abre no Excel em pt-BR).

## Integração com a Pluggy (Open Finance)

Importa sozinho os lançamentos da conta corrente (Santander) para você só corrigir o que precisar.
**Desligada por padrão**: sem as variáveis abaixo o app funciona exatamente como antes.

### Como funciona
- Roda 2x por dia (07:30 e 20:30, horário de São Paulo) e também pelo botão **Sincronizar agora** (aba Dashboard).
- Lê da Pluggy as transações **confirmadas** (`POSTED`) que ela já tem. É só leitura: o Meu Pluggy se atualiza sozinho
  (cerca de 1x por dia) e **não aceita pedido de atualização por API**, então o que aconteceu hoje pode só aparecer amanhã.
  A mensagem do card mostra a data dos dados do banco.
- Para cada transação, nesta ordem:
  1. antes da data de corte ou já conhecida (mesmo id): ignora;
  2. parecida com um lançamento **manual** (mesma conta, valor e sentido, data ±2 dias): só liga os dois, não cria nada;
  3. Pix de/para o CPF configurado em `PLUGGY_TRANSFER_CPF` (um ou mais): vira **transferência** entre a conta corrente e a poupança;
  4. senão: cria o lançamento (categoria sugerida, ou "Outros"/"Outras receitas") marcado **para revisar**.
- Se houver mais de um lançamento manual equivalente, liga o de data mais próxima e marca para revisar.
- Os importados aparecem no card **Para revisar** (✓ confere, ✎ edita categoria/descrição, ✕ ignora).
  Excluir um importado **não** o traz de volta na próxima sincronização.
- Datas do banco vêm em UTC e são convertidas para São Paulo.
- O JSON cru da Pluggy (com CPF e nome de terceiros) nunca é gravado.

### Atualização dos dados
A API recusa atualizar conexões do Meu Pluggy (`HTTP 400 MEU_PLUGGY_ITEM_UPDATE_NOT_ALLOWED`), então o app nunca pede
atualização: ele lê o que a Pluggy já buscou no banco. Ler não gasta o limite mensal do Open Finance.

### Variáveis de ambiente (Render → Environment)
| Variável | Obrigatória | O que é |
|---|---|---|
| `PLUGGY_ENABLED` | sim | `true` para ligar |
| `PLUGGY_CLIENT_ID` / `PLUGGY_CLIENT_SECRET` | sim | credenciais da aplicação no dashboard.pluggy.ai (**secret nunca no repositório**) |
| `PLUGGY_ITEM_ID` | sim | itemId da conexão MeuPluggy |
| `PLUGGY_ACCOUNT_ID` | sim | id (na Pluggy) da conta corrente: veja `GET /accounts?itemId=...` |
| `PLUGGY_USER_EMAIL` | sim | e-mail do seu usuário no app (só ele sincroniza) |
| `PLUGGY_CHECKING_ACCOUNT_NAME` | não | nome **exato** da conta corrente no app (padrão `Santander`) |
| `PLUGGY_SAVINGS_ACCOUNT_NAME` | não | nome da poupança que recebe as transferências (padrão `Poupança BB`) |
| `PLUGGY_CUTOFF_DATE` | não | nada anterior é importado, `AAAA-MM-DD` (padrão `2026-12-01`) |
| `PLUGGY_TRANSFER_ACCOUNT` | não | número da conta da poupança do outro lado do Pix (sem agência; traço e zeros à esquerda não importam). Use quando o CPF não basta, por exemplo poupança no nome da sua mãe que também tem outra conta com o mesmo CPF. Se informar CPF **e** conta, o Pix precisa casar com os dois |
| `PLUGGY_TRANSFER_CPF` | não | CPF cujos Pix viram transferência para a poupança. Pode ter mais de um, separados por vírgula (ex.: o seu e o do titular da poupança, se ela estiver no nome de outra pessoa) |
| `PLUGGY_SYNC_CRON` | não | agenda (padrão `0 30 7,20 * * *`) |

Se `PLUGGY_ENABLED=true` e faltar algo obrigatório, o app **não sobe** e diz qual variável falta.

### Endpoints
- `GET /api/v1/pluggy/status`: estado da última sincronização (`available=false` esconde o card).
- `POST /api/v1/pluggy/sync`: sincroniza agora (só o usuário de `PLUGGY_USER_EMAIL`).
- `GET /api/v1/transactions/review`, `POST /api/v1/transactions/{id}/reviewed`, `POST /api/v1/transactions/review/clear`.

### Se parar de funcionar
A tela mostra o erro da última tentativa. Status de item que pede ação (`LOGIN_ERROR` etc.) significa
reconectar o banco em meu.pluggy.ai; confira se o `PLUGGY_ITEM_ID` continua o mesmo. O resto do app
(lançamentos manuais, saldos, gráficos) não depende da integração.

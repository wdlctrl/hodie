# hodie — Modelo de dados (v7)

> Primeira versão, feita antes de ver os exports reais. Os campos reais de cada export estão em [Importação: campos reais](#importação-campos-reais-fase-0), conferidos em 03/12/2026.
> Banco: SQLite via Room, no celular. É a única fonte da verdade (ver `PLANO.md`, item 2.1).

## Convenções

- **IDs:** `INTEGER PRIMARY KEY` (autoincremento). Não há sincronização, então UUID não é necessário.
- **Instantes** (quando algo aconteceu): `INTEGER`, epoch em milissegundos (UTC). Colunas `*_at`.
- **Datas do calendário** (o "dia" do usuário): `TEXT` no formato `AAAA-MM-DD`, no fuso local. Colunas `*_date`. Hábitos e prazos usam data e não instante, para não errar o dia por causa de fuso.
- **Enums:** `TEXT` com os valores listados (mais legível no export JSON do que números).
- **Origem dos dados importados:** `source` (`tasks_org`, `loop`, `openreads`, `deepr` ou `NULL` se foi criado no app) e `source_id` (o id no app de origem). Há um índice único em `(source, source_id)`, para que reimportar o mesmo arquivo não duplique nada.
- **Criação e alteração:** `created_at` e `updated_at` em todas as tabelas principais.
- **Valores derivados não ficam no banco:** streaks e progresso de leitura em % são calculados na hora.
- **Agenda:** **não tem tabela**. Os eventos vêm do `CalendarContract` do Android em tempo real.

---

## Inbox

### `captures`
Registro de cada captura. É o que permite o "Alterar" do toast mover o item para outro módulo.

| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| id | INTEGER PK | |
| raw_text | TEXT | Texto exatamente como foi digitado ou compartilhado |
| module | TEXT | `task` · `book` · `habit` · `link` · `list` |
| target_id | INTEGER | id do registro criado na tabela do módulo (em `list`, a lista que recebeu os itens) |
| origin | TEXT | `app` · `web` · `share` (intent do Android) |
| created_at | INTEGER | |

**Regras de classificação** (decididas em 03/12/2026, nesta ordem):
1. Começa com `c:` ou `c nome:` → `list` (22/12/2026): itens na lista padrão ou na lista com esse nome, criada se não existe. Uma URL ali é o link do item. O `:` de uma hora (`c médico 14:30`) ou de um endereço não conta
2. Contém URL → `link`
3. Começa com `l:` → `book` (o texto depois do prefixo vira o título)
4. Começa com `h:` → `habit`
5. Qualquer outro texto (ou com `t:`) → `task`, com a data e a hora extraídas se houver (`hoje`, `amanhã`, `sexta`, `14:00`, `12/12`)

Na tarefa, a Inbox também lê:
- A repetição: `todo dia 7` (mensal no dia 7, começando no próximo dia 7), `todo mês`/`mensal`, `toda segunda`, `toda semana`/`semanal`, `todo dia`/`diária`, `todo ano`/`anual`.
- Só no fim do texto: `avisar` liga o "avisar no dia"; `backlog` e `sem data` só saem do título.

**Alterar:** apaga o registro criado no módulo antigo, cria outro no novo a partir de `raw_text` e atualiza `module` e `target_id`.

---

## Tasks

### `tasks`
| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| id | INTEGER PK | |
| parent_id | INTEGER NULL | FK → tasks.id (subtarefa). Apagar o pai apaga as filhas (`ON DELETE CASCADE`) |
| title | TEXT | |
| notes | TEXT NULL | |
| due_date | TEXT NULL | `AAAA-MM-DD` |
| due_time | TEXT NULL | `HH:MM`, só quando há horário |
| priority | INTEGER | 0 nenhuma · 1 baixa (amarelo) · 2 média (laranja) · 3 alta (vermelho) · 4 urgente (roxo). Na lista, só a cor do quadrado |
| recurrence | TEXT NULL | RRULE (ex.: `FREQ=WEEKLY;BYDAY=MO`). Ao concluir, cria a próxima ocorrência. Subconjunto aceito: `FREQ` DAILY/WEEKLY/MONTHLY/YEARLY, `INTERVAL`, `BYDAY` (semanal), `BYMONTHDAY` (mensal); fora disso a tarefa não repete |
| remind | INTEGER | v3. 0/1: avisar no dia do prazo. Copiado para a próxima ocorrência |
| completed_at | INTEGER NULL | `NULL` = aberta |
| position | INTEGER | Ordem manual dentro da lista |
| created_at, updated_at | INTEGER | |
| source, source_id | TEXT NULL | |
| kind | TEXT NULL | v7. `NULL` tarefa · `project` (tem fim, mostra progresso) · `area` (contínua, sem %), só no primeiro nível · `stage` (etapa, filha de um projeto) · `list` (lista de compras, só no primeiro nível) |
| client | TEXT NULL | v7. Cliente do projeto; agrupa na lista |
| later | INTEGER | v7. 0/1: projeto para depois (sai dos ativos, o próximo passo não é sugerido). Num item de lista: está fora da lista, guardado como sugestão |
| quantity | TEXT NULL | v9. Item de lista: quantidade, texto livre (`2`, `1 kg`) |
| url | TEXT NULL | v9. Item de lista: endereço do produto |

**Projetos** (decidido em 04/12/2026): um projeto é uma tarefa de primeiro nível com `kind`. Os passos são as subtarefas (`parent_id`).
- Hierarquia na lista: contexto (a primeira tag do projeto, ex.: `gng`, `estudos`) › cliente › projeto › passos.
- Os passos herdam as tags do projeto na leitura (não são gravadas). Por isso entram nos blocos do contexto e no planejar.
- Nas listas, um passo com data é uma tarefa como as outras (Hoje, Atrasadas, Próximos), com "› projeto". Um passo sem data não vai para o Backlog: fica no projeto.
- **Próximo passo:** o primeiro passo aberto, na ordem do projeto. Aparece na Hoje (lista de projetos ativos) e no planejar, em "sem data, do contexto". Os outros passos não são sugeridos.
- Estudos usam o mesmo modelo: um tópico com fim (retórica) é um projeto; uma área contínua (teologia) é `area`.
- Na API, editar sem mandar `kind`/`client`/`later` mantém o que está; `kind: "task"` volta a ser tarefa.
- **Etapas** (06/12/2026): uma etapa é uma filha do projeto com `kind = 'stage'`, só com título. Ela não tem data, não se conclui e não aparece nas listas. Os passos que vêm depois dela, na ordem (`position`), são dela; os de antes da primeira etapa ficam sem etapa. Por isso mudar um passo de etapa é só mudar a ordem. Tirar uma etapa não apaga os passos, que passam para a etapa de cima. Um projeto que volta a ser tarefa perde as etapas.
- **Ordem** (06/12/2026): passos e etapas sobem e descem um lugar por vez entre os abertos (`POST /api/tasks/{id}/move`). Os passos feitos ficam onde estão.
- **Material** (06/12/2026): links e livros ligados a um projeto ou área, em `project_links` e `project_books`.

**Listas de compras** (decidido em 04/12/2026, feito em 22/12/2026): uma lista é uma tarefa de primeiro nível com `kind = 'list'`; os itens são as filhas.
- Um item está por comprar, comprado (`completed_at`) ou fora da lista (`later = 1`), como sugestão. [limpar comprados] passa os comprados para sugestão.
- Cada nome existe uma vez por lista, sem diferenciar maiúsculas nem acentos. Escrever de novo traz o mesmo item, com a última quantidade e o link, se não vierem outros.
- Lista e itens não têm data, aviso nem repetição, e não entram nas listas de tarefas, na Hoje nem no planejar. Uma tarefa não vira lista, nem o contrário.
- Separam itens: vírgula, `;` e quebra de linha. A quantidade é lida de `2x leite`, `leite 2`, `arroz 5 kg`, `3 pacotes de café`. `mg` não conta (é dose).
- A lista padrão da Inbox fica em `settings.default_list` (o id, para valer depois de renomeada). Na primeira vez é a "mercado".
- "Desfazer" e "Alterar" devolvem a lista como estava, enquanto o app está vivo.

**Lembretes** (decidido em 03/12/2026): não são um módulo; são tarefas com `remind = 1`.
- O caso de uso é lembrar de pagar contas num dia: tarefa recorrente (ex.: `FREQ=MONTHLY;BYMONTHDAY=10`) com a tag `contas`.
- Uma notificação no celular no dia do prazo, no `due_time` ou, sem hora, no horário padrão (`settings.reminder_time`, 09:00).
- Não pagou: a tarefa fica como atrasada em "Hoje" (celular e painel) até ser concluída. Sem aviso antecipado, sem ajuste de fim de semana e sem nada específico para relógio.
- Implementação (v3): um único alarme do sistema fica armado para o próximo aviso. Ao tocar, ou no boot, ou na troca de fuso, avisa tudo o que venceu desde a última checagem (`settings.reminders_checked_at`), inclusive o que passou com o celular desligado. A notificação tem a ação "Concluir".

**Próxima ocorrência** (ao concluir uma tarefa repetida): conta a partir do `due_date`, não do dia em que foi concluída. Mensal e anual avançam uma vez, para a conta atrasada de um mês não sumir. Diária e semanal pulam para depois de hoje, para não nascerem atrasadas. A nova tarefa leva título, notas, prioridade, tags e `remind`; as subtarefas não vão.

**Listas** (não são tabelas, são filtros):
- *Inbox:* sem `due_date` e sem tag
- *Hoje:* `due_date <= hoje` e aberta
- *Próximos:* `due_date > hoje`
- *Backlog:* sem `due_date`

### `tags` e `task_tags`
| `tags` | | |
| :--- | :--- | :--- |
| id | INTEGER PK | |
| name | TEXT UNIQUE | Compartilhada entre Tasks e Links |
| color | TEXT NULL | `#RRGGBB` |

`task_tags(task_id, tag_id)`: PK composta, ambas com FK e cascade.

**Importação Tasks.org:** conferir no `.json` os nomes reais: provavelmente `completionDate` em vez de `completed`, `dueDate` em milissegundos e a prioridade em escala invertida (no Tasks.org 0 é a mais alta).

---

## Hábitos

### `habits`
| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| id | INTEGER PK | |
| name | TEXT | |
| description | TEXT NULL | |
| kind | TEXT | `boolean` · `numeric` |
| target_value | REAL NULL | Só para `numeric` (ex.: 8 copos) |
| target_unit | TEXT NULL | Ex.: "copos", "min" |
| target_type | TEXT NULL | `at_least` · `at_most` (só para `numeric`) |
| freq_num | INTEGER | Frequência = `freq_num` vezes a cada `freq_den` dias (modelo do Loop: 1/1 diário, 3/7 três vezes por semana) |
| freq_den | INTEGER | |
| weekdays | INTEGER NULL | Bitmask (seg = 1 … dom = 64). Quando preenchido, o hábito só aparece em "Hoje" nesses dias |
| color | TEXT NULL | |
| reminder_time | TEXT NULL | `HH:MM` |
| position | INTEGER | |
| archived_at | INTEGER NULL | |
| created_at, updated_at | INTEGER | |
| source, source_id | TEXT NULL | |
| hidden | INTEGER | v4. 0/1: hábito oculto. Conta no total, mas fica fora da Hoje e da lista (atrás de [mostrar]) e o nome não vai na notificação |

### `habit_checks`
Um registro por hábito e dia em que algo foi marcado. Dia sem registro = não feito.

| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| habit_id | INTEGER | FK → habits.id, cascade |
| date | TEXT | `AAAA-MM-DD` |
| status | TEXT | `done` · `skip` (pular não quebra o streak) |
| value | REAL NULL | Quantidade, para hábitos `numeric` |
| PK | | `(habit_id, date)` |

**Regras (`HabitMath`):**
- Frequência `freq_num`/`freq_den`: 1/1 ou `weekdays` preenchido = cobrado por dia; n/7 = por semana (seg–dom); n/28–31 = por mês; outros = blocos de `freq_den` dias terminando hoje.
- Sequência: dias seguidos (ou semanas/meses/blocos seguidos com a meta batida). Pular e dia fora da agenda não quebram nem somam; hoje sem marcação também não quebra.
- Numérico: o dia conta quando o valor bate a meta (`at_least` ≥, `at_most` ≤). Chegar a 0 pelo −/+ limpa o dia, exceto em `at_most`.
- Estabilidade (0–100%, como a "força do hábito" do Loop): média móvel exponencial dos dias, com meia-vida maior para hábitos menos frequentes (`0,5^(√freq/13)` por dia). Pulado, fora da agenda e hoje sem marcação não mexem; nos de período, os dias de um período com a meta batida contam como cumpridos. "Mês" e "Ano" no detalhe são a variação em pontos contra um mês e um ano atrás.
- Na tela Hoje: só nos dias da agenda; nos de período, só enquanto a meta ainda falta (ou se foi feito hoje).
- Lembrete (`reminder_time`): toca no horário, nos dias da agenda, só se o dia ainda não foi marcado (nos de período, só se a meta ainda falta). Ação "Feito" nos booleanos.

**Importação Loop:** o `.db` tem a tabela `Repetitions` (`habit`, `timestamp`, `value`). Nos hábitos numéricos o `value` vem multiplicado por 1000. Valores dos booleanos: 2 = sim (manual), 1 = sim (automático), 3 = pulado, 0 = não. Os hábitos ficam em `Habits` (`freq_num`, `freq_den`, `type`, `target_value`, `target_type`, `unit`). Por isso o plano pede o `.db` além do CSV.

---

## Livros

### `books`
| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| id | INTEGER PK | |
| title | TEXT | |
| subtitle | TEXT NULL | v2 |
| author | TEXT NULL | |
| isbn | TEXT NULL | |
| format | TEXT NULL | v2. `ebook` · `paperback` · `hardcover` |
| published_year | INTEGER NULL | v2 |
| pages | INTEGER NULL | |
| status | TEXT | `reading` (Lendo) · `queue` (Próximos) · `finished` (Lidos) · `abandoned` (aparece em Lidos, marcado) |
| rating | REAL NULL | 0,5–5, de meia em meia (null = sem nota) |
| started_date | TEXT NULL | |
| finished_date | TEXT NULL | |
| notes | TEXT NULL | |
| cover_url | TEXT NULL | |
| cover_file | TEXT NULL | v2. Nome do arquivo em `files/covers/`; vai no export |
| created_at, updated_at | INTEGER | |
| source, source_id | TEXT NULL | |

`book_tags(book_id, tag_id)` (v2): mesma estrutura de `task_tags`.

`reading_sessions` (histórico de "+N páginas") e `books.current_page` saíram na v3: o módulo Livros acompanha só o que está sendo lido, o que foi lido e os próximos, sem progresso de páginas (decisão de 03/12/2026).

**Regras (BookRepository):**
- Começar a ler: `started_date` = hoje, `finished_date` limpo. Vale também para "Ler de novo" a partir de Lidos.
- Marcar como lido / Abandonar: `finished_date` = hoje. Voltar para Próximos limpa as duas datas.
- Só `finished` e `abandoned` guardam `finished_date`; Próximos não guarda `started_date`.
- "N lidos em AAAA" conta só `finished` com término no ano atual.
- Capa: JPEG, PNG ou WebP (pelos bytes), até 5 MB. Arquivo `book-<id>-<hora>.<ext>` (ou `openreads-<id>.jpg` na importação) em `files/covers/`; trocar ou apagar o livro apaga o arquivo antigo. O painel pede `/api/books/{id}/cover?v=<updated_at>`.

**Importação OpenReads:** o OpenReads permite várias leituras do mesmo livro (releitura). Entra só a mais recente em `started_date`/`finished_date`. Se houver releituras de fato, criar a tabela `book_readings`. Reimportar atualiza pelo `source_id` (sem duplicar) e substitui as tags do livro pelas do backup.

---

## Links

### `links`
| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| id | INTEGER PK | |
| url | TEXT UNIQUE | Normalizada (`UrlNorm`): esquema e host em minúsculas, porta padrão removida, sem `utm_*`, `fbclid`, `gclid`, `msclkid`, `igshid`, `mc_cid`/`mc_eid`, sem `#` vazio. Salvar de novo a mesma URL não duplica (soma as tags) |
| title | TEXT NULL | Preenchido depois, buscando o `<title>`/`og:title` da página quando houver rede |
| domain | TEXT | Derivado da URL, guardado para filtrar |
| description | TEXT NULL | |
| image_url | TEXT NULL | v2. Miniatura importada do Deepr. **Não é exibida** (decisão de 03/12/2026): a lista mostra só o ícone do site (favicon), guardado em cache por domínio, ao lado do título |
| status | TEXT | `unread` · `archived` |
| archived_at | INTEGER NULL | |
| created_at, updated_at | INTEGER | |
| source, source_id | TEXT NULL | |

`link_tags(link_id, tag_id)`: mesma estrutura de `task_tags`.

**Regras (LinkRepository / LinkEnricher):**
- Arquivar grava `archived_at`; desarquivar limpa. Não lidos em ordem de chegada (mais novo primeiro); arquivados pela data de arquivamento.
- Origem mostrada no detalhe: a primeira captura da Inbox que aponta para o link (`app`, `web`, `share`); senão `source` (`deepr`).
- Título: links sem título têm a página baixada no celular (até 512 KB, 8 s, segue redirecionamentos, só https/http permitido pelo Android) e o `og:title`/`twitter:title` ou `<title>` vira o título. Um título digitado nunca é trocado.
- Ícone: por domínio, em `files/favicons/<domínio>.<ext>` (cache, fora do export). Ordem: `apple-touch-icon`, `<link rel=icon>` (o maior; SVG ignorado), `/favicon.ico`. Se nada servir, `<domínio>.none` evita nova tentativa por 7 dias. O painel pede `/api/favicons/<domínio>`.

---

## Agenda e blocos do dia

A agenda vem do calendário do Android (`CalendarContract.Instances`, permissão `READ_CALENDAR`), **só leitura**: nada de eventos fica no banco. O modelo da semana continua no Google Agenda. Os calendários fora da Hoje ficam em `settings.agenda_hidden`.

### `block_rules` (v5)
Como um evento vira bloco, pelo nome. Evento sem regra é rotina.

| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| key | TEXT PK | Nome do evento normalizado: minúsculas, sem acento, espaços simples ("Oração  e Planejamento" → `oracao e planejamento`) |
| name | TEXT | Nome como aparece na agenda |
| kind | TEXT | `routine` (só na linha do dia) · `work` (execução: tarefas do contexto e metas) · `study` (mostra Lendo e o próximo passo dos projetos do contexto) · `plan` (hora de planejar; avisa no início) |
| tag_id | INTEGER NULL | FK → tags.id (`SET NULL`). Contexto do bloco de execução ou de estudo: as tarefas com esta tag. No estudo, sem tag vale a `#estudos` |
| updated_at | INTEGER | |

### `block_goals` (v5)
Metas de contagem de um bloco de execução ("fechar cards", alvo 3).

| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| id | INTEGER PK | |
| rule_key | TEXT | FK → block_rules.key, cascade |
| name | TEXT | |
| target | INTEGER | Alvo padrão, 1–99 |
| position | INTEGER | |
| archived_at | INTEGER NULL | Tirada da regra: some dos blocos, o histórico fica |

### `goal_progress` (v5)
| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| goal_id | INTEGER | FK → block_goals.id, cascade |
| date | TEXT | `AAAA-MM-DD` |
| start | TEXT | `HH:MM` do início do bloco: cada bloco do dia conta à parte (as duas Aleevias) |
| count | INTEGER | Feito ([+1]/[−]), nunca abaixo de 0 |
| target | INTEGER NULL | Alvo só desse dia, posto no planejar; `NULL` = o da meta |
| PK | | `(goal_id, date, start)` |

### `day_plans` (v6)
| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| date | TEXT PK | |
| planned_at | INTEGER NULL | Quando o dia foi fechado no planejar ([dia planejado]) |

### `plan_tasks` (v6)
| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| date | TEXT | |
| task_id | INTEGER | FK → tasks.id, cascade |
| start | TEXT | `HH:MM` do bloco; `""` = hoje, sem bloco |
| position | INTEGER | |
| PK | | `(date, task_id)` |

**Regras:**
- Na Hoje, sem plano, cada tarefa de hoje ou atrasada com a tag de um contexto cai no primeiro bloco dele que ainda não passou. Com o dia planejado, cada bloco mostra só o que foi posto nele; o resto fica em "sem bloco".
- Pôr uma tarefa para hoje no planejar (em bloco ou não) traz o `due_date` para hoje se ele era depois ou vazio. "Amanhã" muda o `due_date`; "voltar p/ lista" tira a data.
- "De ontem": tarefas abertas com `plan_tasks` nos 7 dias anteriores e sem lugar hoje. Qualquer ação no planejar apaga as linhas antigas da tarefa.
- O aviso do planejar sai no início do primeiro bloco `plan` do dia, se `day_plans.planned_at` ainda estiver vazio.

---

## Anexos (v10)

### `task_attachments`
| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| id | INTEGER PK | |
| task_id | INTEGER | FK → tasks.id (`CASCADE`): tarefa, passo, projeto ou área. Etapa, lista e item de lista não têm |
| name | TEXT | Nome original |
| mime | TEXT | Tipo informado na origem ou tirado do nome |
| size | INTEGER | Bytes, até 25 MB |
| file | TEXT | Nome em `files/attachments/`: `task-<id>-<uuid>.<ext>` |
| created_at | INTEGER | |

- O export leva a pasta `attachments/` no `.zip`, e a restauração a troca pela do backup, como as capas.
- A cascata apaga a linha; os arquivos que sobram são varridos em seguida e ao abrir o app.
- Concluir uma tarefa que repete não copia os anexos para a próxima.
- O banco cifrado (SQLCipher) não cobre estes arquivos: eles ficam na pasta privada do app, como as capas.
- Painel: `POST /api/tasks/{id}/attachments?name=` (o corpo é o arquivo), `GET` e `DELETE /api/attachments/{id}`. Só imagem, PDF e texto puro abrem no navegador; o resto sai como download, para um `.html` ou `.svg` anexado não rodar dentro do painel.

---

## Material do projeto (v8)

### `project_links`
| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| project_id | INTEGER | PK com link_id. FK → tasks.id (`CASCADE`), um projeto ou área |
| link_id | INTEGER | FK → links.id (`CASCADE`) |
| created_at | INTEGER | Ordem em que foi ligado |

### `project_books`
Igual, com `book_id` (FK → books.id, `CASCADE`).

Apagar o projeto, o link ou o livro desfaz a ligação. Desligar não apaga o link nem o livro. Um endereço novo ligado pelo projeto é salvo em Links.

**Gym:** saiu do escopo em 03/12/2026. As tabelas (`exercises`, `routines`, `routine_exercises`, `workouts`, `workout_sets`) foram apagadas na v8.

## Sistema

### `paired_browsers`
Navegadores autorizados no painel web (login por pareamento).

| Coluna | Tipo | Notas |
| :--- | :--- | :--- |
| id | INTEGER PK | |
| name | TEXT | User-agent resumido (ex.: "Firefox · Linux") e editável |
| token_hash | TEXT UNIQUE | SHA-256 do token. O token em si só existe no navegador |
| created_at | INTEGER | |
| last_seen_at | INTEGER | |
| revoked_at | INTEGER NULL | |

**Fluxo:** o navegador pede `POST /auth/pair` e recebe um código de 6 dígitos. O celular mostra "Autorizar *Firefox · Linux*? Código 482913". Se for aprovado, o navegador recebe o token e o guarda num cookie `HttpOnly`. O pedido de pareamento expira em 2 minutos e só fica em memória, não no banco.

### `settings`
Chave/valor: `last_export_at`, `reminder_time` (aviso de tarefa sem hora, padrão 09:00), `reminders_checked_at`, `accent` (cor de destaque: `orange` · `emerald` · `cyan` · `violet` · `pink`), `agenda_hidden` (ids dos calendários fora da Hoje, separados por vírgula), `auto_backup_dir` (pasta do backup automático, URI do SAF), `last_auto_backup_at`, `auto_backup_error`, `backup_public_key` (chave pública age dos backups cifrados) etc. `last_export_at`, as três do backup automático e a chave pública são do aparelho: a restauração mantém as daqui em vez de trazer as do backup (`Setting.DEVICE_KEYS`).

| Coluna | Tipo |
| :--- | :--- |
| key | TEXT PK |
| value | TEXT |

A versão do esquema fica no próprio Room (`user_version` do SQLite) e é copiada para `schema_version` no `hodie.json` do export.

---

## Importação: campos reais (Fase 0)

Conferido em 03/12/2026 com os arquivos de `arqivs/`. **Siloe e OpenGym não exportam**: Links vem do Deepr, e o Gym começa vazio.

### Tasks.org (`tasks.json`, backup versão 151202)
Estrutura: `{ version, timestamp, data: { tasks[], tags[], caldavCalendars[], ... } }`. Cada item de `tasks` tem `task`, `tags`, `alarms`, `caldavTasks` etc. 38 tarefas, 32 concluídas.

| Tasks.org | `tasks` | Notas |
| :--- | :--- | :--- |
| `task.title` | title | |
| `task.notes` | notes | |
| `task.priority` | priority | Escala invertida: 0 alta → 3 · 1 → 2 · 2 → 1 · 3 nenhuma → 0 |
| `task.dueDate` | due_date, due_time | Epoch ms. **Meio-dia local com 0 segundos = só o dia; segundos = 1 indica que a hora vale** (ex.: 17:00:01 → `17:00`) |
| `task.completionDate` | completed_at | Ausente ou 0 = aberta |
| `task.creationDate` / `modificationDate` | created_at / updated_at | |
| `task.order` | position | |
| `caldavTasks[0].remoteParent` | parent_id | Aponta para o `caldavTasks[0].remoteId` da tarefa pai (7 subtarefas) |
| `tags[].name` | task_tags | A cor vem de `data.tags[].color`, inteiro ARGB com sinal → `#RRGGBB` |
| `caldavTasks[0].remoteId` | source_id | |

Ignorados: `alarms` (todos do tipo 2, "avisar no prazo", que é o padrão), listas (todas as tarefas estão em "Geral"), `reminderLast`, `isCollapsed`, preferências do app. Não há recorrência neste export.

### Loop Habit Tracker (`Loop Habits Backup.db`, `user_version` 25)
O CSV não é necessário: o `.db` tem tudo.

| Loop `Habits` | `habits` | Notas |
| :--- | :--- | :--- |
| name | name | |
| question | description | `description` está vazio em todos; a pergunta ("Leu hoje?") é o texto útil |
| type | kind | 0 `boolean` · 1 `numeric` |
| target_value, unit | target_value, target_unit | Só em `numeric` |
| target_type | target_type | 0 `at_least` · 1 `at_most` |
| freq_num, freq_den | freq_num, freq_den | Iguais |
| color | color | Índice da paleta do Loop (20 cores, `LoopImporter.PALETTE`) → `#RRGGBB` |
| archived | archived_at | 1 → data da importação |
| position | position | |
| reminder_hour/min | reminder_time | Nenhum hábito tem lembrete neste backup. Na reimportação, um lembrete criado aqui fica se o Loop não tiver |
| uuid | source_id | |

`reminder_days` é dos lembretes, não da agenda do hábito: `weekdays` fica `NULL`.

| Loop `Repetitions` | `habit_checks` | Notas |
| :--- | :--- | :--- |
| timestamp | date | Meia-noite **UTC** do dia → `AAAA-MM-DD` em UTC (não converter para o fuso local) |
| value (boolean) | status | 2 (sim, manual) e 1 (sim, automático) → `done`; 3 → `skip`; **0 (marcado "não") não gera linha** |
| value (numeric) | value | Dividir por 1000 (21000 → 21); status `done` |

Sem `notes` preenchido. `created_at` do hábito = primeira repetição (o Loop não guarda a criação).

### OpenReads (`Openreads.zip`, app 2.11.0, backup versão 5)
O zip tem `books.backup`, `info.txt` e `<id>.jpg` (capas). `books.backup` são objetos JSON separados por `@@@@@`. 101 livros, 61 com capa.

| OpenReads | `books` | Notas |
| :--- | :--- | :--- |
| title, author, isbn, pages | iguais | |
| status | status | 0 `finished` · 1 `reading` · 2 `queue` · 3 `abandoned` |
| rating | rating | 0–50 → dividir por 10, arredondado para meia estrela (45 → 4.5) |
| readings | started_date, finished_date | `início\|fim\|minutos`, várias leituras separadas por `;` (nenhuma releitura neste export). Datas `2023-07-28T00:00:00.000` → `2023-07-28` |
| date_added / date_modified | created_at / updated_at | ISO sem fuso, hora local |
| id | source_id | |
| subtitle, publication_year | subtitle, published_year | v2 |
| book_type | format | `ebook` · `paperback` · `hardcover`; outro (ex.: audiolivro) fica sem formato |
| tags | book_tags | Separadas por `\|\|\|\|\|`, tags compartilhadas com Tasks |
| my_review, notes | notes | Juntas, se houver |
| `<id>.jpg` (com `has_cover` = 1) | cover_file | `openreads-<id>.jpg` |
| deleted = 1 | — | Ignorado |

Vazios em todos os livros: `description`, `notes`, `my_review`, `olid`, `favourite`. Ignorado: `blur_hash`. As tags vêm separadas por `|||||` (ex.: `Editar|||||Baixar`).

### Deepr (`deepr.csv`, substitui o Siloe)
Colunas: `Link, CreatedAt, OpenedCount, Name, Notes, Tags, Thumbnail, isFavourite, profileName`. 58 links.

| Deepr | `links` | Notas |
| :--- | :--- | :--- |
| Link | url | Normalizada como as URLs novas. Um link já salvo pela Inbox com a mesma URL é atualizado (mantém origem e data, soma as tags) |
| Name | title | |
| Notes | description | |
| Tags | link_tags | Separadas por vírgula (`privacidade, cibersegurança`) |
| CreatedAt | created_at | `2025-10-23 16:18:20`, hora local |
| profileName | link_tags | `Profile` (o padrão) não vira nada; outro perfil (ex.: `Testes`) vira tag em minúsculas |
| Thumbnail (9), OpenedCount | **sem coluna na v1** | |

`isFavourite` é 0 em todos. `source = deepr`, `source_id` = a URL (o CSV não tem id).

### Decisões (03/12/2026, esquema v2)
- [x] **Livros:** colunas `subtitle`, `format` (`ebook` · `paperback` · `hardcover`) e `published_year`; tabela `book_tags` usando a mesma `tags`.
- [x] **Capas:** arquivos em `files/covers/` e coluna `cover_file` (só o nome do arquivo). O export leva `covers/` no `.zip` e a restauração traz de volta.
- [x] **Deepr `profileName`:** `Testes` vira a tag `testes`; `Profile` (o padrão) não vira nada.
- [x] **Deepr `Thumbnail`:** coluna `image_url` em `links`. `OpenedCount` é ignorado. *Depois (03/12/2026):* a lista não mostra a miniatura, só o favicon do domínio; `image_url` fica guardado, sem uso na tela.
- [x] **Loop, "não" explícito:** descartado (dia sem registro já é "não feito").

### Exports desatualizados e reimportação
Os arquivos de `arqivs/` são de 09–10/11/2026 e servem para desenvolver e testar os importadores. Os dados de verdade entram na **virada de cada módulo**: no dia em que o módulo estiver pronto, exportar de novo do app antigo, importar e parar de usar o app antigo.

- Importar é idempotente: o registro é localizado por `(source, source_id)` e atualizado, nunca duplicado. Reimportar um export mais novo traz o que mudou.
- Marcações de hábito são localizadas por `(hábito, dia)`: um export novo do Loop acrescenta os dias marcados depois e corrige os alterados.
- O que foi **apagado** no app antigo depois da primeira importação não é apagado aqui. Por isso a virada é única e sem uso em paralelo.

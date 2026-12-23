<p align="center"><img src="docs/banner.png" alt="hodie — o dia em blocos" width="100%"></p>

<p align="center"><code>ANDROID 11+</code> · <code>KOTLIN · COMPOSE · ROOM · KTOR</code> · <code>SVELTE 5</code> · <code>GPL-3.0</code></p>

---

**hodie** ("hoje", em latim) junta num app só o que antes ficava espalhado em cinco: tarefas, hábitos, livros, links salvos e a agenda do dia.

O celular é o servidor. Os dados ficam num banco SQLite no aparelho, sem nuvem, sem conta e sem sincronização. No computador, o mesmo celular serve um painel web pela rede local.

```
> o dia em blocos
  a agenda do celular vira a linha do dia: cada evento é um bloco
  (trabalho, estudo, rotina, planejar), com as tarefas e as metas dele.
```

<p align="center"><img src="docs/painel-hoje.png" alt="Hoje no painel: o bloco atual aberto, os próximos blocos, tarefas sem bloco, hábitos e projetos ativos" width="100%"></p>

## `[ módulos ]`

| | |
|---|---|
| **hoje** | O dia montado a partir da agenda. O bloco atual fica aberto, com o tempo que falta, as metas `[+1]` e as tarefas do contexto. Os outros blocos aparecem numa linha, e a rotina fica em cinza. Também mostra os hábitos de hoje, os projetos ativos com o próximo passo e o que você está lendo. |
| **planejar** | Substitui o planejamento no papel. Junta o que sobrou de ontem, o que é para hoje e o que está sem data no contexto de algum bloco do dia, e você distribui tudo pelos blocos. No painel dá para fazer só pelo teclado: `↑↓` `1–9` `h` `a` `l`. |
| **tasks** | Hoje, próximos, backlog e concluídas, com subtarefas, tags, repetição (`RRULE`) e "avisar no dia". **Projetos** são tarefas com passos, organizados em contexto › cliente › projeto. Um projeto tem fim e mostra o progresso; uma **área** é contínua. |
| **hábitos** | Sim/não ou numéricos, com frequência diária, semanal ou em dias certos. Mostra sequências, estabilidade e calendário. Hábitos ocultos continuam contando, mas o nome não aparece em lugar nenhum. |
| **livros** | Estantes lendo, próximos e lidos, com capas, notas em meias estrelas e tags. |
| **links** | Não lidos e arquivados. URLs ficam sem rastreadores, e o título e o ícone do site são buscados sozinhos. |
| **inbox** | Um campo para capturar qualquer coisa: `l:` vai para livros, `h:` para hábitos, `c:` para a lista de compras, uma URL para links e o resto para tasks, com a data lida do texto ("amanhã", "todo dia 7"). Também recebe o "Compartilhar" do Android. |

<p align="center"><img src="docs/painel-planejar.png" alt="Planejar o dia: à esquerda o que falta distribuir, à direita os blocos de hoje" width="100%"></p>

## `[ como funciona ]`

```
┌──────────── celular ────────────┐        ┌──── computador ────┐
│  app (Compose)                  │        │                    │
│  Room / SQLite  ◄── um banco só │  wi-fi │  navegador         │
│  Ktor  ── serve o painel ───────┼───────►│  painel (Svelte)   │
│  CalendarContract (só leitura)  │        │                    │
└─────────────────────────────────┘        └────────────────────┘
```

- **Agenda:** lida do calendário do Android (`READ_CALENDAR`), que já sincroniza com o Google Agenda. Não usa OAuth nem API do Google, e o app não escreve nada na agenda.
- **Painel:** o servidor só liga quando você liga, e só pela rede local. Um navegador novo mostra um código que você aprova no celular. Os navegadores pareados podem ser revogados no app.
  - fala em **HTTPS** (`https://<ip>:8443`), com um certificado gerado no celular. Para o navegador não avisar, salve o certificado em Ajustes › painel › **[salvar certificado]** e instale no PC como autoridade certificadora (no Chrome do Linux: `chrome://certificate-manager` › Locais › Personalizados, em certificados confiáveis). Ele só vale para IPs de rede local, e o painel acompanha a troca de IP. Sem instalar, confira se a impressão digital SHA-256 é a que o app mostra e aceite. O endereço antigo (`http://<ip>:8080`) redireciona.
- **Trava do app (opcional):** em Ajustes › segurança, o app pede a digital, o rosto ou o PIN do celular depois de um tempo fora. É uma trava de tela: não cifra nada e não cobre os widgets, as notificações nem os navegadores já autorizados. Não vai no export.
- **Banco cifrado (opcional):** em Ajustes › segurança, o banco no celular passa a ser cifrado com [SQLCipher](https://www.zetetic.net/sqlcipher/). A senha é aleatória e fica trancada no Android Keystore, fora do export e da restauração. Capas e anexos são arquivos à parte, na pasta privada do app, e não passam por essa cifra. O export continua levando uma cópia sem cifra do banco dentro do `.zip`, que sai cifrado pela chave de recuperação.
- **Backup:**
  - o export gera um `.zip` com JSON legível, cópia do SQLite, as capas dos livros e os anexos das tarefas;
  - a restauração precisa de aprovação no celular e guarda uma cópia do estado atual antes;
  - a cópia automática diária vai para uma pasta que você escolhe e guarda as 7 últimas. Sincronizando essa pasta com o PC (ex.: [Syncthing](https://syncthing.net)), sempre existe uma cópia fora do celular.
  - com a **chave de recuperação** (Ajustes › segurança), o export e a cópia automática saem cifrados no formato [age](https://age-encryption.org) (`.zip.age`). O celular guarda só a chave pública; a secreta fica com você. No PC, sem o hodie:

    ```sh
    age -d -i chave.txt hodie-auto-2026-12-04.zip.age > backup.zip
    ```
- **Importa de:** Tasks.org, Loop Habit Tracker, OpenReads e Deepr. Pode importar de novo sem duplicar.

<p align="center"><img src="docs/painel-projeto.png" alt="Página de um projeto no painel: contexto, cliente, progresso, passos e nota" width="100%"></p>

## `[ compilar ]`

Precisa de JDK 17, Android SDK (platform 36) e Node 22.

```sh
# 1. painel web (vai para os assets do APK)
cd web && npm install && npm run build && cd ..

# 2. testes e APK (as telas rodam no Robolectric, sem emulador)
./gradlew :app:testDebugUnitTest :app:assembleDebug

# 3. instalar
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Testes do painel no navegador, com o celular simulado:

```sh
cd web && npx playwright install chromium && npm test
```

Para mexer no painel com hot reload, apontando para o celular:

```sh
cd web && PHONE=https://<ip-do-celular>:8443 npm run dev
```

```
app/          app Android (Kotlin, Compose, Room, Ktor)
  data/       repositórios: tasks, hábitos, livros, links, agenda, blocos
  server/     servidor do painel, pareamento, restauração
  export/     export, restauração e backup automático
  ui/         telas
web/          painel em Svelte 5 + TypeScript
docs/         imagens deste README
```

O esquema do banco está em [`MODELO-DE-DADOS.md`](MODELO-DE-DADOS.md). As versões ficam em `app/schemas`, e as migrações são automáticas.

## `[ estado ]`

Uso pessoal, em uso diário e em desenvolvimento. A interface está em português. O APK assinado de cada versão fica em [Releases](https://github.com/wdlctrl/hodie/releases); o que mudou, no [`CHANGELOG.md`](CHANGELOG.md). Ainda não está em loja.

## `[ licença ]`

[GPL-3.0](LICENSE). Fontes empacotadas: [Inter](https://rsms.me/inter/) e [JetBrains Mono](https://www.jetbrains.com/lp/mono/), as duas sob a SIL Open Font License ([`FONTS-OFL.txt`](FONTS-OFL.txt)).

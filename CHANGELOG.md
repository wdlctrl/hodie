# Changelog

## 202612.4 — 23/12/2026

**Trava do app**
- Em Ajustes › segurança, o app pode pedir a digital, o rosto ou o PIN do celular ao abrir: na hora ou depois de 1, 5 ou 15 minutos fora. O que estava na tela continua lá depois de destravar.
- Com a trava ligada, a lista de recentes não mostra a tela do app. No Android 11 e 12, isso também bloqueia capturas de tela.
- Widgets, notificações, o "Compartilhar" e os navegadores já autorizados continuam funcionando sem destravar. Autorizar um navegador novo ou uma restauração exige destravar.

**Ícone**
- Ícone novo: um H de duas hastes com o ponto do destaque no lugar da barra, na mesma família do akoue e do syno. Vale para o app, o ícone temático, as notificações e o painel.

## 202612.3 — 23/12/2026

**Anexos**
- Tarefas, passos, projetos e áreas recebem arquivos de qualquer tipo, até 25 MB cada, pelo app ou pelo painel (dá para arrastar para a janela da tarefa). Um clipe na lista mostra quem tem anexo.
- No app, tocar abre o arquivo em outro app. No painel, imagem, PDF e texto abrem no navegador; o resto é baixado.
- Os anexos vão no backup e voltam na restauração. Apagar a tarefa apaga os arquivos. Numa tarefa que repete, eles ficam na que foi concluída.
- Banco v10: `task_attachments`.

**Painel**
- O conteúdo usa mais da tela em monitores largos: até 1800px, antes 1320px. O campo de captura também ficou mais largo.
- Sem o aviso de "conexão não é particular": Ajustes › painel › [salvar certificado] gera um certificado para instalar uma vez em cada PC. Só vale para endereços de rede local, e continua valendo quando o IP do celular muda. Nesta atualização o certificado do painel é trocado: quem já tinha aceitado o antigo confere e aceita de novo, ou instala o novo.

**Ajustes**
- As categorias ficam na mesma fila dos módulos, que desliza para o lado: a atual grande, as outras em cinza. No app: painel (onde abre), aparência, calendários, blocos, hábitos, backup e segurança.
- A tela do painel segue o visual do resto do app, e dá para permitir o calendário direto em Ajustes › calendários.
- No painel, backup, importação e ajustes saem das janelas e viram uma tela só, com a mesma fila. A tecla `,` abre e Esc volta.
- No painel, blocos de estudo também escolhem o contexto, como no app.

## 202612.2 — 22/12/2026

**Nome**
- O identificador do app passa de `app.personalos` para `app.hodie`. O Android trata como outro app: ele instala ao lado do antigo, vazio. Para trazer os dados, exporte no app antigo, instale o novo, restaure o backup nele e só então desinstale o antigo.
- Os exports saem como `hodie-AAAA-MM-DD.zip`. Os backups antigos continuam restaurando.

**Listas**
- Listas de compras em Tasks: mercado, farmácia, casa. Cada item tem nome, quantidade e link opcionais. Não entram na Hoje, no Backlog, no planejar nem nos avisos.
- O item marcado fica riscado no fim da lista até [limpar comprados]. Depois vira sugestão, com a última quantidade e o link.
- Inbox: `c: leite 2, pão` vai para a lista padrão (mercado) e `c farmácia: dipirona` para outra, criada se não existe.
- Banco v9: `tasks.quantity` e `tasks.url`.

**Widgets**
- Hábitos: os hábitos de hoje, um toque marca. Um numérico abre o app no valor. Os ocultos não aparecem, nem na contagem.
- Bloco agora: o bloco atual com o tempo que falta, as metas com [+1], as tarefas e os próximos passos. No bloco de planejar, [planejar o dia].
- A troca de bloco nos widgets acontece na hora certa.
- Letras maiores em todos os widgets.

**Testes**
- As telas do app e o painel têm testes automáticos, além dos avisos, da pasta de backup e das migrações do banco. Rodam no GitHub a cada push.

## 202612.1 — 14/12/2026

A partir desta, as versões seguem `AAAAMM.N`.

**Projetos**
- Etapas: separe os passos de um projeto em fases. Toque numa etapa para mandar os passos novos para ela. A etapa mostra quantos passos já foram feitos.
- Reordenar: [organizar] sobe e desce passos e etapas. Passar um passo por uma etapa troca a etapa dele. No painel, alt+↑/↓ faz o mesmo.
- Material: ligue links e livros de consulta a um projeto ou área. Um endereço novo colado ali também é salvo em Links.
- Bloco de estudo: mostra o próximo passo de cada projeto e área ativa do contexto. Por padrão, o contexto é a #estudos; dá para trocar em Ajustes › blocos.

**Widgets**
- Hoje: o bloco atual e as tarefas de hoje e atrasadas, com caixa para concluir sem abrir o app.
- Captura: a barra "> capturar…" abre o app direto no campo da Inbox.

**Segurança**
- Painel em HTTPS: `https://<ip>:8443`, com certificado autoassinado gerado no celular. A impressão digital (SHA-256) aparece em Painel e backup e no pedido de pareamento, para conferir com a do navegador. O endereço antigo `http://<ip>:8080` redireciona. O cookie da sessão só viaja cifrado. Em HTTPS o navegador libera as notificações do sistema.
- Banco cifrado (opcional, Ajustes › segurança): SQLCipher, com a senha no Android Keystore. Ligar e desligar converte o banco ao reabrir o app, conferindo tudo antes de trocar. O export continua com o banco sem cifra dentro do `.zip`.

**Limpeza**
- Banco v8: saem as tabelas do Gym, que nunca foram usadas. Backups antigos continuam restaurando.

## 0.3.0 — 04/12/2026

Primeira release pública.

**Dia**
- Hoje por blocos: a agenda do celular vira a linha do dia. Ajustes › blocos diz o que cada evento é (trabalho, estudo, rotina, planejar), com contexto (tag) e metas de contagem.
- Planejar o dia: o que sobrou de ontem, o de hoje e o sem data do contexto, distribuídos pelos blocos. Aviso no início do bloco de planejar. No painel, dá para fazer só pelo teclado.

**Tasks**
- Projetos e áreas: contexto › cliente › projeto › passos. O próximo passo aparece na Hoje e no planejar. Projetos podem ficar "para depois".

**Backup e segurança**
- Backup automático diário numa pasta escolhida (Ajustes › backup), guardando as 7 últimas cópias.
- Chave de recuperação (Ajustes › segurança): export e cópia automática saem cifrados no formato age (`.zip.age`). Restaurar um backup cifrado pede a chave no celular.
- O painel avisa quando passa uma semana sem cópia dos dados.

**Visual**
- Nome **hodie**, ícone com o monograma "h" e o ponto do destaque.

**Já existia**
- Tasks (listas, subtarefas, tags, repetição, aviso no dia), hábitos, livros, links, inbox com regras, Compartilhar do Android, agenda na Hoje, painel web pela rede local com pareamento, export e restauração, importadores do Tasks.org, Loop, OpenReads e Deepr.

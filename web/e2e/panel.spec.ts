import { expect, test, TODAY } from './phone.ts'

test('pareia com o celular e abre a hoje', async ({ phone, open }) => {
  phone.paired = false
  const page = await open()
  await page.getByRole('button', { name: 'Parear com o celular' }).click()
  await expect(page.getByText('123 456')).toBeVisible()
  phone.paired = true
  await page.clock.runFor(2_000)
  await expect(page.getByText('celular: conectado')).toBeVisible()
})

test('hoje conclui tarefa e esconde hábito oculto', async ({ phone, open }) => {
  phone.task({ title: 'Boleto', dueDate: '2026-12-21' })
  phone.task({ title: 'Proposta', dueDate: TODAY })
  phone.habit({ name: 'Leitura' })
  phone.habit({ name: 'Segredo', hidden: true })
  const page = await open()
  await expect(page.getByRole('heading', { name: '1 atrasada' })).toBeVisible()
  await page.getByRole('button', { name: 'Concluir Proposta' }).click()
  await expect(page.getByRole('button', { name: 'Reabrir Proposta' })).toBeVisible()

  await expect(page.getByText('Segredo')).toHaveCount(0)
  await page.getByRole('checkbox', { name: /^Leitura/ }).click()
  await expect(page.getByRole('checkbox', { name: /^Leitura/ })).toBeChecked()
  await page.getByRole('button', { name: '[mostrar]' }).click()
  await expect(page.getByText('Segredo')).toBeVisible()
})

test('celular fora do ar aparece na barra', async ({ phone, open }) => {
  const page = await open()
  await expect(page.getByText('celular: conectado')).toBeVisible()
  phone.fail.set('GET /api/tasks', { status: 500, error: 'caiu' })
  await page.clock.runFor(61_000)
  await expect(page.getByText('celular: sem resposta')).toBeVisible()
})

test('editor cria com subtarefa, avisa erro sem perder o texto e edita', async ({ phone, open }) => {
  const page = await open()
  await expect(page.getByText('nada para hoje.')).toBeVisible()
  await page.keyboard.press('n')
  const dialog = page.getByRole('dialog', { name: 'Nova tarefa' })
  await dialog.getByLabel('Título').fill('Proposta')
  await expect(dialog.getByRole('checkbox', { name: /Avisar no dia/ })).toBeDisabled() // sem data não há aviso
  await dialog.getByLabel('Data', { exact: true }).fill(TODAY)
  await dialog.getByRole('checkbox', { name: /Avisar no dia/ }).check()
  await dialog.getByLabel('Adicionar subtarefa').fill('Orçar')
  await dialog.getByLabel('Adicionar subtarefa').press('Enter')

  phone.fail.set('POST /api/tasks', { status: 400, error: 'Data inválida.' })
  await dialog.getByRole('button', { name: 'Salvar' }).click()
  await expect(dialog.getByRole('alert')).toHaveText('Data inválida.')
  await expect(dialog.getByLabel('Título')).toHaveValue('Proposta')
  phone.fail.clear()
  await dialog.getByRole('button', { name: 'Salvar' }).click()
  await expect(dialog).toBeHidden()
  await page.getByRole('button', { name: 'Mostrar subtarefas de Proposta' }).click()
  await expect(page.getByText('Orçar')).toBeVisible()
  expect(phone.tasks[0]).toMatchObject({ title: 'Proposta', dueDate: TODAY, remind: true })

  await page.getByRole('button', { name: 'Proposta', exact: true }).click()
  await page.getByRole('dialog', { name: 'Tarefa' }).getByLabel('Título').fill('Proposta final')
  await page.keyboard.press('Enter')
  await expect(page.getByRole('button', { name: 'Proposta final', exact: true })).toBeVisible()
})

test('anexos: vão ao salvar, um que falha não duplica a tarefa, e saem', async ({ phone, open }) => {
  const page = await open()
  await expect(page.getByText('nada para hoje.')).toBeVisible()
  await page.keyboard.press('n')
  const dialog = page.getByRole('dialog', { name: 'Nova tarefa' })
  await dialog.getByLabel('Título').fill('Boleto')
  await dialog.getByLabel('Data', { exact: true }).fill(TODAY)
  const pdf = (name: string) => ({ name, mimeType: 'application/pdf', buffer: Buffer.from('x') })
  await dialog.getByLabel('Anexar arquivo').setInputFiles([pdf('conta março.pdf'), pdf('recibo.pdf')])
  await expect(dialog.getByText('vai ao salvar')).toHaveCount(2)
  await dialog.getByRole('button', { name: 'Apagar anexo recibo.pdf' }).click()

  phone.fail.set('POST /api/tasks/1/attachments', { status: 400, error: 'Sem espaço.' })
  await dialog.getByRole('button', { name: 'Salvar' }).click()
  await expect(dialog.getByRole('alert')).toHaveText('conta março.pdf: Sem espaço.')
  phone.fail.clear()
  await dialog.getByRole('button', { name: 'Salvar' }).click()
  await expect(dialog).toBeHidden()
  expect(phone.tasks.map((t) => [t.title, t.attachments.map((a) => a.name)])).toEqual([['Boleto', ['conta março.pdf']]])
  await expect(page.getByRole('img', { name: 'com anexo' })).toBeVisible()

  await page.getByRole('button', { name: 'Boleto', exact: true }).click()
  const edit = page.getByRole('dialog', { name: 'Tarefa' })
  await expect(edit.getByRole('link', { name: 'conta março.pdf' })).toHaveAttribute('href', /^\/api\/attachments\/\d+$/)
  await expect(edit.getByText('1,2 MB')).toBeVisible()
  // Arrastado para a janela, vai na hora.
  const data = await page.evaluateHandle(() => { const d = new DataTransfer(); d.items.add(new File(['x'], 'foto.png')); return d })
  await page.dispatchEvent('body', 'drop', { dataTransfer: data })
  await expect(edit.getByRole('link', { name: 'foto.png' })).toBeVisible()
  if (process.env.SHOT) await page.screenshot({ path: process.env.SHOT })
  page.on('dialog', (d) => d.accept())
  await edit.getByRole('button', { name: 'Apagar anexo conta março.pdf' }).click()
  await expect(edit.getByRole('link', { name: 'conta março.pdf' })).toHaveCount(0)
  expect(phone.tasks[0].attachments).toHaveLength(1)
})

test('projeto ganha passo e o progresso anda', async ({ phone, open }) => {
  const site = phone.task({ title: 'Site', kind: 'project', client: 'Padaria' })
  phone.task({ title: 'Wireframe', parentId: site.id })
  const page = await open()
  await expect(page.getByText('celular: conectado')).toBeVisible()
  await page.keyboard.press('t')
  await page.getByLabel('Contextos, projetos e listas').getByRole('button', { name: /^Site/ }).click()
  const project = page.getByRole('region', { name: 'Site' })
  await expect(project.getByText('0/1')).toBeVisible()
  await project.getByLabel('Novo passo em Site').fill('Domínio')
  await project.getByLabel('Novo passo em Site').press('Enter')
  await expect(project.getByText('0/2')).toBeVisible()
  await project.getByRole('button', { name: 'Concluir Wireframe' }).click()
  await expect(project.getByText('1/2')).toBeVisible()
})

test('planejar só com o teclado', async ({ phone, open }) => {
  phone.task({ title: 'Boleto', dueDate: '2026-12-21' })
  phone.task({ title: 'Proposta', dueDate: TODAY })
  phone.task({ title: 'Mercado', dueDate: TODAY })
  phone.task({ title: 'Ligação', dueDate: TODAY })
  const page = await open()
  await expect(page.getByText('celular: conectado')).toBeVisible()
  await page.keyboard.press('p')
  const left = page.getByRole('region', { name: 'Para distribuir' })
  const right = page.getByRole('region', { name: 'Blocos de hoje' })
  await expect(left.getByRole('group')).toHaveCount(4)
  await page.keyboard.press('2') // Boleto → segundo bloco
  await expect(left.getByRole('group')).toHaveCount(3)
  await page.keyboard.press('ArrowDown')
  await page.keyboard.press('h') // Mercado → hoje sem bloco
  await expect(left.getByRole('group')).toHaveCount(2)
  await page.keyboard.press('ArrowUp')
  await page.keyboard.press('a') // Proposta → amanhã
  await expect(left.getByRole('group')).toHaveCount(1)
  await page.keyboard.press('l') // Ligação → lista
  await expect(left.getByText('tudo distribuído.')).toBeVisible()
  expect([...phone.placed]).toEqual([[1, '14:00'], [3, '']])
  expect(phone.tasks.map((t) => t.dueDate)).toEqual(['2026-12-21', '2026-12-23', TODAY, null])

  // Digitando num campo, as letras não viram comando.
  await right.getByLabel('Nova tarefa em Foco').fill('halo')
  await page.keyboard.press('Enter')
  await expect(right.getByText('halo')).toBeVisible()
  await right.getByRole('button', { name: 'Aumentar o alvo de Vídeos hoje' }).click()
  await expect(right.locator('.gcount')).toHaveText('3')
  await page.keyboard.press('Control+Enter')
  await expect(page.getByText('nada para hoje.').or(page.getByRole('button', { name: 'Concluir Mercado' }))).toBeVisible()
  expect(phone.plannedAt).not.toBeNull()
})

test('backup: copia agora e restaura um arquivo cifrado', async ({ phone, open }) => {
  const page = await open()
  await page.getByRole('button', { name: '[backup]', exact: true }).click()
  const dialog = page.locator('main')
  await expect(dialog.getByText('3 de 7 guardadas')).toBeVisible()
  await expect(dialog.getByText('última hoje 03:30')).toBeVisible()
  await dialog.getByRole('button', { name: '[fazer agora]' }).click()
  await expect(dialog.getByText('4 de 7 guardadas')).toBeVisible()

  const pick = () => dialog.getByLabel('[escolher backup…]').setInputFiles({ name: 'b.zip.age', mimeType: 'application/zip', buffer: Buffer.from('x') })
  phone.fail.set('POST /api/restore', { status: 400, error: 'O arquivo não é um .zip.' })
  await pick()
  await expect(dialog.getByRole('alert')).toHaveText('O arquivo não é um .zip.')
  phone.fail.clear()
  await pick()
  await expect(dialog.getByText('digite a chave de recuperação no celular')).toBeVisible()
  phone.restore = { status: 'done' }
  await page.clock.runFor(2_000)
  await expect(dialog.getByText('backup restaurado.')).toBeVisible()
})

test('ajustes: as categorias na fila dos módulos, e esc volta', async ({ phone, open }) => {
  const page = await open()
  await expect(page.getByText('celular: conectado')).toBeVisible()
  await page.keyboard.press(',')
  const dialog = page.locator('main')
  const nav = page.getByRole('navigation', { name: 'Ajustes' })
  await expect(dialog.getByRole('radio', { name: 'laranja' })).toBeChecked()

  const go = (name: string) => nav.getByRole('button', { name }).click()
  await go('calendários')
  await dialog.getByRole('switch', { name: /Feriados/ }).click()
  await expect(dialog.getByRole('switch', { name: /Feriados/ })).not.toBeChecked()
  expect(phone.calendars[1].hidden).toBe(true)

  await go('blocos')
  await dialog.getByRole('button', { name: /faculdade/ }).click()
  await expect(dialog.getByText('sem escolha, vale a #estudos')).toBeVisible()

  await go('importar')
  await dialog.getByLabel('Importar do Deepr').setInputFiles({ name: 'deepr.csv', mimeType: 'text/csv', buffer: Buffer.from('x') })
  await go('backup')
  await go('importar') // trocar de página não perde o resultado
  await expect(dialog.getByText('5 novos, 2 atualizados (1 linhas sem link).')).toBeVisible()

  await page.keyboard.press('Escape')
  await expect(nav).toBeHidden()
  await expect(page.getByRole('navigation', { name: 'Módulos' })).toBeVisible()
})

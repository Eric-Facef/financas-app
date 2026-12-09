'use strict';

// Servido pelo Spring (porta 8080): API na mesma origem ('').
// Aberto pelo Live Server / Vite (5500, 5501, 5173): usa a API em http://<mesmo host>:8080.
// Para outro endereço, defina window.API_BASE antes de carregar este arquivo.
const DEV_PORTS = ['5500', '5501', '5173'];
const API = window.API_BASE ?? (DEV_PORTS.includes(location.port) ? `http://${location.hostname}:8080` : '');
const state = { token: null, accounts: [], categories: [], dash: null, chart: null, registering: false, editingAcc: null, stmt: null, stFilter: 'all', txs: [], hidden: false, printing: false, notes: [], wd: null, wdChart: null, wdMode: 'total', editingNote: null, editingTx: null, review: [], pluggy: null };

const store = {
  get: (k, d = null) => { try { return localStorage.getItem(k) ?? d; } catch { return d; } },
  set: (k, v) => { try { localStorage.setItem(k, v); } catch { /* sem armazenamento */ } },
};
state.hidden = store.get('fin.hide') === '1';

const $ = (id) => document.getElementById(id);
const iso = (d = new Date()) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
const fmtDate = (s) => s.split('-').reverse().join('/');
const brl = (v) => (state.hidden && !state.printing ? 'R$ ••••' : Number(v).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' }));
// ---- cor do banco (pelo nome da conta)
const norm = (s) => String(s ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
const BANKS = [
  [/santander/, '#ff2a2a'], [/\bbb\b|banco do brasil|brasil/, '#ffd400'], [/nubank|\bnu\b/, '#a63cff'],
  [/itau/, '#ff7a1a'], [/bradesco/, '#ff2d6f'], [/caixa|\bcef\b/, '#2f8cff'], [/\binter\b/, '#ff8a00'],
  [/\bc6\b/, '#d9d9e0'], [/picpay/, '#21e06b'], [/mercado ?pago/, '#2cc7ff'], [/sicredi/, '#7ed321'],
  [/sicoob/, '#00c2a8'], [/\bbtg\b/, '#4d7cff'],
];
const bankColor = (a) => (BANKS.find(([re]) => re.test(norm(a.name))) || [])[1] || (a.type === 'SAVINGS' ? '#7c8cff' : '#00e5ff');
const bankStyle = (a) => { const c = bankColor(a); return `--c:${c};--c-rgb:${[1, 3, 5].map((i) => parseInt(c.slice(i, i + 2), 16)).join(',')}`; };
const accCard = (a) => `<div class="card acc-card" style="${bankStyle(a)}"><p class="text-xs acc-name truncate">${esc(a.name)}</p><h3 class="text-xl font-bold mt-1">${brl(a.balance)}</h3></div>`;

const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

function toast(msg, isError = false) {
  const el = $('toast');
  el.textContent = msg;
  el.className = `fixed bottom-4 left-1/2 -translate-x-1/2 px-4 py-2 rounded-lg text-sm shadow-lg ${isError ? 'toast-err' : 'toast-ok'}`;
  clearTimeout(toast.t);
  toast.t = setTimeout(() => el.classList.add('hidden'), 3500);
}

// ---------------------------------------------------------------- HTTP + sessão
async function api(path, { method = 'GET', body, retry = true } = {}) {
  const res = await fetch(`${API}/api/v1${path}`, {
    method,
    credentials: API ? 'include' : 'same-origin',
    headers: { ...(body && { 'Content-Type': 'application/json' }), ...(state.token && { Authorization: `Bearer ${state.token}` }) },
    body: body && JSON.stringify(body),
  });
  if (res.status === 401 && retry && !path.startsWith('/auth/')) {
    if (await refresh()) return api(path, { method, body, retry: false });
    showAuth();
    throw new Error('Sessão expirada. Entre novamente.');
  }
  if (res.status === 204) return null;
  const data = await res.json().catch(() => null);
  if (!res.ok) throw new Error(data?.errors ? Object.values(data.errors)[0] : data?.detail || 'Erro inesperado');
  return data;
}

// Uma única renovação por vez: o refresh token é rotacionado, chamadas paralelas o invalidariam.
let refreshing = null;
function refresh() {
  refreshing ??= (async () => {
    try {
      const res = await fetch(`${API}/api/v1/auth/refresh`, { method: 'POST', credentials: API ? 'include' : 'same-origin' });
      if (!res.ok) return false;
      const data = await res.json();
      state.token = data.accessToken;
      $('userEmail').textContent = data.email;
      return true;
    } catch { return false; }
  })().finally(() => { refreshing = null; });
  return refreshing;
}

function showAuth(note) {
  state.token = null;
  Object.assign(state, { dash: null, accounts: [], txs: [], stmt: null, notes: [], wd: null, editingNote: null, editingTx: null, review: [], pluggy: null });
  state.chart?.destroy(); state.chart = null;
  state.wdChart?.destroy(); state.wdChart = null;
  ['summary', 'accGroups', 'txList', 'stmtDoc', 'savCards', 'accList', 'auditBody', 'pkList', 'txCat', 'txAcc', 'gFrom', 'gTo', 'rFrom', 'rTo', 'stAcc', 'noteList', 'reviewList'].forEach((id) => ($(id).innerHTML = ''));
  ['leftover', 'rBalance', 'expTotal', 'wdTop', 'wdSub'].forEach((id) => ($(id).textContent = ''));
  $('appView').classList.add('hidden');
  $('authView').classList.remove('hidden');
  $('authNote').textContent = note || ''; $('authNote').classList.toggle('hidden', !note);
}

async function showApp() {
  $('authView').classList.add('hidden');
  $('appView').classList.remove('hidden');
  idle.last = Date.now();
  await load();
}

// ---------------------------------------------------------------- auth UI
$('authToggle').onclick = () => {
  state.registering = !state.registering;
  $('authTitle').textContent = $('authSubmit').textContent = state.registering ? 'Criar conta' : 'Entrar';
  $('authToggle').textContent = state.registering ? 'Já tem conta? Entrar' : 'Não tem conta? Cadastre-se';
  $('password').autocomplete = state.registering ? 'new-password' : 'current-password';
};

$('authForm').onsubmit = async (e) => {
  e.preventDefault();
  $('authError').classList.add('hidden');
  try {
    const data = await api(state.registering ? '/auth/register' : '/auth/login', {
      method: 'POST', body: { email: $('email').value, password: $('password').value },
    });
    state.token = data.accessToken;
    $('userEmail').textContent = data.email;
    $('password').value = '';
    await showApp();
  } catch (err) {
    $('authError').textContent = err.message;
    $('authError').classList.remove('hidden');
  }
};

async function logout(note) {
  await fetch(`${API}/api/v1/auth/logout`, { method: 'POST', credentials: API ? 'include' : 'same-origin' }).catch(() => {});
  showAuth(note);
}
$('logoutBtn').onclick = () => logout();

// ---------------------------------------------------------------- dados
const currentMonth = () => iso().slice(0, 7);

async function load() {
  // Firefox desktop não tem <input type=month>: valida o formato antes de chamar a API
  if (!/^\d{4}-\d{2}$/.test($('month').value)) $('month').value = currentMonth();
  const month = $('month').value;
  try {
    const [dash, cats, txs, audit, wd, notes, review, pluggy] = await Promise.all([
      api(`/dashboard?month=${month}`),
      api('/categories'),
      api(`/transactions?month=${month}&size=100`),
      api('/audit?size=50'),
      api(`/reports/weekday?month=${month}`).catch(() => null),
      api('/notes').catch(() => null),
      api('/transactions/review').catch(() => []),
      api('/pluggy/status').catch(() => null),
    ]);
    Object.assign(state, { dash, accounts: dash.accounts, categories: cats, txs: txs.content, wd, notes: notes ?? state.notes, review: review ?? [], pluggy });
    renderAccounts(); renderChart(); renderSelects(); renderTransactions(state.txs); renderAudit(audit.content); renderSavings(); renderAccountsTab(); renderWeekday(); renderNotes(); renderReview(); renderPluggy();
  } catch (err) { toast(err.message, true); }
}

// ---------------------------------------------------------------- render
const byType = (t) => state.accounts.filter((a) => a.type === t);
const sum = (list) => list.reduce((acc, a) => acc + a.balance, 0);

function renderAccounts() {
  const d = state.dash, cc = byType('CHECKING'), sv = byType('SAVINGS');
  $('summary').innerHTML = `
    <div class="card acc-card" style="--c:#00e5ff;--c-rgb:0,229,255"><p class="text-xs text-slate-400">Total geral</p>
      <h3 class="text-3xl font-bold mt-1">${brl(d.totalBalance)}</h3>
      <p class="text-xs text-slate-500 mt-2">Contas ${brl(sum(cc))} · Poupança ${brl(sum(sv))}</p></div>
    <div class="card acc-card" style="--c:#b98cff;--c-rgb:185,140,255"><p class="text-xs text-slate-400">Sobra do mês</p>
      <h3 class="text-3xl font-bold mt-1 ${d.leftover < 0 ? 'text-red-400' : 'text-purple-400'}">${brl(d.leftover)}</h3>
      <p class="text-xs text-slate-500 mt-2">Receitas <span class="text-emerald-400">${brl(d.income)}</span> · Despesas <span class="text-red-400">${brl(d.expenses)}</span></p></div>`;

  const group = (title, list, text) => `
    <div><div class="flex items-baseline gap-3 mb-2"><h2 class="font-semibold">${title}</h2><span class="text-sm font-semibold ${text}">${brl(sum(list))}</span></div>
      <div class="grid grid-cols-1 sm:grid-cols-3 gap-3">${list.map(accCard).join('') || '<p class="text-sm text-slate-500">Nenhuma conta. Adicione na aba Contas.</p>'}</div></div>`;
  $('accGroups').innerHTML = group('Contas correntes', cc, 'text-cyan-400') + group('Poupança', sv, 'text-purple-400');
}

function renderChart() {
  const list = state.dash.expensesByCategory;
  $('expTotal').textContent = `Total: ${brl(state.dash.expenses)}`;
  $('chartEmpty').classList.toggle('hidden', list.length > 0);
  $('chart').classList.toggle('hidden', list.length === 0);
  state.chart?.destroy();
  if (!list.length) return;
  state.chart = new Chart($('chart'), {
    type: 'doughnut',
    data: { labels: list.map((c) => `${c.name} (${c.percentage}%)`), datasets: [{ data: list.map((c) => c.total), backgroundColor: list.map((c) => c.color || '#6d6d7c'), borderColor: '#000', borderWidth: 2 }] },
    options: {
      responsive: true, maintainAspectRatio: false, cutout: '68%',
      plugins: { legend: { position: 'bottom', labels: { color: '#a1a1b0', font: { size: 11 } } },
        tooltip: { callbacks: { label: (ctx) => ` ${brl(ctx.raw)}` } } },
    },
  });
}

function fill(id, list, withBalance = true) {
  const el = $(id), prev = el.value;
  el.innerHTML = list.map((a) => `<option value="${esc(a.id)}">${esc(a.name)}${withBalance ? ' · ' + brl(a.balance) : ''}</option>`).join('');
  if ([...el.options].some((o) => o.value === prev)) el.value = prev;
}

function renderSelects() {
  const kind = $('txType').value;
  const prevCat = $('txCat').value;
  $('txCat').innerHTML = state.categories.filter((c) => c.kind === kind)
    .map((c) => `<option value="${esc(c.id)}">${esc(c.icon || '')} ${esc(c.name)}</option>`).join('');
  if ([...$('txCat').options].some((o) => o.value === prevCat)) $('txCat').value = prevCat;
  fill('txAcc', state.accounts, false);
  fill('gFrom', byType('CHECKING')); fill('gTo', byType('SAVINGS'));
  fill('rFrom', byType('SAVINGS')); fill('rTo', byType('CHECKING'));
  $('rBalance').textContent = brl(state.accounts.find((a) => a.id === $('rFrom').value)?.balance ?? 0);
  const prevStmt = $('stAcc').value;
  $('stAcc').innerHTML = '<option value="">Total (todas as contas)</option>'
    + state.accounts.map((a) => `<option value="${esc(a.id)}">${esc(a.name)}</option>`).join('');
  if ([...$('stAcc').options].some((o) => o.value === prevStmt)) $('stAcc').value = prevStmt;
}

// Uma linha de lançamento. Na lista de revisão (review=true) mostra também o botão "conferido".
function txRow(t, review = false) {
  const credit = t.type === 'INCOME' || t.type === 'TRANSFER_IN';
  const badges = `${t.source === 'IMPORTED' ? ' <span class="text-cyan-400" title="Veio do banco">🏦</span>' : ''}${t.needsReview && !review ? ' <span class="text-amber-400">· revisar</span>' : ''}`;
  return `<div class="flex items-center justify-between p-3 rounded-xl bg-slate-900/60 border border-slate-800">
      <div class="flex items-center gap-3 min-w-0"><span class="text-xl">${t.transferId ? '🔁' : esc(t.categoryIcon || '💳')}</span>
        <div class="min-w-0"><p class="text-sm font-semibold truncate">${esc(t.description)}${badges}</p>
        <p class="text-xs text-slate-400">${esc(t.categoryName || t.accountName)} · ${esc(t.accountName)} · ${fmtDate(t.occurredOn)}${t.occurredOn > iso() ? ' <span class="text-amber-400">(agendado)</span>' : ''}</p></div></div>
      <div class="flex items-center gap-3"><span class="text-sm font-bold font-mono ${credit ? 'text-emerald-400' : 'text-red-400'}">${credit ? '+' : '-'} ${brl(t.amount)}</span>
        ${review ? `<button data-tok="${esc(t.id)}" class="text-emerald-400 hover:text-emerald-300" title="Está certo, marcar como revisado">✓</button>` : ''}
        ${t.transferId ? '' : `<button data-tedit="${esc(t.id)}" class="text-slate-500 hover:text-cyan-400" title="Editar">✎</button>`}
        <button data-del="${esc(t.id)}" class="text-slate-500 hover:text-red-400" title="${t.source === 'IMPORTED' ? 'Excluir (não volta na próxima sincronização)' : 'Excluir'}">✕</button></div></div>`;
}

function renderTransactions(list) {
  $('txList').innerHTML = list.length ? list.map((t) => txRow(t)).join('')
    : '<p class="text-sm text-slate-500 text-center py-4">Nenhum lançamento neste mês.</p>';
}

function renderReview() {
  const list = state.review ?? [];
  $('reviewCard').classList.toggle('hidden', list.length === 0);
  $('reviewCount').textContent = list.length ? `(${list.length})` : '';
  $('reviewList').innerHTML = list.map((t) => txRow(t, true)).join('');
}

function renderPluggy() {
  const p = state.pluggy;
  $('pluggyCard').classList.toggle('hidden', !p?.available);
  if (!p?.available) return;
  const last = p.lastRunAt
    ? `Última tentativa: ${esc(new Date(p.lastRunAt).toLocaleString('pt-BR'))} · ${p.lastStatus === 'ERRO' ? '<span class="text-red-400">erro</span>' : '<span class="text-emerald-400">ok</span>'}`
    : 'Ainda não sincronizado.';
  $('pluggyInfo').innerHTML = `${last}${p.lastMessage ? `<br>${esc(p.lastMessage)}` : ''}`;
}

function renderAudit(list) {
  $('auditBody').innerHTML = list.map((l) => `<tr><td class="p-2 text-slate-400 font-mono">${new Date(l.createdAt).toLocaleString('pt-BR')}</td>
    <td class="p-2 font-semibold text-cyan-400">${esc(l.action)}</td><td class="p-2">${esc(l.entity)}</td>
    <td class="p-2 text-slate-300">${esc(Object.entries(l.details || {}).map(([k, v]) => `${k}: ${v}`).join(' · '))}</td></tr>`).join('');
}

function renderSavings() {
  $('leftover').textContent = brl(Math.max(state.dash.availableLeftover, 0));
  $('savCards').innerHTML = byType('SAVINGS').map(accCard).join('') || '<p class="text-sm text-slate-500">Nenhuma poupança. Adicione na aba Contas.</p>';
}

function renderAccountsTab() {
  $('accList').innerHTML = state.accounts.map((a) => `
    <div class="flex items-center justify-between gap-3 p-3 rounded-xl bg-slate-900/60 border border-slate-800" style="${bankStyle(a)}">
      <span class="dot"></span>
      <div class="min-w-0 flex-1"><p class="text-sm font-semibold truncate">${esc(a.name)}</p>
        <p class="text-xs text-slate-400">${a.type === 'SAVINGS' ? 'Poupança' : 'Conta corrente'} · ${brl(a.balance)}</p></div>
      <div class="flex gap-3 text-xs"><button data-edit="${esc(a.id)}" class="text-cyan-400">Editar</button>
        <button data-delacc="${esc(a.id)}" class="text-slate-500 hover:text-red-400">Excluir</button></div></div>`).join('');
}

// ---------------------------------------------------------------- ações
$('txType').onchange = renderSelects;
$('month').onchange = load;

// ---- criar / editar lançamento
function resetTxForm() {
  state.editingTx = null;
  $('txForm').reset(); $('txDate').value = iso();
  $('txTitle').textContent = 'Novo lançamento'; $('txSubmit').textContent = 'Salvar lançamento';
  $('txCancel').classList.add('hidden');
  renderSelects();
}

function startEdit(t) {
  state.editingTx = t.id;
  $('txType').value = t.type === 'INCOME' ? 'INCOME' : 'EXPENSE';
  renderSelects();                                   // recarrega as categorias do tipo escolhido
  if (t.categoryId) $('txCat').value = t.categoryId;
  $('txAcc').value = t.accountId;
  $('txDesc').value = t.description;
  $('txAmount').value = Number(t.amount).toFixed(2);
  $('txDate').value = t.occurredOn;
  $('txTitle').textContent = 'Editar lançamento'; $('txSubmit').textContent = 'Salvar alterações';
  $('txCancel').classList.remove('hidden');
  $('txForm').scrollIntoView({ behavior: 'smooth', block: 'center' });
}
$('txCancel').onclick = resetTxForm;

$('txForm').onsubmit = async (e) => {
  e.preventDefault();
  const body = {
    accountId: $('txAcc').value, categoryId: $('txCat').value, type: $('txType').value,
    amount: Number(Number($('txAmount').value).toFixed(2)), description: $('txDesc').value, occurredOn: $('txDate').value,
  };
  try {
    if (state.editingTx) await api(`/transactions/${state.editingTx}`, { method: 'PUT', body });
    else await api('/transactions', { method: 'POST', body });
    toast(state.editingTx ? 'Lançamento atualizado' : 'Lançamento salvo');
    resetTxForm();
    $('month').value = body.occurredOn.slice(0, 7);   // mostra o mês do lançamento, mesmo que seja outro
    await load();
  } catch (err) { toast(err.message, true); }
};

// Ações das linhas (lista do mês e lista "Para revisar"): excluir, editar, marcar como conferido
async function rowAction(e) {
  const btn = e.target.closest('button');
  if (!btn) return;
  const { del, tedit, tok } = btn.dataset;
  try {
    if (del) {
      if (!confirm('Excluir este lançamento?')) return;
      await api(`/transactions/${del}`, { method: 'DELETE' });
      if (state.editingTx === del) resetTxForm();
      toast('Lançamento excluído'); await load();
    } else if (tok) {
      await api(`/transactions/${tok}/reviewed`, { method: 'POST' }); await load();
    } else if (tedit) {
      const t = [...state.txs, ...state.review].find((x) => x.id === tedit);
      if (t) startEdit(t);
    }
  } catch (err) { toast(err.message, true); }
}
$('txList').onclick = rowAction;
$('reviewList').onclick = rowAction;

$('reviewAll').onclick = async () => {
  if (!confirm('Marcar todos os lançamentos como revisados?')) return;
  try { await api('/transactions/review/clear', { method: 'POST' }); await load(); }
  catch (err) { toast(err.message, true); }
};

// ---- sincronização com o banco (Pluggy)
$('pluggySync').onclick = async () => {
  const btn = $('pluggySync');
  btn.disabled = true; btn.textContent = 'Sincronizando…';
  try {
    const r = await api('/pluggy/sync', { method: 'POST' });
    toast(r.message);
  } catch (err) { toast(err.message, true); }
  finally { btn.disabled = false; btn.textContent = 'Sincronizar agora'; await load(); }
};

const balanceOf = (id) => state.accounts.find((a) => a.id === id)?.balance ?? 0;

$('gAll').onclick = () => {
  const value = Math.min(Math.max(state.dash.availableLeftover, 0), balanceOf($('gFrom').value));
  $('gAmount').value = value > 0 ? value.toFixed(2) : '';
};
$('rAll').onclick = () => { const v = balanceOf($('rFrom').value); $('rAmount').value = v > 0 ? v.toFixed(2) : ''; };
$('rFrom').onchange = () => { $('rBalance').textContent = brl(balanceOf($('rFrom').value)); };

// p = 'g' (guardar na poupança) ou 'r' (devolver para a conta corrente)
function bindTransfer(p, okMsg) {
  $(`${p}Form`).onsubmit = async (e) => {
    e.preventDefault();
    const from = $(`${p}From`).value, to = $(`${p}To`).value;
    if (!from || !to) return toast('Cadastre as contas de origem e destino na aba Contas', true);
    const date = $(`${p}Date`).value || iso();
    try {
      await api('/transfers', { method: 'POST', body: {
        fromAccountId: from, toAccountId: to,
        amount: Number(Number($(`${p}Amount`).value).toFixed(2)), description: $(`${p}Desc`).value, occurredOn: date,
      } });
      $(`${p}Amount`).value = ''; $(`${p}Date`).value = iso(); toast(okMsg);
      $('month').value = date.slice(0, 7);
      await load();
    } catch (err) { toast(err.message, true); }
  };
}
bindTransfer('g', 'Valor guardado na poupança');
bindTransfer('r', 'Valor devolvido para a conta corrente');

// ---- contas
const PRESETS = { santander: ['Santander', 'CHECKING'], nubank: ['Nubank', 'CHECKING'], bb: ['Banco do Brasil', 'CHECKING'], bbp: ['Poupança BB', 'SAVINGS'] };
document.querySelectorAll('[data-preset]').forEach((b) => (b.onclick = () => {
  if (state.editingAcc) return;
  [$('accName').value, $('accType').value] = PRESETS[b.dataset.preset];
}));

function resetAccForm() {
  state.editingAcc = null;
  $('accForm').reset();
  $('accType').disabled = false;
  $('accFormTitle').textContent = 'Adicionar conta';
  $('accSubmit').textContent = 'Adicionar conta';
  $('accCancel').classList.add('hidden');
  $('presets').classList.remove('hidden');
}
$('accCancel').onclick = resetAccForm;

$('accList').onclick = async (e) => {
  const edit = e.target.dataset.edit, del = e.target.dataset.delacc;
  if (edit) {
    const a = state.accounts.find((x) => x.id === edit);
    state.editingAcc = edit;
    $('accName').value = a.name; $('accType').value = a.type; $('accType').disabled = true;
    $('accInitial').value = a.initialBalance;
    $('accFormTitle').textContent = `Editar conta: ${a.name}`;
    $('accSubmit').textContent = 'Salvar alterações';
    $('accCancel').classList.remove('hidden'); $('presets').classList.add('hidden');
    $('accName').focus();
  } else if (del && confirm('Excluir esta conta? (só é possível se ela não tiver lançamentos)')) {
    try { await api(`/accounts/${del}`, { method: 'DELETE' }); toast('Conta excluída'); await load(); }
    catch (err) { toast(err.message, true); }
  }
};

$('accForm').onsubmit = async (e) => {
  e.preventDefault();
  const initialBalance = Number(Number($('accInitial').value || 0).toFixed(2));
  try {
    if (state.editingAcc) {
      await api(`/accounts/${state.editingAcc}`, { method: 'PUT', body: { name: $('accName').value, initialBalance } });
    } else {
      await api('/accounts', { method: 'POST', body: { name: $('accName').value, type: $('accType').value, initialBalance } });
    }
    resetAccForm(); toast('Conta salva'); await load();
  } catch (err) { toast(err.message, true); }
};

function setTab(name) {
  document.querySelectorAll('.tab').forEach((b) => b.classList.toggle('on', b.dataset.tab === name));
  ['dash', 'ext', 'rel', 'poup', 'contas', 'notas', 'seg', 'audit'].forEach((t) => $(`t-${t}`).classList.toggle('hidden', t !== name));
  if (name === 'seg') loadPasskeys();
  if (name === 'ext') loadStatement();
  if (name === 'rel') { renderChart(); renderWeekday(); }   // gráficos recriados já com a aba visível (tamanho certo)
  if (name === 'notas') loadNotes();
}
document.querySelectorAll('.tab').forEach((b) => (b.onclick = () => setTab(b.dataset.tab)));

// ---------------------------------------------------------------- relatório: gasto por dia da semana
const WD = ['Segunda', 'Terça', 'Quarta', 'Quinta', 'Sexta', 'Sábado', 'Domingo'];

function renderWeekday() {
  const r = state.wd;
  state.wdChart?.destroy(); state.wdChart = null;
  const empty = !r || Number(r.total) === 0;
  $('wdEmpty').textContent = r ? 'Sem despesas neste mês.' : 'Relatório indisponível no momento.';
  $('wdEmpty').classList.toggle('hidden', !empty);
  $('wdChart').classList.toggle('hidden', empty);
  $('wdTop').textContent = '';
  $('wdSub').textContent = '';
  if (r) {
    const [y, m] = r.month.split('-').map(Number);
    const label = new Date(y, m - 1, 1).toLocaleDateString('pt-BR', { month: 'long', year: 'numeric' });
    $('wdSub').textContent = `${label} · até ${fmtDate(r.until)}`;
  }
  if (empty) return;

  const avg = state.wdMode === 'avg';
  const vals = r.days.map((d) => Number(avg ? d.average : d.total));
  const top = vals.indexOf(Math.max(...vals));
  const d = r.days[top];
  $('wdTop').textContent = `Dia com mais gastos: ${WD[top]}, ${brl(vals[top])}`
    + (avg ? ' em média por dia.' : ` em ${d.entries} lançamento${d.entries === 1 ? '' : 's'}.`);

  state.wdChart = new Chart($('wdChart'), {
    type: 'bar',
    data: { labels: WD.map((n) => n.slice(0, 3)), datasets: [{ data: vals, borderRadius: 6,
      backgroundColor: vals.map((_, i) => (i === top ? '#ff4d6d' : 'rgba(255,77,109,.35)')) }] },
    options: {
      responsive: true, maintainAspectRatio: false,
      plugins: { legend: { display: false }, tooltip: { callbacks: { label: (c) => ` ${brl(c.raw)}` } } },
      scales: {
        x: { grid: { display: false }, ticks: { color: '#a1a1b0' } },
        y: { beginAtZero: true, grid: { color: '#1d1d27' },
          ticks: { color: '#8f8fa0', callback: (v) => (state.hidden ? '' : Number(v).toLocaleString('pt-BR')) } },
      },
    },
  });
}

document.querySelectorAll('[data-wd]').forEach((b) => (b.onclick = () => {
  state.wdMode = b.dataset.wd;
  document.querySelectorAll('[data-wd]').forEach((x) => x.classList.toggle('on', x === b));
  renderWeekday();
}));

// ---------------------------------------------------------------- notas (lembretes soltos)
function renderNotes() {
  const pending = state.notes.filter((n) => !n.done).length, done = state.notes.length - pending;
  document.querySelector('[data-tab=notas]').textContent = pending ? `Notas (${pending})` : 'Notas';
  $('noteClear').classList.toggle('hidden', done === 0);
  $('noteClear').textContent = `Apagar feitas (${done})`;
  $('noteList').innerHTML = state.notes.length ? state.notes.map((n) => `
    <div class="flex items-center gap-3 p-3 rounded-xl bg-slate-900/60 border border-slate-800">
      <button data-ndone="${esc(n.id)}" role="checkbox" aria-checked="${n.done}" aria-label="Marcar como feita" class="note-box ${n.done ? 'on' : ''}">${n.done ? '✓' : ''}</button>
      ${state.editingNote === n.id
        ? `<input data-nedit="${esc(n.id)}" class="in flex-1" maxlength="300" aria-label="Editar nota" value="${esc(n.text)}">`
        : `<p data-ntext="${esc(n.id)}" class="flex-1 text-sm break-words cursor-text ${n.done ? 'line-through text-slate-500' : ''}">${esc(n.text)}</p>`}
      <button data-ndel="${esc(n.id)}" class="text-slate-500 hover:text-red-400 px-1" aria-label="Excluir nota">✕</button></div>`).join('')
    : '<p class="text-sm text-slate-500 text-center py-4">Nenhuma nota. Escreva um lembrete acima, por exemplo: dar R$ 7 para a mãe.</p>';
  $('noteList').querySelector('[data-nedit]')?.focus();
}

async function loadNotes() {
  try { state.notes = await api('/notes'); renderNotes(); }
  catch (err) { toast(err.message, true); }
}

$('noteForm').onsubmit = async (e) => {
  e.preventDefault();
  const text = $('noteText').value.trim();
  if (!text) return;
  try {
    await api('/notes', { method: 'POST', body: { text } });
    $('noteText').value = '';
    await loadNotes();
  } catch (err) { toast(err.message, true); }
};

$('noteList').onclick = async (e) => {
  const t = e.target.closest('[data-ndone],[data-ndel],[data-ntext]');
  if (!t) return;
  try {
    if (t.dataset.ndone) {
      const n = state.notes.find((x) => x.id === t.dataset.ndone);
      n.done = !n.done; renderNotes();   // marca na hora; a lista é recarregada em seguida (feitas vão para o fim)
      await api(`/notes/${n.id}`, { method: 'PUT', body: { text: n.text, done: n.done } });
      await loadNotes();
    } else if (t.dataset.ndel) {
      await api(`/notes/${t.dataset.ndel}`, { method: 'DELETE' });
      await loadNotes();
    } else {
      state.editingNote = t.dataset.ntext; renderNotes();
    }
  } catch (err) { toast(err.message, true); await loadNotes(); }
};

async function saveNoteEdit(input) {
  const id = input.dataset.nedit;
  if (state.editingNote !== id) return;   // já cancelado/salvo (o blur dispara de novo ao remover o campo)
  state.editingNote = null;
  const n = state.notes.find((x) => x.id === id), text = input.value.trim();
  if (!n || !text || text === n.text) return renderNotes();
  try { await api(`/notes/${id}`, { method: 'PUT', body: { text, done: n.done } }); await loadNotes(); }
  catch (err) { toast(err.message, true); renderNotes(); }
}
$('noteList').addEventListener('focusout', (e) => { if (e.target.dataset?.nedit) saveNoteEdit(e.target); });
$('noteList').addEventListener('keydown', (e) => {
  if (!e.target.dataset?.nedit) return;
  if (e.key === 'Enter') { e.preventDefault(); e.target.blur(); }                 // o blur salva
  if (e.key === 'Escape') { state.editingNote = null; renderNotes(); }           // cancela sem salvar
});

$('noteClear').onclick = async () => {
  if (!confirm('Apagar todas as notas marcadas como feitas?')) return;
  try { await api('/notes/done', { method: 'DELETE' }); toast('Notas feitas apagadas'); await loadNotes(); }
  catch (err) { toast(err.message, true); }
};

// ---------------------------------------------------------------- extrato (por conta ou total)
const dayTitle = (s) => {
  const [y, m, d] = s.split('-').map(Number);
  const t = new Date(y, m - 1, d).toLocaleDateString('pt-BR', { weekday: 'long', day: 'numeric', month: 'long' });
  return t.charAt(0).toUpperCase() + t.slice(1);
};

function stmtRange(kind) {
  const now = new Date(), y = now.getFullYear(), m = now.getMonth();
  if (kind === 'month') return [iso(new Date(y, m, 1)), iso(new Date(y, m + 1, 0))];
  if (kind === 'prev') return [iso(new Date(y, m - 1, 1)), iso(new Date(y, m, 0))];
  if (kind === '30') return [iso(new Date(y, m, now.getDate() - 29)), iso(now)];
  return [$('stFrom').value, $('stTo').value];
}

async function loadStatement() {
  const [from, to] = stmtRange($('stPeriod').value);
  if (!from || !to) return;
  const q = new URLSearchParams({ from, to });
  if ($('stAcc').value) q.set('accountId', $('stAcc').value);
  try { state.stmt = await api(`/statements?${q}`); renderStatement(); }
  catch (err) { toast(err.message, true); }
}

function stmtEntryHtml(e, consolidated, withDate = false) {
  const amount = e.internal ? `<span class="font-semibold text-slate-300">${brl(e.amount)}</span>`
    : e.delta >= 0 ? `<span class="font-semibold pos text-emerald-400">+ ${brl(e.amount)}</span>`
      : `<span class="font-semibold neg text-red-400">− ${brl(e.amount)}</span>`;
  const icon = e.type.startsWith('TRANSFER') ? '🔁' : esc(e.categoryIcon || '💳');
  const sub = [e.label || e.categoryName, consolidated && !e.internal ? e.accountName : null, withDate ? fmtDate(e.date) : null]
    .filter(Boolean).map(esc).join(' · ');
  return `<div class="flex items-center justify-between gap-3 py-2">
    <div class="flex items-center gap-3 min-w-0"><span class="text-lg">${icon}</span>
      <div class="min-w-0"><p class="text-sm font-semibold truncate">${esc(e.description)}</p><p class="text-xs text-slate-400">${sub}</p></div></div>
    <div class="text-sm whitespace-nowrap">${amount}</div></div>`;
}

function renderStatement() {
  const s = state.stmt;
  if (!s) return;
  const f = state.stFilter;
  const keep = (e) => f === 'all' || (f === 'in' && e.delta > 0) || (f === 'out' && e.delta < 0);
  const days = [...s.days].reverse().map((d) => ({ ...d, entries: d.entries.filter(keep).reverse() })).filter((d) => d.entries.length);
  const upcoming = s.scheduled.filter(keep);
  const row = (label, value, cls = '') => `<div class="flex justify-between py-1"><span class="text-slate-400">${label}</span><span class="font-semibold ${cls}">${value}</span></div>`;

  $('stmtDoc').innerHTML = `
    <div class="flex justify-between items-start gap-3 pb-3 border-b border-slate-700">
      <div><p class="text-xs text-slate-400">Extrato</p>
        <h2 class="text-lg font-bold">${esc(s.accountName)}</h2>
        <p class="text-xs text-slate-400">${fmtDate(s.from)} a ${fmtDate(s.to)}</p></div>
      <div class="text-right text-xs text-slate-400"><p class="font-semibold">Finanças</p>
        <p>Gerado em ${new Date(s.generatedAt).toLocaleString('pt-BR')}</p></div>
    </div>
    <div class="py-3 text-sm border-b border-slate-700">
      ${row('Saldo anterior', brl(s.openingBalance))}${row('Entradas', '+ ' + brl(s.totalIn), 'pos text-emerald-400')}
      ${row('Saídas', '− ' + brl(s.totalOut), 'neg text-red-400')}${row('Saldo final', brl(s.closingBalance))}
    </div>
    ${days.length ? days.map((d) => `
      <div class="pt-4"><p class="text-xs font-semibold text-slate-400 pb-1">${esc(dayTitle(d.date))}</p>
        <div class="divide-y divide-slate-800/70">${d.entries.map((e) => stmtEntryHtml(e, s.consolidated)).join('')}</div>
        ${f === 'all' ? `<div class="flex justify-between text-xs text-slate-400 pt-2 border-t border-slate-800"><span>Saldo do dia</span><span class="font-semibold">${brl(d.closingBalance)}</span></div>` : ''}
      </div>`).join('') : '<p class="text-sm text-slate-500 text-center py-6">Nenhum lançamento no período.</p>'}
    ${upcoming.length ? `<div class="pt-5"><p class="text-xs font-semibold text-amber-400 pb-1">Agendados (ainda não entram no saldo)</p>
      <div class="divide-y divide-slate-800/70">${upcoming.map((e) => stmtEntryHtml(e, s.consolidated, true)).join('')}</div></div>` : ''}`;
}

function buildCsv(s) {
  const q = (v) => `"${String(v ?? '').replace(/"/g, '""')}"`;
  const n = (v) => Number(v).toFixed(2).replace('.', ',');
  const lines = [['"Data"', '"Descrição"', '"Conta"', '"Categoria / transferência"', 'Valor', 'Saldo']];
  s.days.forEach((d) => d.entries.forEach((e) => lines.push(
    [q(fmtDate(e.date)), q(e.description), q(e.accountName), q(e.label || e.categoryName || ''), n(e.delta), n(e.balanceAfter)])));
  return lines.map((l) => l.join(';')).join('\r\n');
}

$('stAcc').onchange = loadStatement;
$('stPeriod').onchange = () => { $('stCustom').classList.toggle('hidden', $('stPeriod').value !== 'custom'); loadStatement(); };
$('stFrom').onchange = $('stTo').onchange = loadStatement;
document.querySelectorAll('[data-sf]').forEach((b) => (b.onclick = () => {
  state.stFilter = b.dataset.sf;
  document.querySelectorAll('[data-sf]').forEach((x) => x.classList.toggle('on', x === b));
  renderStatement();
}));
$('stPrint').onclick = () => window.print();
$('stCsv').onclick = () => {
  if (!state.stmt) return;
  const s = state.stmt;
  const a = document.createElement('a');
  a.href = URL.createObjectURL(new Blob(['\uFEFF' + buildCsv(s)], { type: 'text/csv;charset=utf-8' }));
  const nome = (s.accountName || 'total').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/[^a-z0-9]+/g, '-');
  a.download = `extrato-${nome}-${s.from}_${s.to}.csv`;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
};

// ---------------------------------------------------------------- login por digital (passkeys / WebAuthn)
// O servidor manda/recebe binários em base64url; o navegador usa ArrayBuffer. Estas funções convertem.
const b64 = {
  enc: (buf) => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, ''),
  dec: (s) => Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0)).buffer,
};
const passkeysSupported = () => !!(window.PublicKeyCredential && navigator.credentials);

const creationOptions = (pk) => ({
  ...pk,
  challenge: b64.dec(pk.challenge),
  user: { ...pk.user, id: b64.dec(pk.user.id) },
  excludeCredentials: (pk.excludeCredentials || []).map((c) => ({ ...c, id: b64.dec(c.id) })),
});
const requestOptions = (pk) => ({
  ...pk,
  challenge: b64.dec(pk.challenge),
  allowCredentials: (pk.allowCredentials || []).map((c) => ({ ...c, id: b64.dec(c.id) })),
});
// Mesmo formato que a biblioteca da Yubico espera (igual ao do "webauthn-json")
const attestationJson = (c) => ({
  type: c.type, id: c.id, rawId: b64.enc(c.rawId), clientExtensionResults: c.getClientExtensionResults(),
  response: {
    clientDataJSON: b64.enc(c.response.clientDataJSON),
    attestationObject: b64.enc(c.response.attestationObject),
    transports: c.response.getTransports ? c.response.getTransports() : [],
  },
});
const assertionJson = (c) => ({
  type: c.type, id: c.id, rawId: b64.enc(c.rawId), clientExtensionResults: c.getClientExtensionResults(),
  response: {
    clientDataJSON: b64.enc(c.response.clientDataJSON),
    authenticatorData: b64.enc(c.response.authenticatorData),
    signature: b64.enc(c.response.signature),
    ...(c.response.userHandle && { userHandle: b64.enc(c.response.userHandle) }),
  },
});

function pkError(err) {
  if (err.name === 'NotAllowedError') return 'Operação cancelada ou expirou. Tente de novo.';
  if (err.name === 'InvalidStateError') return 'Este aparelho já está cadastrado.';
  if (err.name === 'SecurityError') return 'O endereço do site não confere com o configurado no servidor (PASSKEY_RP_ID).';
  return err.message;
}

async function loginWithPasskey() {
  const { challengeId, options } = await api('/auth/passkey/options', { method: 'POST' });
  const cred = await navigator.credentials.get({ publicKey: requestOptions(options.publicKey) });
  const data = await api('/auth/passkey/login', { method: 'POST', body: { challengeId, credential: assertionJson(cred) } });
  state.token = data.accessToken;
  $('userEmail').textContent = data.email;
  await showApp();
}

async function registerPasskey() {
  const name = prompt('Dê um nome para este aparelho (ex.: Meu celular)', 'Meu celular');
  if (name === null) return;
  const { challengeId, options } = await api('/passkeys/register/options', { method: 'POST' });
  const cred = await navigator.credentials.create({ publicKey: creationOptions(options.publicKey) });
  await api('/passkeys/register/verify', { method: 'POST', body: { challengeId, name, credential: attestationJson(cred) } });
}

async function loadPasskeys() {
  const ok = passkeysSupported();
  $('pkUnsupported').classList.toggle('hidden', ok);
  $('pkAdd').classList.toggle('hidden', !ok);
  try {
    const list = await api('/passkeys');
    const d = (v) => new Date(v).toLocaleDateString('pt-BR');
    $('pkList').innerHTML = list.length ? list.map((p) => `
      <div class="flex items-center justify-between p-3 rounded-xl bg-slate-900/60 border border-slate-800">
        <div class="min-w-0"><p class="text-sm font-semibold truncate">${esc(p.name)}</p>
          <p class="text-xs text-slate-400">Criada em ${d(p.createdAt)}${p.lastUsedAt ? ' · último uso ' + d(p.lastUsedAt) : ''}</p></div>
        <button data-delpk="${esc(p.id)}" class="text-xs text-slate-500 hover:text-red-400">Remover</button></div>`).join('')
      : '<p class="text-sm text-slate-500">Nenhuma digital cadastrada.</p>';
  } catch (err) { toast(err.message, true); }
}

$('pkLogin').onclick = async () => {
  $('authError').classList.add('hidden');
  try { await loginWithPasskey(); }
  catch (err) { $('authError').textContent = pkError(err); $('authError').classList.remove('hidden'); }
};
$('pkAdd').onclick = async () => {
  try { await registerPasskey(); toast('Digital ativada neste aparelho'); await loadPasskeys(); }
  catch (err) { toast(pkError(err), true); }
};
$('pkList').onclick = async (e) => {
  const id = e.target.dataset.delpk;
  if (!id || !confirm('Remover esta digital? Você ainda poderá entrar com e-mail e senha.')) return;
  try { await api(`/passkeys/${id}`, { method: 'DELETE' }); toast('Digital removida'); await loadPasskeys(); }
  catch (err) { toast(err.message, true); }
};
if (passkeysSupported()) $('pkLoginBox').classList.remove('hidden');

// ---------------------------------------------------------------- olho: esconde os valores
function setHidden(v) {
  state.hidden = v; store.set('fin.hide', v ? '1' : '0');
  $('eyeBtn').setAttribute('aria-pressed', String(v));
  $('eyeOn').classList.toggle('hidden', v); $('eyeOff').classList.toggle('hidden', !v);
  if (state.dash) { renderAccounts(); renderChart(); renderSelects(); renderTransactions(state.txs); renderSavings(); renderAccountsTab(); renderStatement(); renderWeekday(); }
}
$('eyeBtn').onclick = () => setHidden(!state.hidden);
setHidden(state.hidden);
// o extrato impresso / em PDF sempre sai com os valores
window.addEventListener('beforeprint', () => { state.printing = true; renderStatement(); });
window.addEventListener('afterprint', () => { state.printing = false; renderStatement(); });

// ---------------------------------------------------------------- relatórios extras (aba Relatórios)
// Bloco independente: só lê a API (/reports/...) e desenha em cards próprios dentro de #t-rel.
// Não altera os gráficos "dia da semana" e "categorias (%)" acima.
const rep = { data: null, charts: {}, seq: 0 };
const MES = ['jan', 'fev', 'mar', 'abr', 'mai', 'jun', 'jul', 'ago', 'set', 'out', 'nov', 'dez'];
const monthLabel = (ym) => `${MES[Number(ym.slice(5, 7)) - 1]}/${ym.slice(2, 4)}`;
const axisMoney = (v) => (state.hidden ? '' : Number(v).toLocaleString('pt-BR'));
const repVisible = () => !$('t-rel').classList.contains('hidden');
const signed = (v) => `${v >= 0 ? '+' : '−'} ${brl(Math.abs(v))}`;

const REP_CARDS = [
  ['rpPace', 'Ritmo de gastos no mês', 'Despesa acumulada dia a dia, comparada ao mês anterior'],
  ['rpMonthly', 'Receitas × despesas', 'Últimos 6 meses, com a sobra de cada mês'],
  ['rpCats', 'Categorias: mês × mês anterior', 'As 8 maiores despesas; o resto soma em "Outras"'],
  ['rpNet', 'Evolução do saldo', 'Saldo no fim de cada mês (últimos 12), contas e poupança'],
];

$('t-rel').insertAdjacentHTML('beforeend', `<div class="grid grid-cols-1 lg:grid-cols-2 gap-5 items-start">${REP_CARDS.map(([id, title, hint]) => `
  <div class="card">
    <h2 class="font-semibold">${title}</h2>
    <p class="text-xs text-slate-500">${hint}</p>
    <p id="${id}Top" class="text-sm text-slate-300 my-3 min-h-[1.25rem]"></p>
    <div id="${id}Box" class="relative" style="height:240px">
      <canvas id="${id}Cv"></canvas>
      <div id="${id}Empty" class="hidden absolute inset-0"><p class="h-full flex items-center justify-center text-center text-sm text-slate-500"></p></div>
    </div>
  </div>`).join('')}</div>`);

function repClear() {
  Object.values(rep.charts).forEach((c) => c?.destroy());
  rep.charts = {};
  REP_CARDS.forEach(([id]) => { $(`${id}Top`).textContent = ''; });
}

// Prepara o card: apaga o gráfico anterior e mostra o texto de "vazio" quando não há o que desenhar.
function repPrep(id, { ok, empty, top = '', height = 240 }) {
  rep.charts[id]?.destroy(); rep.charts[id] = null;
  $(`${id}Top`).textContent = ok ? top : '';
  $(`${id}Box`).style.height = `${height}px`;
  $(`${id}Cv`).classList.toggle('hidden', !ok);
  $(`${id}Empty`).classList.toggle('hidden', ok);
  $(`${id}Empty`).firstElementChild.textContent = empty;
  return ok;
}

const repBase = () => ({
  responsive: true, maintainAspectRatio: false, interaction: { mode: 'index', intersect: false },
  plugins: { legend: { position: 'bottom', labels: { color: '#a1a1b0', font: { size: 11 }, boxWidth: 12 } },
    tooltip: { callbacks: { label: (c) => ` ${c.dataset.label}: ${brl(c.raw)}` } } },
});
const repGrid = { color: '#1d1d27' };
const repTicks = { color: '#8f8fa0' };

// Linha: o acumulado do mês é uma série contínua; o mês anterior serve de régua.
function renderPace() {
  const r = rep.data.pace;
  const cur = r ? Number(r.currentTotal) : 0, prevSame = r ? Number(r.previousSamePoint) : 0;
  let top = '';
  if (r && r.elapsedDays > 0) {
    const pct = prevSame > 0 ? ` (${cur >= prevSame ? '+' : '−'}${Math.abs(Math.round(((cur - prevSame) / prevSame) * 100))}%)` : '';
    top = `Até o dia ${r.elapsedDays}: ${brl(cur)}. No mês anterior, até o mesmo dia: ${brl(prevSame)}${pct}.`;
  }
  if (!repPrep('rpPace', { ok: !!r && (cur > 0 || Number(r.previousTotal) > 0), top,
    empty: r ? 'Sem despesas neste mês nem no anterior.' : 'Relatório indisponível no momento.' })) return;

  const days = Math.max(r.daysInMonth, r.previous.length);
  rep.charts.rpPace = new Chart($('rpPaceCv'), {
    type: 'line',
    data: {
      labels: Array.from({ length: days }, (_, i) => String(i + 1)),
      datasets: [
        { label: monthLabel(r.month), data: r.current.map(Number), borderColor: '#ff4d6d', backgroundColor: 'rgba(255,77,109,.12)',
          fill: true, tension: 0.25, borderWidth: 2.5, pointRadius: 0, pointHoverRadius: 4 },
        { label: monthLabel(r.previousMonth), data: r.previous.map(Number), borderColor: '#8f8fa0', borderDash: [6, 4],
          fill: false, tension: 0.25, borderWidth: 2, pointRadius: 0, pointHoverRadius: 4 },
      ],
    },
    options: { ...repBase(),
      plugins: { ...repBase().plugins, tooltip: { callbacks: { title: (i) => `Dia ${i[0].label}`, label: (c) => ` ${c.dataset.label}: ${brl(c.raw)}` } } },
      scales: { x: { grid: { display: false }, ticks: { ...repTicks, maxTicksLimit: 10 } },
        y: { beginAtZero: true, grid: repGrid, ticks: { ...repTicks, callback: axisMoney } } } },
  });
}

// Barras agrupadas (comparar meses lado a lado) + linha para a sobra (resultado).
function renderMonthly() {
  const r = rep.data.monthly;
  const pts = r?.months ?? [];
  const avg = pts.length ? pts.reduce((s, p) => s + Number(p.leftover), 0) / pts.length : 0;
  const red = pts.filter((p) => Number(p.leftover) < 0).length;
  const top = `Sobra média de ${brl(avg)} por mês` + (red ? `; ${red} ${red === 1 ? 'mês' : 'meses'} no vermelho.` : '.');
  if (!repPrep('rpMonthly', { ok: pts.some((p) => Number(p.income) > 0 || Number(p.expenses) > 0), top,
    empty: r ? 'Sem lançamentos nestes meses.' : 'Relatório indisponível no momento.' })) return;

  rep.charts.rpMonthly = new Chart($('rpMonthlyCv'), {
    type: 'bar',
    data: {
      labels: pts.map((p) => monthLabel(p.month)),
      datasets: [
        { type: 'line', label: 'Sobra', data: pts.map((p) => Number(p.leftover)), borderColor: '#b98cff', backgroundColor: '#b98cff',
          borderWidth: 2.5, tension: 0.2, pointRadius: 4, order: 0 },
        { label: 'Receitas', data: pts.map((p) => Number(p.income)), backgroundColor: 'rgba(25,255,156,.75)', borderRadius: 4, order: 1 },
        { label: 'Despesas', data: pts.map((p) => Number(p.expenses)), backgroundColor: 'rgba(255,77,109,.8)', borderRadius: 4, order: 1 },
      ],
    },
    options: { ...repBase(),
      scales: { x: { grid: { display: false }, ticks: { color: '#a1a1b0' } },
        y: { grid: repGrid, ticks: { ...repTicks, callback: axisMoney } } } },
  });
}

// Barras horizontais: nomes de categoria são longos e o objetivo é comparar os dois meses por categoria.
function renderCats() {
  const r = rep.data.cats;
  const rows = r?.rows ?? [];
  const rise = rows.filter((x) => Number(x.previous) > 0 && x.categoryId)
    .map((x) => ({ x, d: Number(x.current) - Number(x.previous) })).sort((a, b) => b.d - a.d)[0];
  const top = rise && rise.d > 0 ? `Maior alta: ${rise.x.name} (${signed(rise.d)} vs. mês anterior).`
    : (rows.length ? 'Nenhuma categoria subiu em relação ao mês anterior.' : '');
  if (!repPrep('rpCats', { ok: rows.length > 0, top, height: Math.max(240, rows.length * 46 + 70),
    empty: r ? 'Sem despesas neste mês nem no anterior.' : 'Relatório indisponível no momento.' })) return;

  rep.charts.rpCats = new Chart($('rpCatsCv'), {
    type: 'bar',
    data: {
      labels: rows.map((x) => `${x.icon ? x.icon + ' ' : ''}${x.name}`),
      datasets: [
        { label: monthLabel(r.month), data: rows.map((x) => Number(x.current)), backgroundColor: 'rgba(255,77,109,.85)', borderRadius: 4 },
        { label: monthLabel(r.previousMonth), data: rows.map((x) => Number(x.previous)), backgroundColor: 'rgba(143,143,160,.55)', borderRadius: 4 },
      ],
    },
    options: { ...repBase(), indexAxis: 'y',
      scales: { x: { beginAtZero: true, grid: repGrid, ticks: { ...repTicks, callback: axisMoney } },
        y: { grid: { display: false }, ticks: { color: '#c9c9d3' } } } },
  });
}

// Área empilhada: o saldo total é a soma de duas partes (contas + poupança) ao longo do tempo.
function renderNet() {
  const r = rep.data.net;
  const pts = r?.points ?? [];
  let top = '';
  if (pts.length > 1) {
    const first = pts[0], last = pts[pts.length - 1];
    top = `Saldo de ${brl(last.total)}, ${signed(Number(last.total) - Number(first.total))} desde ${monthLabel(first.month)}.`;
  }
  if (!repPrep('rpNet', { ok: pts.some((p) => Number(p.total) !== 0), top,
    empty: r ? 'Sem saldo para mostrar.' : 'Relatório indisponível no momento.' })) return;

  rep.charts.rpNet = new Chart($('rpNetCv'), {
    type: 'line',
    data: {
      labels: pts.map((p) => monthLabel(p.month)),
      datasets: [
        { label: 'Contas', data: pts.map((p) => Number(p.checking)), borderColor: '#00e5ff', backgroundColor: 'rgba(0,229,255,.22)',
          fill: 'origin', tension: 0.25, borderWidth: 2, pointRadius: 2 },
        { label: 'Poupança', data: pts.map((p) => Number(p.savings)), borderColor: '#b98cff', backgroundColor: 'rgba(185,140,255,.22)',
          fill: '-1', tension: 0.25, borderWidth: 2, pointRadius: 2 },
      ],
    },
    options: { ...repBase(),
      plugins: { ...repBase().plugins, tooltip: { callbacks: {
        label: (c) => ` ${c.dataset.label}: ${brl(c.raw)}`,
        footer: (items) => `Total: ${brl(items.reduce((s, i) => s + i.raw, 0))}` } } },
      scales: { x: { grid: { display: false }, ticks: { color: '#a1a1b0' } },
        y: { stacked: true, grid: repGrid, ticks: { ...repTicks, callback: axisMoney } } } },
  });
}

function renderReports() {
  if (!rep.data || !repVisible()) return;   // canvas em aba oculta sai com tamanho errado: desenha só com a aba aberta
  renderPace(); renderMonthly(); renderCats(); renderNet();
}

async function loadReports() {
  const m = $('month').value;
  if (!/^\d{4}-\d{2}$/.test(m)) return;
  const seq = ++rep.seq;   // se o mês mudar no meio do caminho, a resposta antiga é descartada
  const get = (path) => api(path).catch(() => null);   // cada gráfico falha sozinho
  const [monthly, pace, cats, net] = await Promise.all([
    get(`/reports/monthly?month=${m}&months=6`), get(`/reports/pace?month=${m}`),
    get(`/reports/categories?month=${m}`), get(`/reports/net-worth?month=${m}&months=12`)]);
  if (seq !== rep.seq) return;
  rep.data = { monthly, pace, cats, net };
  renderReports();
}

document.querySelector('[data-tab=rel]').addEventListener('click', loadReports);
$('month').addEventListener('change', () => { if (repVisible()) loadReports(); });
$('eyeBtn').addEventListener('click', renderReports);   // reaplica "ocultar valores" nos eixos
// Ao sair da conta, apaga os dados na hora (outro usuário pode entrar no mesmo aparelho); ao entrar, recarrega.
new MutationObserver(() => {
  if ($('appView').classList.contains('hidden')) { rep.seq++; rep.data = null; repClear(); }
  else if (repVisible()) loadReports();
}).observe($('appView'), { attributes: true, attributeFilter: ['class'] });

// ---------------------------------------------------------------- sair após ficar sem mexer
const idle = { last: Date.now(), warn: false };
const IDLE_WARN_S = 30;
const hideIdleWarn = () => { idle.warn = false; $('idleWarn').classList.add('hidden'); };
const bump = () => { idle.last = Date.now(); if (idle.warn) hideIdleWarn(); };
['pointerdown', 'keydown', 'touchstart', 'wheel', 'scroll'].forEach((ev) => window.addEventListener(ev, bump, { passive: true, capture: true }));

function idleTick() {
  const limit = Number(store.get('fin.idleMin', '5')) * 60000;
  if (!limit || $('appView').classList.contains('hidden')) return hideIdleWarn();
  const left = limit - (Date.now() - idle.last);
  if (left <= 0) { hideIdleWarn(); return logout('Você saiu por inatividade. Entre de novo para continuar.'); }
  if (left <= IDLE_WARN_S * 1000) {
    $('idleMsg').textContent = `Saindo por inatividade em ${Math.ceil(left / 1000)}s`;
    idle.warn = true; $('idleWarn').classList.remove('hidden');
  }
}
setInterval(idleTick, 1000);   // compara horários (não conta ticks): funciona mesmo se o celular suspender o app
document.addEventListener('visibilitychange', () => { if (!document.hidden) idleTick(); });
$('idleStay').onclick = bump;
$('idleSel').value = store.get('fin.idleMin', '5');
$('idleSel').onchange = () => { store.set('fin.idleMin', $('idleSel').value); bump(); toast('Configuração salva'); };

// ---------------------------------------------------------------- bloquear ao sair do app / em segundo plano / ao fechar
// O relógio de inatividade acima só anda com o app aberto na tela (o celular congela os timers em segundo plano)
// e, se o app é fechado, o cookie de sessão fazia ele reabrir já logado. Aqui o horário em que o app saiu de cena
// fica gravado no aparelho; ao voltar (ou ao abrir de novo) compara com o tempo escolhido e encerra a sessão.
const AWAY_NOTE = 'Você saiu do app. Entre de novo para continuar.';
const loggedIn = () => !$('appView').classList.contains('hidden');
const awaySec = () => Number(store.get('fin.awaySec', '60'));   // -1 = não bloquear ao sair
const awayExceeded = (since) => awaySec() >= 0 && Date.now() - since >= awaySec() * 1000;
// fin.seen = última vez em que o app estava em uso; fin.left = quando saiu de cena (0 = está em uso)
let seenWrittenAt = 0;
const markSeen = (force = false) => {
  const n = Date.now();
  if (force || n - seenWrittenAt > 5000) { seenWrittenAt = n; store.set('fin.seen', String(n)); }
};

document.head.insertAdjacentHTML('beforeend', '<style>.away #appView{filter:blur(18px)}</style>');   // esconde o conteúdo na tela de apps recentes

function onLeave() {
  if (!loggedIn()) return;
  store.set('fin.left', String(Date.now()));
  document.documentElement.classList.add('away');
}
function onReturn() {
  document.documentElement.classList.remove('away');
  const left = Number(store.get('fin.left', '0'));
  store.set('fin.left', '0');
  if (loggedIn() && left && awayExceeded(left)) return logout(AWAY_NOTE);
  if (loggedIn()) markSeen(true);
}
document.addEventListener('visibilitychange', () => (document.hidden ? onLeave() : onReturn()));
window.addEventListener('pagehide', onLeave);

['pointerdown', 'keydown', 'touchstart', 'wheel', 'scroll'].forEach((ev) =>
  window.addEventListener(ev, () => { if (loggedIn()) markSeen(); }, { passive: true, capture: true }));
setInterval(() => { if (!document.hidden && loggedIn()) markSeen(); }, 15000);   // lendo sem tocar na tela também conta como "em uso"

// Ao sair da conta, apaga as marcas (senão o próximo boot acharia que o app ficou fora de cena); ao entrar, marca uso.
new MutationObserver(() => {
  if (loggedIn()) markSeen(true);
  else { store.set('fin.seen', '0'); store.set('fin.left', '0'); }
}).observe($('appView'), { attributes: true, attributeFilter: ['class'] });

// Chamada no boot, ANTES de renovar a sessão: o app foi fechado e demorou mais que o tempo escolhido?
async function lockedWhileAway() {
  const ref = Number(store.get('fin.left', '0')) || Number(store.get('fin.seen', '0'));
  store.set('fin.left', '0');
  if (!ref || !awayExceeded(ref)) return false;
  await logout(AWAY_NOTE);
  return true;
}

$('idleSel').closest('.card').insertAdjacentHTML('afterend', `
  <div class="card space-y-3">
    <h2 class="font-semibold">Bloquear ao sair do app</h2>
    <p class="text-sm text-slate-400">Pede a digital de novo se você sair do app, trocar de aplicativo ou fechá-lo e demorar para voltar.</p>
    <select id="awaySel" class="in"><option value="10">Quase na hora (10 segundos)</option><option value="60">Após 1 minuto</option><option value="300">Após 5 minutos</option><option value="900">Após 15 minutos</option><option value="-1">Não bloquear ao sair</option></select>
  </div>`);
$('awaySel').value = String(awaySec());
$('awaySel').onchange = () => { store.set('fin.awaySec', $('awaySel').value); toast('Configuração salva'); };

// ---------------------------------------------------------------- relógio: ver se está logado e deslogar só ele
// A sessão do app do relógio é marcada no servidor (header X-Client: watch no login dele). Aqui só mostramos o estado
// e chamamos DELETE /watch, que apaga as sessões do relógio sem mexer nas do celular e do navegador.
$('t-seg').insertAdjacentHTML('beforeend', `
  <div class="card space-y-3">
    <h2 class="font-semibold">Relógio</h2>
    <p class="text-sm text-slate-400">Encerra só a sessão do app do relógio. Este aparelho e o navegador continuam logados. O relógio percebe em até 15 minutos e volta para a tela de login.</p>
    <p id="watchState" class="text-sm text-slate-300">Verificando…</p>
    <button id="watchOut" class="btn disabled:opacity-40" disabled>Deslogar relógio</button>
  </div>`);

const agoText = (v) => {
  const m = Math.max(0, Math.round((Date.now() - new Date(v).getTime()) / 60000));
  if (m < 1) return 'agora há pouco';
  if (m < 60) return `há ${m} min`;
  const h = Math.round(m / 60);
  return h < 24 ? `há ${h} h` : `há ${Math.round(h / 24)} dia(s)`;
};

async function loadWatch() {
  try {
    const s = await api('/watch');
    $('watchState').textContent = s.connected
      ? `Relógio conectado · última atividade ${s.lastActivity ? agoText(s.lastActivity) : 'agora há pouco'}`
      : 'Nenhum relógio logado.';
    $('watchOut').disabled = !s.connected;
  } catch (err) {
    $('watchState').textContent = 'Não foi possível verificar o relógio agora.';
  }
}

$('watchOut').onclick = async () => {
  if (!confirm('Deslogar o relógio? Ele vai pedir e-mail e senha de novo.')) return;
  try { await api('/watch', { method: 'DELETE' }); toast('Relógio deslogado'); await loadWatch(); }
  catch (err) { toast(err.message, true); }
};
document.querySelector('[data-tab=seg]').addEventListener('click', loadWatch);

// ---------------------------------------------------------------- trocar senha
// POST /auth/password: confere a senha atual, encerra as sessões de TODOS os aparelhos (inclusive o relógio) e devolve
// uma sessão nova (cookie + token) para este aparelho, que segue logado.
$('t-seg').insertAdjacentHTML('beforeend', `
  <form id="pwForm" class="card space-y-3" autocomplete="off">
    <h2 class="font-semibold">Trocar senha</h2>
    <p class="text-sm text-slate-400">Ao trocar, o relógio e os outros aparelhos saem da conta e precisam entrar de novo com a senha nova. Este aparelho continua logado.</p>
    <div><label class="lbl" for="pwOld">Senha atual</label><input id="pwOld" type="password" autocomplete="current-password" required maxlength="72" class="in"></div>
    <div><label class="lbl" for="pwNew">Nova senha (mínimo 8 caracteres)</label><input id="pwNew" type="password" autocomplete="new-password" required minlength="8" maxlength="72" class="in"></div>
    <div><label class="lbl" for="pwNew2">Repita a nova senha</label><input id="pwNew2" type="password" autocomplete="new-password" required minlength="8" maxlength="72" class="in"></div>
    <button class="btn" id="pwSubmit">Trocar senha</button>
  </form>`);

let pwBusy = false;
$('pwForm').onsubmit = async (e) => {
  e.preventDefault();
  if (pwBusy) return;
  const oldPw = $('pwOld').value, newPw = $('pwNew').value;
  if (newPw !== $('pwNew2').value) return toast('A confirmação não confere com a nova senha', true);
  if (newPw === oldPw) return toast('A nova senha deve ser diferente da atual', true);
  pwBusy = true; $('pwSubmit').disabled = true;
  try {
    // o token de acesso dura 15 min; renova antes para não falhar por expiração
    if (!(await refresh())) return toast('Sessão expirada. Entre de novo.', true);
    const data = await api('/auth/password', { method: 'POST', body: { currentPassword: oldPw, newPassword: newPw } });
    state.token = data.accessToken;
    $('pwForm').reset();
    toast('Senha alterada. Os outros aparelhos saíram da conta.');
  } catch (err) { toast(err.message, true); }
  finally { pwBusy = false; $('pwSubmit').disabled = false; }
};

// ---------------------------------------------------------------- PWA
let installEvent;
window.addEventListener('beforeinstallprompt', (e) => {
  e.preventDefault(); installEvent = e; $('installBtn').classList.remove('hidden');
});
$('installBtn').onclick = async () => {
  if (!installEvent) return;
  installEvent.prompt(); await installEvent.userChoice; installEvent = null; $('installBtn').classList.add('hidden');
};
if ('serviceWorker' in navigator) navigator.serviceWorker.register('/service-worker.js');

// ---------------------------------------------------------------- boot
(async () => {
  $('month').value = currentMonth();
  ['txDate', 'gDate', 'rDate'].forEach((id) => ($(id).value = iso()));
  $('stFrom').value = iso(new Date(new Date().getFullYear(), new Date().getMonth(), 1)); $('stTo').value = iso();
  if (await lockedWhileAway()) return;   // fechou o app e demorou a voltar: não reaproveita a sessão
  (await refresh()) ? showApp() : showAuth();
})();

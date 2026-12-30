const grid = document.querySelector('#grid');
const legend = document.querySelector('#providers');
const feed = document.querySelector('#feed');
const clock = document.querySelector('time');
const dialog = document.querySelector('dialog');
const depth = document.querySelector('#depth');
const tiles = new Map();
const histories = new Map();
const historySeconds = 600;
const providers = new Map();
let session;
let idleTimer;
let stream;
let watchdog;

async function get(path) {
  const signal = AbortSignal.any([session.signal, AbortSignal.timeout(5000)]);
  const response = await fetch(path, { signal });
  if (!response.ok) throw new Error(response.statusText);
  return response.json();
}

function element(tag, text) {
  const node = document.createElement(tag);
  node.textContent = text;
  return node;
}

function price(pair, value) {
  return value.toFixed(pair.endsWith('/JPY') ? 3 : 5);
}

function quote(side, pair, level) {
  const current = side.querySelector('.price');
  side.querySelector('.provider').textContent = level ? providers.get(level.provider)?.name ?? level.provider : '';
  const previous = current.dataset.price;
  const next = level ? price(pair, level.price) : '';
  if (next === previous) return;
  const figure = document.createElement('span');
  figure.dataset.price = next;
  figure.className = 'price';
  current.replaceWith(figure);
  if (!next) {
    figure.textContent = 'No quote';
    return;
  }
  figure.replaceChildren(next.slice(0, -3), element('b', next.slice(-3, -1)), element('sup', next.slice(-1)));
  if (previous) {
    figure.classList.add(level.price > Number(previous) ? 'up' : 'down');
  }
}

function update({ pair, asOf, bid, ask, state, spreadPips }) {
  if (!tiles.has(pair)) {
    const tile = document.querySelector('#tile').content.firstElementChild.cloneNode(true);
    tile.querySelector('strong').textContent = pair;
    tile.addEventListener('click', () => openLadder(pair));
    grid.append(tile);
    tiles.set(pair, tile);
  }
  const tile = tiles.get(pair);
  tile.dataset.state = state;
  tile.querySelector('.state').textContent = state.toLowerCase();
  tile.querySelector('.spread').textContent = spreadPips == null ? 'No spread' :
    `Spread ${spreadPips.toFixed(1)} ${spreadPips === 1 ? 'pip' : 'pips'}`;
  quote(tile.querySelector('.bid'), pair, bid);
  quote(tile.querySelector('.ask'), pair, ask);
  clock.dateTime = asOf;
  clock.textContent = `${asOf.slice(11, 19)} UTC`;
}

function levels(pair, title, rows) {
  const table = document.createElement('table');
  table.createCaption().textContent = title;
  const heading = table.createTHead().insertRow();
  for (const label of ['Price', `Size (${pair.slice(0, 3)})`, 'Provider', 'Liquidity']) {
    heading.append(element('th', label));
  }
  const body = table.createTBody();
  for (const level of rows) {
    const row = body.insertRow();
    row.insertCell().textContent = price(pair, level.price);
    row.insertCell().textContent = level.amount.toLocaleString('en-US');
    row.insertCell().textContent = providers.get(level.provider)?.name ?? level.provider;
    row.insertCell().textContent = level.liquidity === 'SWEEPABLE' ? 'Sweepable' : 'Full amount';
    if (!level.tradeable) {
      row.className = 'excluded';
      row.lastChild.append(' (excluded)');
    }
  }
  return table;
}

function showOrder(result, order) {
  const { pair, id, status, filledAmount, vwap, attempts } = order;
  const average = vwap == null ? 'No fills' : `VWAP ${price(pair, vwap)}`;
  const filled = filledAmount.toLocaleString('en-US');
  const summary = `${id} · ${order.side.toLowerCase()} ${pair} · ${status.toLowerCase().replaceAll('_', ' ')} · ${filled} ${pair.slice(0, 3)} · ${average}`;
  result.replaceChildren(element('strong', summary));
  if (order.limitPrice != null) {
    result.append(element('p', `${order.timeInForce} · Limit ${price(pair, order.limitPrice)}`));
    if (order.cancelledAmount > 0) {
      const reasons = {
        INSUFFICIENT_LIQUIDITY: 'Insufficient liquidity at the limit or better.',
        LAST_LOOK_REJECT: 'A provider rejected the request.'
      };
      const cancelled = order.cancelledAmount.toLocaleString('en-US');
      result.append(element('p', `Cancelled ${cancelled} ${pair.slice(0, 3)}. ${reasons[order.unfilledReason] ?? ''}`));
    }
  }
  if (order.routingLimitReached) result.append(element('p', 'Routing stopped at the order’s attempt limit.'));
  if (!attempts.length) return;
  const table = document.createElement('table');
  const heading = table.createTHead().insertRow();
  for (const label of ['Amount', 'Shown', 'Provider', 'Hold', 'Outcome', 'Fill', 'Slippage']) {
    heading.append(element('th', label));
  }
  const body = table.createTBody();
  for (const attempt of attempts) {
    const row = body.insertRow();
    row.insertCell().textContent = attempt.amount.toLocaleString('en-US');
    row.insertCell().textContent = price(pair, attempt.shownPrice);
    row.insertCell().textContent = providers.get(attempt.provider)?.name ?? attempt.provider;
    row.insertCell().textContent = `${attempt.holdMillis} ms`;
    row.insertCell().textContent = !attempt.accepted ? 'Rejected' : attempt.fillPrice == null ? 'Cancelled' : 'Filled';
    row.insertCell().textContent = attempt.fillPrice == null ? '' : price(pair, attempt.fillPrice);
    row.insertCell().textContent = attempt.slippage == null ? '' : price(pair, attempt.slippage);
  }
  result.append(table);
}

function prepareTicket(pair) {
  const ticket = document.querySelector('#ticket');
  const result = document.querySelector('#result');
  document.querySelector('#amount-label').textContent = `Amount (${pair.slice(0, 3)})`;
  ticket.reset();
  const { limitPrice, timeInForce } = ticket.elements;
  limitPrice.min = limitPrice.step = pair.endsWith('JPY') ? '0.001' : '0.00001';
  timeInForce.disabled = true;
  limitPrice.oninput = () => { timeInForce.disabled = !limitPrice.value; };
  ticket.onsubmit = async event => {
    event.preventDefault();
    const fields = Object.fromEntries(new FormData(ticket));
    if (!fields.limitPrice) delete fields.limitPrice;
    const submit = ticket.querySelector('button');
    if (submit.disabled) return;
    submit.disabled = true;
    result.textContent = `Submitting order for ${pair}`;
    try {
      const response = await fetch('/api/orders', {
        method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ pair, ...fields, client: fields.client.trim() || null })
      });
      if (response.status === 400) {
        result.textContent = 'Check the order details.';
        return;
      }
      if (!response.ok) throw new Error();
      showOrder(result, await response.json());
    } catch {
      result.textContent = 'Order status unavailable. Check the order before submitting again.';
    } finally {
      submit.disabled = false;
    }
  };
}

function openLadder(pair) {
  if (!session) return;
  const { signal } = session;
  const status = dialog.querySelector('p');
  document.querySelector('#pair').textContent = `${pair} ladder`;
  prepareTicket(pair);
  depth.replaceChildren();
  status.textContent = 'Loading prices';
  dialog.showModal();
  let closed = false;
  dialog.onclose = () => { closed = true; };
  async function refresh() {
    if (closed || signal.aborted) return;
    try {
      const book = await get(`/api/book/${pair.replace('/', '')}`);
      if (closed || signal.aborted) return;
      status.textContent = book.staleProviders.map(id => `${providers.get(id)?.name ?? id}: stale`).join(', ');
      depth.replaceChildren(levels(pair, 'Bids', book.bids), levels(pair, 'Asks', book.asks));
    } catch {
      if (!closed && !signal.aborted) status.textContent = 'Prices unavailable. Retrying.';
    }
    if (!closed && !signal.aborted) setTimeout(refresh, 1000);
  }
  refresh();
}

function showProviders(books) {
  legend.replaceChildren();
  for (const { id, name, type } of providers.values()) {
    const stale = books.filter(book => book.staleProviders.includes(id)).map(book => book.pair);
    const item = element('li', name);
    item.append(element('span', type === 'BANK' ? 'Bank' : 'Non-bank market maker'));
    item.append(element('small', stale.length ? `Stale: ${stale.join(', ')}` : 'Active'));
    item.classList.toggle('stale', stale.length > 0);
    legend.append(item);
  }
}

function drawHistory(tile, samples) {
  const values = samples.map(sample => sample.spreadPips).filter(value => value != null);
  const min = Math.min(...values);
  const max = Math.max(...values);
  tile.querySelector('.range').textContent = values.length ?
    `Min ${min.toFixed(1)} · Max ${max.toFixed(1)}` : 'No spread';
  let path = '';
  let gap = true;
  const end = Date.parse(samples.at(-1)?.timestamp);
  samples.forEach(({ timestamp, spreadPips }) => {
    if (spreadPips == null) {
      gap = true;
      return;
    }
    const ageSeconds = (end - Date.parse(timestamp)) / 1000;
    const x = 300 * (1 - ageSeconds / (historySeconds - 1));
    const y = max === min ? 24 : 45 - 42 * (spreadPips - min) / (max - min);
    path += `${gap ? 'M' : 'L'}${x.toFixed(2)} ${y.toFixed(2)}`;
    if (gap) path += 'h0';
    gap = false;
  });
  tile.querySelector('.history path').setAttribute('d', path);
}

async function refreshHistory({ pair, spreadSample }, signal) {
  const tile = tiles.get(pair);
  let samples = histories.get(pair);
  if (samples === null) return;
  const last = samples?.at(-1);
  if (last && last.timestamp === spreadSample.timestamp) return;
  if (last && Date.parse(spreadSample.timestamp) - Date.parse(last.timestamp) === 1000) {
    samples.push(spreadSample);
    if (samples.length > historySeconds) samples.shift();
  } else {
    histories.set(pair, null);
    try {
      samples = await get(`/api/book/${pair.replace('/', '')}/spread-history`);
      if (signal.aborted) return;
    } catch {
      if (!signal.aborted) {
        histories.delete(pair);
        tile.querySelector('.range').textContent = 'History unavailable';
        tile.querySelector('.history path').removeAttribute('d');
      }
      return;
    }
    histories.set(pair, samples);
  }
  drawHistory(tile, samples);
}

function connect(pairs) {
  const source = new EventSource(`/api/stream/book?pairs=${pairs}`);
  stream = source;
  function retry() {
    if (stream !== source) return;
    source.close();
    clearTimeout(watchdog);
    feed.textContent = 'Reconnecting';
    watchdog = setTimeout(() => connect(pairs), 2000);
  }
  function alive() {
    if (stream !== source) return;
    clearTimeout(watchdog);
    watchdog = setTimeout(retry, 35000);
  }
  alive();
  source.addEventListener('heartbeat', alive);
  source.addEventListener('book', event => {
    if (stream !== source) return;
    update(JSON.parse(event.data));
    alive();
    feed.textContent = 'Live';
  });
  source.addEventListener('reconnect', retry);
  source.onerror = retry;
}

const scorePair = document.querySelector('#score-pair');
const scoreStatus = document.querySelector('#scorecards [role=status]');
const scoreRows = document.querySelector('#scorecards tbody');
let cards = [];

function showScores() {
  scoreRows.replaceChildren();
  for (const card of cards) {
    const metrics = scorePair.value ? card.pairs[scorePair.value] : card.overall;
    const row = scoreRows.insertRow();
    row.insertCell().textContent = providers.get(card.provider)?.name ?? card.provider;
    row.insertCell().textContent = metrics.attempts.toLocaleString('en-US');
    function figure(value, unit = '') {
      row.insertCell().textContent = value == null ? '' : value.toFixed(1) + unit;
    }
    figure(metrics.fillPercent, '%');
    figure(metrics.rejectPercent, '%');
    figure(metrics.averageHoldMillis, ' ms');
    figure(metrics.p95HoldMillis, ' ms');
    figure(metrics.slippagePips);
    figure(metrics.markout1sPips);
    figure(metrics.markout5sPips);
    figure(metrics.markout30sPips);
    figure(metrics.topOfBookPercent, '%');
  }
}

scorePair.addEventListener('change', showScores);

async function refreshScores(signal) {
  if (signal.aborted) return;
  try {
    const latest = await get('/api/scorecards');
    if (signal.aborted) return;
    cards = latest;
    if (scorePair.options.length === 1 && cards.length) {
      for (const pair of Object.keys(cards[0].pairs)) scorePair.add(new Option(pair, pair));
    }
    scoreStatus.textContent = '';
    showScores();
  } catch {
    if (!signal.aborted) scoreStatus.textContent = 'Scorecards unavailable. Retrying.';
  }
  if (!signal.aborted) setTimeout(() => refreshScores(signal), 1000);
}

async function snapshot(signal, scheduled = performance.now()) {
  if (signal.aborted) return;
  try {
    const [books, firms] = await Promise.all([get('/api/book'), providers.size ? [] : get('/api/providers')]);
    if (signal.aborted) return;
    for (const firm of firms) providers.set(firm.id, firm);
    if (!stream) {
      books.forEach(update);
      connect(books.map(book => book.pair.replace('/', '')).join(','));
    }
    showProviders(books);
    for (const book of books) refreshHistory(book, signal);
  } catch {
    if (signal.aborted) return;
    if (!stream) feed.textContent = 'Prices unavailable. Retrying.';
    legend.replaceChildren(element('li', 'Provider status unavailable. Retrying.'));
  }
  const now = performance.now();
  const next = Math.max(scheduled + 1000, now);
  setTimeout(() => snapshot(signal, next), next - now);
}

function pause() {
  clearTimeout(idleTimer);
  clearTimeout(watchdog);
  stream?.close();
  stream = null;
  session?.abort();
  histories.clear();
  session = null;
  if (dialog.open) dialog.close();
  feed.textContent = 'Paused';
}

function activity() {
  if (document.hidden) return;
  clearTimeout(idleTimer);
  idleTimer = setTimeout(pause, 15 * 60 * 1000);
  if (session) return;
  session = new AbortController();
  feed.textContent = 'Connecting';
  snapshot(session.signal);
  refreshScores(session.signal);
}

for (const event of ['pointerdown', 'pointermove', 'keydown', 'wheel']) {
  document.addEventListener(event, activity, { passive: true });
}
document.addEventListener('visibilitychange', () => document.hidden ? pause() : activity());
window.addEventListener('pagehide', pause);
window.addEventListener('pageshow', activity);
activity();

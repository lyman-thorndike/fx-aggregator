const grid = document.querySelector('#grid');
const legend = document.querySelector('#providers');
const feed = document.querySelector('#feed');
const clock = document.querySelector('time');
const dialog = document.querySelector('dialog');
const depth = document.querySelector('#depth');
const tiles = new Map();
const providers = new Map();

async function get(path) {
  const response = await fetch(path, { signal: AbortSignal.timeout(5000) });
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

function openLadder(pair) {
  const status = dialog.querySelector('p');
  document.querySelector('#pair').textContent = `${pair} ladder`;
  depth.replaceChildren();
  status.textContent = 'Loading prices';
  dialog.showModal();
  let closed = false;
  dialog.onclose = () => { closed = true; };
  async function refresh() {
    if (closed) return;
    try {
      const book = await get(`/api/book/${pair.replace('/', '')}`);
      if (closed) return;
      status.textContent = book.staleProviders.map(id => `${providers.get(id)?.name ?? id}: stale`).join(', ');
      depth.replaceChildren(levels(pair, 'Bids', book.bids), levels(pair, 'Asks', book.asks));
    } catch {
      if (!closed) status.textContent = 'Prices unavailable. Retrying.';
    }
    if (!closed) setTimeout(refresh, 1000);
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

function connect(pairs) {
  const stream = new EventSource(`/api/stream/book?pairs=${pairs}`);
  stream.addEventListener('book', event => {
    update(JSON.parse(event.data));
    feed.textContent = 'Live';
  });
  stream.addEventListener('reconnect', () => {
    stream.close();
    connect(pairs);
  });
  stream.onerror = () => {
    feed.textContent = 'Reconnecting';
    if (stream.readyState === EventSource.CLOSED) setTimeout(() => connect(pairs), 2000);
  };
}

async function snapshot() {
  try {
    const [books, firms] = await Promise.all([get('/api/book'), providers.size ? [] : get('/api/providers')]);
    for (const firm of firms) providers.set(firm.id, firm);
    if (!tiles.size) {
      books.forEach(update);
      connect(books.map(book => book.pair.replace('/', '')).join(','));
    }
    showProviders(books);
  } catch {
    if (!tiles.size) feed.textContent = 'Prices unavailable. Retrying.';
    legend.replaceChildren(element('li', 'Provider status unavailable. Retrying.'));
  }
  setTimeout(snapshot, 1000);
}

snapshot();

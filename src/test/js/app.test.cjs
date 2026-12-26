const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

const source = fs.readFileSync('src/main/resources/static/app.js', 'utf8');

function makeElement(id) {
    const listeners = new Map();
    const classes = new Set();
    const element = {
        id,
        value: id === 'filterType' ? 'all' : id === 'sortType' ? 'relevance' : '',
        textContent: '',
        innerHTML: '',
        className: '',
        disabled: false,
        children: [],
        parentElement: null,
        src: '',
        alt: '',
        title: '',
        classList: {
            add(name) { classes.add(name); },
            remove(name) { classes.delete(name); },
            toggle(name, force) {
                if (force === undefined ? !classes.has(name) : force) classes.add(name);
                else classes.delete(name);
            },
            contains(name) { return classes.has(name); }
        },
        addEventListener(type, callback) {
            if (!listeners.has(type)) listeners.set(type, []);
            listeners.get(type).push(callback);
        },
        async fire(type, event = {}) {
            const callbacks = listeners.get(type) || [];
            for (const callback of callbacks) await callback(event);
        },
        appendChild(child) {
            child.parentElement = this;
            this.children.push(child);
            return child;
        },
        append(...children) { children.forEach(child => this.appendChild(child)); },
        remove() {},
        setAttribute() {},
    };
    Object.defineProperty(element, 'innerHTML', {
        get() { return element._innerHTML || ''; },
        set(value) {
            element._innerHTML = value;
            if (value === '') element.children = [];
        }
    });
    return element;
}

function createApp(fetchImpl) {
    const ids = [
        'searchInput', 'filterType', 'searchBtn', 'curlCommand',
        'jsonResponse', 'results', 'bookGrid', 'resultCount', 'loader',
        'sortType', 'previousPage', 'nextPage', 'pageStatus', 'paginationControls'
    ];
    const elements = Object.fromEntries(ids.map(id => [id, makeElement(id)]));
    elements.paginationControls.appendChild(elements.pageStatus);
    let ready;
    const document = {
        getElementById(id) { return elements[id] || null; },
        addEventListener(type, callback) { if (type === 'DOMContentLoaded') ready = callback; },
        createElement(tag) { return makeElement(tag); }
    };
    const context = {
        document,
        window: { location: { origin: 'https://books.example' } },
        URL,
        URLSearchParams,
        AbortController,
        fetch: fetchImpl,
        console
    };
    vm.runInNewContext(source, context);
    ready();
    return { elements };
}

const response = data => ({
    ok: true,
    status: 200,
    async json() { return data; }
});

async function testBookMetadata() {
    const app = createApp(async () => response({
        books: [
            { title: 'Dune', authors: ['Frank Herbert', 'Brian Herbert'], publishYear: '1965' },
            { title: 'Solo', authors: ['Ursula K. Le Guin'], publishYear: 1972 },
            { title: 'Unknown metadata', authors: [], publishYear: null }
        ],
        page: 0,
        size: 10,
        totalElements: 3,
        totalPages: 1
    }));
    app.elements.searchInput.value = 'dune';
    await app.elements.searchBtn.fire('click');
    const cards = app.elements.bookGrid.children;
    assert.equal(cards.length, 3);
    assert.equal(cards[0].children[1].children[1].textContent, 'Frank Herbert, Brian Herbert');
    assert.equal(cards[0].children[1].children[2].textContent, 'First published 1965');
    assert.equal(cards[1].children[1].children[1].textContent, 'Ursula K. Le Guin');
    assert.equal(cards[1].children[1].children[2].textContent, 'First published 1972');
    assert.equal(cards[2].children[1].children[1].textContent, 'Unknown');
    assert.equal(cards[2].children[1].children[2].textContent, 'Publication year unavailable');
}

async function testPagingRetainsQueryAndSort() {
    const calls = [];
    const app = createApp(async url => {
        calls.push(url);
        const page = Number(new URL(url, 'https://books.example').searchParams.get('page'));
        return response({
            books: [{ title: 'Page ' + (page + 1), authors: [], publishYear: null }],
            page,
            size: 10,
            totalElements: 25,
            totalPages: 3
        });
    });
    app.elements.searchInput.value = 'Dune';
    app.elements.filterType.value = 'author';
    app.elements.sortType.value = 'newest';
    await app.elements.searchBtn.fire('click');
    assert.equal(app.elements.pageStatus.textContent, 'Page 1 of 3');
    assert.equal(app.elements.previousPage.disabled, true);
    assert.equal(app.elements.nextPage.disabled, false);

    await app.elements.nextPage.fire('click');
    const second = new URL(calls[1], 'https://books.example');
    assert.equal(second.searchParams.get('page'), '1');
    assert.equal(second.searchParams.get('filterType'), 'author');
    assert.equal(second.searchParams.get('filterValue'), 'Dune');
    assert.equal(second.searchParams.get('sort'), 'newest');
    assert.equal(app.elements.pageStatus.textContent, 'Page 2 of 3');

    await app.elements.previousPage.fire('click');
    assert.equal(new URL(calls[2], 'https://books.example').searchParams.get('page'), '0');
    assert.equal(app.elements.pageStatus.textContent, 'Page 1 of 3');
}

async function testNewSearchIgnoresLateOlderResponse() {
    let resolveOld;
    let resolveNew;
    const app = createApp(url => new Promise(resolve => {
        if (url.includes('older')) resolveOld = resolve;
        else resolveNew = resolve;
    }));
    app.elements.searchInput.value = 'older';
    const oldRequest = app.elements.searchBtn.fire('click');

    app.elements.searchInput.value = 'newer';
    const newRequest = app.elements.searchInput.fire('keypress', { key: 'Enter' });
    resolveNew(response({
        books: [{ title: 'Newer result', authors: [], publishYear: 2025 }],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1
    }));
    await newRequest;

    resolveOld(response({
        books: [{ title: 'Older stale result', authors: [], publishYear: 1990 }],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1
    }));
    await oldRequest;

    assert.equal(app.elements.bookGrid.children.length, 1);
    assert.equal(app.elements.bookGrid.children[0].children[1].children[0].textContent, 'Newer result');
    assert.equal(app.elements.searchBtn.disabled, false);
    assert.equal(app.elements.loader.classList.contains('hidden'), true);
}

(async () => {
    await testBookMetadata();
    await testPagingRetainsQueryAndSort();
    await testNewSearchIgnoresLateOlderResponse();
    console.log('Books API playground tests passed');
})().catch(error => {
    console.error(error);
    process.exitCode = 1;
});
